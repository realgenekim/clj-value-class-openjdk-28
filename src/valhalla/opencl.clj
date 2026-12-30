(ns valhalla.opencl
  "Small synchronous OpenCL 1.2 runner for flat float buffers on 64-bit Linux and macOS.
  Requires --enable-native-access=ALL-UNNAMED. Never falls back to a CPU."
  (:import (java.lang.foreign Arena MemoryLayout MemorySegment SymbolLookup
                              FunctionDescriptor Linker Linker$Option ValueLayout)
           (java.lang.invoke MethodHandle)))

(def ^:private null MemorySegment/NULL)
(def ^:private layouts {\p ValueLayout/ADDRESS \i ValueLayout/JAVA_INT \l ValueLayout/JAVA_LONG})

;; First letter is the result. p = pointer, i = cl_int/uint, l = size_t/bitfield.
(def ^:private signatures
  {:GetPlatformIDs "iipp" :GetPlatformInfo "ipilpp"
   :GetDeviceIDs "iplipp" :GetDeviceInfo "ipilpp"
   :CreateContext "ppipppp" :CreateCommandQueue "ppplp"
   :GetCommandQueueInfo "ipilpp"
   :CreateProgramWithSource "ppippp" :BuildProgram "ipipppp"
   :GetProgramBuildInfo "ippilpp" :CreateKernel "pppp"
   :CreateBuffer "ppllpp" :SetKernelArg "ipilp"
   :EnqueueWriteBuffer "ippillpipp" :EnqueueReadBuffer "ippillpipp"
   :EnqueueNDRangeKernel "ippipppipp" :Finish "ip"
   :GetEventInfo "ipilpp" :GetEventProfilingInfo "ipilpp"
   :ReleaseContext "ip" :ReleaseCommandQueue "ip" :ReleaseProgram "ip"
   :ReleaseKernel "ip" :ReleaseMemObject "ip" :ReleaseEvent "ip"})

(def ^:private library
  (if (.startsWith (System/getProperty "os.name") "Mac")
    "/System/Library/Frameworks/OpenCL.framework/OpenCL"
    "libOpenCL.so.1"))

(defn- bind-api [^Arena arena]
  (let [lib (SymbolLookup/libraryLookup ^String library arena)
        linker (Linker/nativeLinker)]
    (into {}
          (for [[op [result & args]] signatures
                :let [fd (FunctionDescriptor/of (layouts result)
                                                (into-array MemoryLayout (map layouts args)))
                      addr (.orElseThrow (.find lib (str "cl" (name op))))
                      mh (.downcallHandle linker addr fd (make-array Linker$Option 0))]]
            [op (fn [& xs]
                  (when-not (= (count args) (count xs))
                    (throw (ex-info (str "OpenCL arity: " op) {:expected (count args) :actual (count xs)})))
                  (.invokeWithArguments ^MethodHandle mh
                    ^objects (object-array (map (fn [t x] (case t \i (int x) \l (long x) x))
                                                 args xs))))]))))

(defn- check [op status]
  (when-not (zero? status)
    (throw (ex-info (str "cl" (name op) " failed: " status) {:op op :status status}))))

(defn- call [api op & args]
  (check op (apply (api op) args)))

(defn- put-ptr [^MemorySegment dst ^MemorySegment p]
  (.set dst ValueLayout/ADDRESS 0 p)
  dst)

(defn- ptr [^MemorySegment src] (.get src ValueLayout/ADDRESS 0))
(defn- i32 [^MemorySegment src] (.get src ValueLayout/JAVA_INT 0))
(defn- i64 [^MemorySegment src] (.get src ValueLayout/JAVA_LONG 0))

(defn- gpu [api ^Arena arena]
  (let [n (.allocate arena 4 4) device (.allocate arena 8 8)]
    (call api :GetPlatformIDs 0 null n)
    (let [platforms (.allocate arena (long (* 8 (i32 n))) 8)]
      (call api :GetPlatformIDs (i32 n) platforms null)
      (or (some (fn [i]
                  (let [p (.getAtIndex platforms ValueLayout/ADDRESS (long i))
                        status ((api :GetDeviceIDs) p 4 1 device null)] ; CL_DEVICE_TYPE_GPU
                    (when-not (= -1 status) ; CL_DEVICE_NOT_FOUND
                      (check :GetDeviceIDs status)
                      [p (ptr device)])))
                (range (i32 n)))
          (throw (ex-info "No OpenCL GPU" {}))))))

