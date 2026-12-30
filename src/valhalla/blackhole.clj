(ns valhalla.blackhole
  "Particles falling into a black hole at the origin.
  The SAME idiomatic Clojure vector-math code, compiled against three
  representations of a 3-vector:
    :identity  - (deftype IVec3 ...)          classic heap object, has identity
    :value     - (defvalue Vec3 ...)          JEP 401 value class (JDK 28 preview)
    :arrays    - struct-of-arrays double[]    scalar math
    :simd      - same double[] arrays, JDK Vector API"
  (:require [valhalla.defvalue :refer [defvalue]])
  (:import (java.lang.management ManagementFactory)
           (jdk.incubator.vector DoubleVector)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defvalue Vec3 [^double x ^double y ^double z])
(deftype IVec3 [^double x ^double y ^double z])

(def ^:const GM 1.0)
(def ^:const SOFT 1.0e-4)
(def ^:const HORIZON2 (* 0.02 0.02))

;; ---------------------------------------------------------------------------
;; One macro writes the vector ops + the sim step for a given class, so the
;; identity and value variants are byte-for-byte the same Clojure source.
(defn- fld [obj f] (list '. obj (symbol (str "-" f))))

(defmacro def-sim [cls sfx]
  (let [nm   #(symbol (str % sfx))
        t    #(vary-meta % assoc :tag cls)
        [a b p v] (map t '[a b p v])
        mk   (fn [& xs] `(new ~cls ~@xs))
        [r th sp] (map gensym ["r" "th" "sp"])]
    `(do
       (defn ~(nm "v+") ~(t [a b])
         ~(mk `(+ ~(fld a 'x) ~(fld b 'x)) `(+ ~(fld a 'y) ~(fld b 'y)) `(+ ~(fld a 'z) ~(fld b 'z))))
       (defn ~(nm "v*") ~(t [a (with-meta 'k {:tag 'double})])
         ~(mk `(* ~(fld a 'x) ~'k) `(* ~(fld a 'y) ~'k) `(* ~(fld a 'z) ~'k)))
       (defn ~(nm "vdot") ~(with-meta [a b] {:tag 'double})
         (+ (* ~(fld a 'x) ~(fld b 'x)) (* ~(fld a 'y) ~(fld b 'y)) (* ~(fld a 'z) ~(fld b 'z))))
       (defn ~(nm "spawn") [~(with-meta 'i {:tag 'long})]
         ;; deterministic disk of particles on near-circular orbits, slightly
         ;; under orbital speed so they spiral in and get eaten
         (let [~r  (+ 0.3 (* 0.7 (/ (double (mod (* ~'i 7919) 10007)) 10007.0)))
               ~th (* ~'i 2.399963229728653)
               ~sp (* 0.97 (Math/sqrt (/ GM ~r)))]
           [~(mk `(* ~r (Math/cos ~th)) `(* ~r (Math/sin ~th)) `(* 0.01 (Math/sin (* 3.0 ~th))))
            ~(mk `(* -1.0 ~sp (Math/sin ~th)) `(* ~sp (Math/cos ~th)) 0.0)]))
       (defn ~(nm "step!") [~(with-meta 'pos {:tag 'objects}) ~(with-meta 'vel {:tag 'objects})
                             ~(with-meta 'dt {:tag 'double})]
         (let [n# (alength ~'pos)]
           (loop [i# 0 eaten# 0]
             (if (< i# n#)
               (let [~p  (aget ~'pos i#)
                     ~v  (aget ~'vel i#)
                     d2# (+ (~(nm "vdot") ~p ~p) SOFT)
                     acc# (~(nm "v*") ~p (/ (- GM) (* d2# (Math/sqrt d2#))))
                     v2# (~(nm "v+") ~v (~(nm "v*") acc# ~'dt))
                     p2# (~(nm "v+") ~p (~(nm "v*") v2# ~'dt))]
                 (if (< d2# HORIZON2)
                   (let [[np# nv#] (~(nm "spawn") (+ i# (* 31 eaten#)))]
                     (aset ~'pos i# np#) (aset ~'vel i# nv#)
                     (recur (inc i#) (inc eaten#)))
                   (do (aset ~'pos i# p2#) (aset ~'vel i# v2#)
                       (recur (inc i#) eaten#))))
               eaten#))))
       (defn ~(nm "init") [~(with-meta 'n {:tag 'long})]
         (let [pos# (object-array ~'n) vel# (object-array ~'n)]
           (dotimes [i# ~'n]
             (let [[p# v#] (~(nm "spawn") i#)] (aset pos# i# p#) (aset vel# i# v#)))
           [pos# vel#])))))

(def-sim IVec3 "-id")
(def-sim Vec3 "-val")

;; ---------------------------------------------------------------------------
;; Scalar reference: struct-of-arrays, no objects at all.
(defn init-arr [^long n]
  (let [a (repeatedly 6 #(double-array n))]
    (dotimes [i n]
      (let [[^IVec3 p ^IVec3 v] (spawn-id i)
            [px py pz vx vy vz] a]
        (aset ^doubles px i (.-x p)) (aset ^doubles py i (.-y p)) (aset ^doubles pz i (.-z p))
        (aset ^doubles vx i (.-x v)) (aset ^doubles vy i (.-y v)) (aset ^doubles vz i (.-z v))))
    (vec a)))

(defn step-arr! [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] ^double dt]
  (let [n (alength px)]
    (loop [i 0 eaten 0]
      (if (< i n)
        (let [x (aget px i) y (aget py i) z (aget pz i)
              d2 (+ (* x x) (* y y) (* z z) SOFT)
              k  (* dt (/ (- GM) (* d2 (Math/sqrt d2))))
              nvx (+ (aget vx i) (* x k)) nvy (+ (aget vy i) (* y k)) nvz (+ (aget vz i) (* z k))]
          (if (< d2 HORIZON2)
            (let [[^IVec3 p ^IVec3 v] (spawn-id (+ i (* 31 eaten)))]
              (aset px i (.-x p)) (aset py i (.-y p)) (aset pz i (.-z p))
              (aset vx i (.-x v)) (aset vy i (.-y v)) (aset vz i (.-z v))
              (recur (inc i) (inc eaten)))
            (do (aset vx i nvx) (aset vy i nvy) (aset vz i nvz)
                (aset px i (+ x (* nvx dt))) (aset py i (+ y (* nvy dt))) (aset pz i (+ z (* nvz dt)))
                (recur (inc i) eaten))))
        eaten))))

;; The seed uses the number eaten *before* this particle. Walk hit lanes
;; from low to high, overwriting all six components of each hit.
(defn- respawn-hits! ^long
  [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz]
   ^long base ^long bits ^long eaten]
  (loop [hits bits e eaten]
    (if (zero? hits)
      e
      (let [i (+ base (Long/numberOfTrailingZeros hits))
            [^IVec3 p ^IVec3 v] (spawn-id (+ i (* 31 e)))]
        (aset px i (.-x p)) (aset py i (.-y p)) (aset pz i (.-z p))
        (aset vx i (.-x v)) (aset vy i (.-y v)) (aset vz i (.-z v))
        (recur (bit-and hits (dec hits)) (inc e))))))

(defn step-simd!
  "As step-arr!, one preferred-width vector of particles at a time."
  [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz :as state]
   ^double dt]
  (let [species DoubleVector/SPECIES_PREFERRED
        width (.length species)
        gravity (DoubleVector/broadcast species (- GM))
        n (alength px)]
    (loop [i 0 eaten 0]
      (if (< i n)
        (let [j (int i)
              live (.indexInRange species j n)
              x (DoubleVector/fromArray species px j live)
              y (DoubleVector/fromArray species py j live)
              z (DoubleVector/fromArray species pz j live)
              d2 (-> (.mul x x) (.add (.mul y y)) (.add (.mul z z)) (.add SOFT))
              k (.mul (.div gravity (.mul d2 (.sqrt d2))) dt)
              nvx (.add (DoubleVector/fromArray species vx j live) (.mul x k))
              nvy (.add (DoubleVector/fromArray species vy j live) (.mul y k))
              nvz (.add (DoubleVector/fromArray species vz j live) (.mul z k))
              hits (.and (.lt d2 HORIZON2) live)]
          (.intoArray nvx vx j live)
          (.intoArray nvy vy j live)
          (.intoArray nvz vz j live)
          (.intoArray (.add x (.mul nvx dt)) px j live)
          (.intoArray (.add y (.mul nvy dt)) py j live)
          (.intoArray (.add z (.mul nvz dt)) pz j live)
          (recur (+ i width)
                 (if (.anyTrue hits)
                   (respawn-hits! state i (.toLong hits) eaten)
                   eaten)))
        eaten))))

;; ---------------------------------------------------------------------------
;; Hybrid: storage in double[] (what the JVM can lay out flat today), math in
;; small vector objects that never escape the loop body. Same macro for both
;; classes, so identity vs value is the only difference.
(defmacro def-hybrid [cls sfx]
  (let [nm  #(symbol (str % sfx))
        t   #(vary-meta % assoc :tag cls)
        [p v acc v2 p2] (map t '[p v acc v2 p2])
        arr '[px py pz vx vy vz]
        harr (mapv #(with-meta % {:tag 'doubles}) arr)
        put (fn [[ax ay az] o]
              [(list 'aset ax 'i (fld o 'x)) (list 'aset ay 'i (fld o 'y)) (list 'aset az 'i (fld o 'z))])]
    `(defn ~(nm "step-hybrid!") [~harr ~(with-meta 'dt {:tag 'double})]
       (let [~'n (alength ~'px)]
         (loop [~'i 0 ~'eaten 0]
           (if (< ~'i ~'n)
             (let [~p   (new ~cls (aget ~'px ~'i) (aget ~'py ~'i) (aget ~'pz ~'i))
                   ~v   (new ~cls (aget ~'vx ~'i) (aget ~'vy ~'i) (aget ~'vz ~'i))
                   ~'d2 (+ (~(nm "vdot") ~p ~p) SOFT)
                   ~acc (~(nm "v*") ~p (/ (- GM) (* ~'d2 (Math/sqrt ~'d2))))
                   ~v2  (~(nm "v+") ~v (~(nm "v*") ~acc ~'dt))
                   ~p2  (~(nm "v+") ~p (~(nm "v*") ~v2 ~'dt))]
               (if (< ~'d2 HORIZON2)
                 (let [[~'np ~'nv] (~(nm "spawn") (+ ~'i (* 31 ~'eaten)))]
                   ~@(put '[px py pz] (t 'np)) ~@(put '[vx vy vz] (t 'nv))
                   (recur (inc ~'i) (inc ~'eaten)))
                 (do ~@(put '[px py pz] p2) ~@(put '[vx vy vz] v2)
                     (recur (inc ~'i) ~'eaten))))
             ~'eaten))))))

(def-hybrid IVec3 "-id")
(def-hybrid Vec3 "-val")

;; ---------------------------------------------------------------------------
(defn- alloc-bytes ^long []
  (.getCurrentThreadAllocatedBytes
   ^com.sun.management.ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn- gc-ms ^long []
  (reduce + (map #(.getCollectionTime ^java.lang.management.GarbageCollectorMXBean %)
                 (ManagementFactory/getGarbageCollectorMXBeans))))

(defn bench [kind ^long n ^long steps]
  (let [dt 2.0e-4
        [state step] (case kind
                       :identity (let [[p v] (init-id n)] [[p v] #(step!-id (% 0) (% 1) dt)])
                       :value    (let [[p v] (init-val n)] [[p v] #(step!-val (% 0) (% 1) dt)])
                       :hybrid-identity [(init-arr n) #(step-hybrid!-id % dt)]
                       :hybrid-value    [(init-arr n) #(step-hybrid!-val % dt)]
                       :simd     [(init-arr n) #(step-simd! % dt)]
                       :arrays   [(init-arr n) #(step-arr! % dt)])]
    (dotimes [_ 300] (step state))                 ; warm up / JIT
    (let [a0 (alloc-bytes) g0 (gc-ms) t0 (System/nanoTime)
          eaten (loop [s 0 e 0] (if (< s steps) (recur (inc s) (+ e (long (step state)))) e))
          ns (- (System/nanoTime) t0)]
      {:kind kind
       :ms-per-step (/ ns 1e6 steps)
       :alloc-MB-per-step (/ (- (alloc-bytes) a0) 1e6 steps)
       :gc-ms (- (gc-ms) g0)
       :eaten eaten})))

(defn -main [& args]
  (let [n     (parse-long (or (first args) "200000"))
        steps (parse-long (or (second args) "500"))
        kinds (or (some->> (nth args 2 nil) (str ":") read-string vector) [:identity :value :hybrid-identity :hybrid-value :arrays :simd])]
    (println "java" (System/getProperty "java.version") "| particles" n "| steps" steps)
    (doseq [k kinds]
      (let [{:keys [ms-per-step alloc-MB-per-step gc-ms eaten]} (bench k n steps)]
        (println (format "%-9s %8.3f ms/step  %8.2f MB alloc/step  gc %5d ms  eaten %d"
                         (name k) ms-per-step alloc-MB-per-step gc-ms eaten))))
    (shutdown-agents)))