(defn- build! [api ^Arena arena program device device-ptr]
  (let [status ((api :BuildProgram) program 1 device-ptr null null null)]
    (when-not (zero? status)
      (let [size (.allocate arena 8 8)]
        (call api :GetProgramBuildInfo program device 0x1183 0 null size)
        (let [log (.allocate arena (long (i64 size)))]
          (call api :GetProgramBuildInfo program device 0x1183 (i64 size) log null)
          (throw (ex-info (str "OpenCL build failed: " (.getString log 0))
                          {:status status})))))))

(defn- evidence [api ^Arena arena platform device queue event]
  (let [buf (.allocate arena 4096 8)
        info (fn [op obj key read]
               (call api op obj key 4096 buf null)
               (read buf))
        event-info #(info :GetEventInfo event %1 %2)
        profile #(info :GetEventProfilingInfo event % i64)
        start (profile 0x1282) end (profile 0x1283)]
    (when-not (and (= 4 (info :GetDeviceInfo device 0x1000 i64))
                   (= device (info :GetCommandQueueInfo queue 0x1091 ptr))
                   (= queue (event-info 0x11d0 ptr))
                   (= 0x11f0 (event-info 0x11d1 i32)) ; CL_COMMAND_NDRANGE_KERNEL
                   (zero? (event-info 0x11d3 i32)) ; CL_COMPLETE
                   (<= start end))
      (throw (ex-info "Unverified GPU event" {})))
    {:platform (info :GetPlatformInfo platform 0x0902 #(.getString ^MemorySegment % 0))
     :gpu (info :GetDeviceInfo device 0x102b #(.getString ^MemorySegment % 0))
     :driver (info :GetDeviceInfo device 0x102d #(.getString ^MemorySegment % 0))
     :event :completed-gpu-ndrange :kernel-ns (- end start)}))

(defn execute!
  "One work item per element. Pass n followed by the buffers to the kernel.
  Upload every buffer (including sentinels) and read back output indices."
  [^String source ^String entry arrays outputs]
  (let [n (alength ^floats (first arrays)) bytes (* 4 n)]
    (when-not (and (pos? n) (every? #(= n (alength ^floats %)) arrays)
                   (seq outputs) (every? #(contains? arrays %) outputs))
      (throw (ex-info "Invalid OpenCL buffer lengths or indices" {})))
    (with-open [arena (Arena/ofConfined)]
      (let [api (bind-api arena)
            [platform device] (gpu api arena)
            resources (atom ())
            own (fn [release handle]
                  (swap! resources conj [release handle])
                  handle)
            err (.allocate arena 4 4)
            create (fn [op release & args]
                     (let [h (apply (api op) (concat args [err]))]
                       (check op (i32 err))
                       (own release h)))
            dev (put-ptr (.allocate arena 8 8) device)
            tmp (.allocate arena 8 8)]
        (try
          (let [context (create :CreateContext :ReleaseContext null 1 dev null null)
                queue (create :CreateCommandQueue :ReleaseCommandQueue context device 2)
                program (create :CreateProgramWithSource :ReleaseProgram context 1
                                (put-ptr tmp (.allocateFrom arena source)) null)
                _ (build! api arena program device dev)
                kernel (create :CreateKernel :ReleaseKernel program (.allocateFrom arena entry))
                host (mapv #(MemorySegment/ofArray ^floats %) arrays)
                stage (.allocate arena bytes 4)
                buffers (mapv (fn [_] (create :CreateBuffer :ReleaseMemObject context 1 bytes null))
                              arrays)
                global (.allocate arena 8 8)
                event-out (.allocate arena 8 8)]
            (.set global ValueLayout/JAVA_LONG 0 (long n))
            (.set tmp ValueLayout/JAVA_INT 0 (int n))
            (call api :SetKernelArg kernel 0 4 tmp)
            (doseq [[i buffer] (map-indexed vector buffers)]
              (call api :SetKernelArg kernel (inc i) 8 (put-ptr tmp buffer)))
            ;; Blocking transfers let us reuse one native staging buffer.
            (let [start (System/nanoTime)]
              (dotimes [i (count arrays)]
                (MemorySegment/copy ^MemorySegment (host i) 0 stage 0 (long bytes))
                (call api :EnqueueWriteBuffer queue (buffers i) 1 0 bytes stage 0 null null))
              (call api :EnqueueNDRangeKernel queue kernel 1 null global null 0 null event-out)
              (let [event (own :ReleaseEvent (ptr event-out))]
                (doseq [i outputs]
                  (call api :EnqueueReadBuffer queue (buffers i) 1 0 bytes stage 0 null null)
                  (MemorySegment/copy stage 0 ^MemorySegment (host i) 0 (long bytes)))
                (let [elapsed (- (System/nanoTime) start)]
                  (assoc (evidence api arena platform device queue event)
                         :kernel entry :n n :upload-bytes (* (count buffers) bytes)
                         :read-bytes (* (count outputs) bytes) :transfer-and-run-ns elapsed)))))
          (finally
            (doseq [[release handle] @resources] (call api release handle))))))))

(defn time-steps!
  "Runs a kernel `calls` times on data that stays on the GPU. Kernel arguments: the buffers, then `sub`
  as an int (steps in one call). Reads every array back in place. All times in nanoseconds;
  :calls-ns is the whole call as Clojure sees it, :kernel-ns the GPU's own event clock."
  [^String source ^String entry arrays calls sub]
  (let [n (alength ^floats (first arrays)) bytes (* 4 n)]
    (with-open [arena (Arena/ofConfined)]
      (let [api (bind-api arena)
            [platform device] (gpu api arena)
            resources (atom ())
            err (.allocate arena 4 4)
            create (fn [op release & args]
                     (let [h (apply (api op) (concat args [err]))]
                       (check op (i32 err))
                       (swap! resources conj [release h])
                       h))
            dev (put-ptr (.allocate arena 8 8) device)
            tmp (.allocate arena 8 8)
            stage (.allocate arena bytes 64)]
        (try
          (let [context (create :CreateContext :ReleaseContext null 1 dev null null)
                queue (create :CreateCommandQueue :ReleaseCommandQueue context device 2)
                program (create :CreateProgramWithSource :ReleaseProgram context 1
                                (put-ptr tmp (.allocateFrom arena source)) null)
                _ (build! api arena program device dev)
                kernel (create :CreateKernel :ReleaseKernel program (.allocateFrom arena entry))
                buffers (mapv (fn [_] (create :CreateBuffer :ReleaseMemObject context 1 bytes null)) arrays)
                global (.allocate arena 8 8)
                event-out (.allocate arena 8 8)
                run (:EnqueueNDRangeKernel api)
                finish (:Finish api)]
            (.set global ValueLayout/JAVA_LONG 0 (long n))
            (doseq [[i a] (map-indexed vector arrays)]
              (MemorySegment/copy (MemorySegment/ofArray ^floats a) 0 stage 0 (long bytes))
              (call api :EnqueueWriteBuffer queue (buffers i) 1 0 bytes stage 0 null null)
              (call api :SetKernelArg kernel i 8 (put-ptr tmp (buffers i))))
            (.set tmp ValueLayout/JAVA_INT 0 (int sub))
            (call api :SetKernelArg kernel (count arrays) 4 tmp)
            (let [times (mapv (fn [i]
                                (let [start (System/nanoTime)
                                      a (run queue kernel 1 null global null 0 null event-out)
                                      b (finish queue)
                                      elapsed (- (System/nanoTime) start)
                                      _ (check :EnqueueNDRangeKernel a)
                                      _ (check :Finish b)
                                      event (ptr event-out)
                                      proof (evidence api arena platform device queue event)]
                                  (call api :ReleaseEvent event)
                                  (assoc proof :call-ns elapsed)))
                              (range calls))
                  start (System/nanoTime)]
              (doseq [[i a] (map-indexed vector arrays)]
                (call api :EnqueueReadBuffer queue (buffers i) 1 0 bytes stage 0 null null)
                (MemorySegment/copy stage 0 (MemorySegment/ofArray ^floats a) 0 (long bytes)))
              (assoc (select-keys (peek times) [:platform :gpu :driver])
                     :calls-ns (mapv :call-ns times) :kernel-ns (mapv :kernel-ns times)
                     :copy-back-ns (- (System/nanoTime) start))))
          (finally
            (doseq [[release handle] @resources] (call api release handle))))))))
