(ns valhalla.picture
  "Two questions, both with the physics' own 32-bit version as the opponent.
  picture N FRAMES [fault]: five ways to bring the picture back from the GPU.
  physics N CALLS SUB: 32-bit, 16-bit storage, 16-bit everything."
  (:require [clojure.java.io :as io] [valhalla.opencl :as cl] [valhalla.gpu-steps :as gs])
  (:import (java.lang.foreign Arena MemorySegment ValueLayout) Plot StepsPlain))
(set! *warn-on-reflection* true)
(def bind-api @#'cl/bind-api) (def gpu @#'cl/gpu) (def call @#'cl/call) (def check @#'cl/check)
(def build! @#'cl/build!) (def put-ptr @#'cl/put-ptr) (def i32 @#'cl/i32)
(def null MemorySegment/NULL)
(defn ms [t] (/ (- (System/nanoTime) (long t)) 1e6))
(defn median [xs] (nth (sort xs) (quot (count xs) 2)))
(defn with-gpu [n f]
  (with-open [arena (Arena/ofConfined)]
    (let [api (bind-api arena) [_ device] (gpu api arena) res (atom ()) err (.allocate arena 4 4)
          make (fn [op rel & args] (let [h (apply (api op) (concat args [err]))] (check op (i32 err)) (swap! res conj [rel h]) h))
          dev (put-ptr (.allocate arena 8 8) device) tmp (.allocate arena 16 8)]
      (try
        (let [ctx (make :CreateContext :ReleaseContext null 1 dev null null)
              q (make :CreateCommandQueue :ReleaseCommandQueue ctx device 0)
              prog (fn [file] (let [p (make :CreateProgramWithSource :ReleaseProgram ctx 1
                                            (put-ptr tmp (.allocateFrom arena ^String (slurp (io/resource file)))) null)]
                                (build! api arena p device dev) p))
              pic (prog "valhalla/picture.cl") orb (prog "valhalla/orbit_steps.cl")
              stage (.allocate arena (long (max 9720000 (* 28 n))) 64)
              buf (fn [bytes] (make :CreateBuffer :ReleaseMemObject ctx 1 bytes null))
              write (fn [b seg] (let [z (.byteSize ^MemorySegment seg)] (MemorySegment/copy ^MemorySegment seg 0 stage 0 z)
                                  (call api :EnqueueWriteBuffer q b 1 0 z stage 0 null null)))
              kern (fn [p nm args size]
                     (let [k (make :CreateKernel :ReleaseKernel p (.allocateFrom arena ^String nm))
                           g (.allocate arena 8 8)]
                       (.set g ValueLayout/JAVA_LONG 0 (long size))
                       (doseq [[i a] (map-indexed vector args)]
                         (cond (instance? Float a) (do (.set tmp ValueLayout/JAVA_FLOAT 0 (float a)) (call api :SetKernelArg k i 4 tmp))
                               (int? a) (do (.set tmp ValueLayout/JAVA_INT 0 (int a)) (call api :SetKernelArg k i 4 tmp))
                               :else (call api :SetKernelArg k i 8 (put-ptr tmp a))))
                       (fn [] (call api :EnqueueNDRangeKernel q k 1 null g null 0 null null))))]
          (f {:pic pic :orb orb :buf buf :write write :kern kern
              :finish #(call api :Finish q)
              :read (fn [b seg] (let [z (.byteSize ^MemorySegment seg)] (call api :EnqueueReadBuffer q b 1 0 z stage 0 null null)
                                  (MemorySegment/copy stage 0 ^MemorySegment seg 0 z)))}))
        (finally (doseq [[rel h] @res] (call api rel h)))))))
(defn fseg [a] (MemorySegment/ofArray ^floats a))
(def lut (let [stops [[0.0 [90 8 2]] [0.35 [235 70 10]] [0.65 [255 175 45]] [1.0 [255 245 215]]] out (int-array 256)]
           (dotimes [i 256]
             (let [t (/ i 255.0) [[t0 c0] [t1 c1]] (first (filter (fn [[_ [b _]]] (<= t b)) (partition 2 1 stops)))
                   u (/ (- t t0) (- t1 t0)) ch (fn [k] (long (* 0.5 (+ (* (- 1 u) (nth c0 k)) (* u (nth c1 k))))))]
               (aset out i (int (bit-or (bit-shift-left (ch 0) 16) (bit-shift-left (ch 1) 8) (ch 2))))))
           out))
(defn verdict "same, close (every colour within 1 of 255: rounding on two kinds of hardware), or DIFFERENT." [ds]
  (let [worst (reduce max (map second ds))] (cond (zero? worst) "same" (<= worst 1) "close" :else "DIFFERENT")))
(defn picture
  "Returns true when the ways that keep 32-bit numbers (b, d, e) give today's picture."
  [n frames fault]
  (with-gpu n
    (fn [{:keys [pic orb buf write kern finish read]}]
      (let [st (gs/start-state n) bs (mapv (fn [a] (let [b (buf (* 4 n))] (write b (fseg a)) b)) st) six (vec (take 6 bs))
            ct (float 0.42) sn (float 0.9075) npix 810000
            [x y z u v w] (repeatedly 6 #(float-array n)) hits (float-array n)
            fo (float-array (* 4 n)) ho (short-array (* 4 n)) po (int-array n) img (int-array npix)
            bf (buf (* 16 n)) bh (buf (* 8 n)) bp (buf (* 4 n)) bsum (buf (* 12 npix)) bpix (buf (* 4 npix)) bl (buf 1024)
            _ (write bl (MemorySegment/ofArray ^ints lut)) _ (write bsum (MemorySegment/ofArray (int-array (* 3 npix))))
            step (kern orb "orbit_steps" (conj bs 8) n)
            kf (kern pic "pack_f" (conj six bf) n) kh (kern pic "pack_h" (conj six bh) n) kp (kern pic "pack_p" (conj six bp ct sn) n)
            kd (kern pic "draw" (conj six bsum bl ct sn) n) kx (kern pic "finish_picture" [bsum bpix] npix)
            timed (fn [gpu! read! plot!] (let [t0 (System/nanoTime) _ (do (gpu!) (finish)) a (ms t0) t1 (System/nanoTime) _ (read!) b (ms t1)
                                               t2 (System/nanoTime) p (plot!) c (ms t2)] {:t [a b c] :pix p}))
            fresh #(int-array npix)
            ways {:a #(timed (fn []) (fn [] (doseq [[b o] (map vector bs [x y z u v w hits])] (read b (fseg o))))
                             (fn [] (let [p (fresh)] (Plot/all p lut x y z u v w ct sn) p)))
                  :b #(timed kf (fn [] (read bf (fseg fo))) (fn [] (let [p (fresh)] (Plot/f p lut fo ct sn) p)))
                  :c #(timed kh (fn [] (read bh (MemorySegment/ofArray ho))) (fn [] (let [p (fresh)] (Plot/h p lut ho ct sn) p)))
                  :d #(timed kp (fn [] (read bp (MemorySegment/ofArray po))) (fn [] (when fault (aset po 77 (int (bit-xor (aget po 77) 31)))) (let [p (fresh)] (Plot/p p lut po) p)))
                  :e #(update (timed (fn [] (kd) (kx)) (fn [] (read bpix (MemorySegment/ofArray img))) (fn [] img)) :pix (fn [p] (aclone ^ints p)))}
            names {:a "a today, 7 arrays, 32 bit" :b "b x y z speed, 32 bit" :c "c x y z speed, 16 bit" :d "d point+colour in one word" :e "e picture drawn on the GPU"}
            size {:a (* 28 n) :b (* 16 n) :c (* 8 n) :d (* 4 n) :e (* 4 npix)}
            runs (vec (for [f (range frames)]
                        (let [t (System/nanoTime) _ (do (step) (finish)) phys (ms t)
                              r (into {} (for [k (take 5 (drop (mod f 5) (cycle [:a :b :c :d :e])))] [k ((ways k))]))]
                          (assoc r :phys phys :moved (vec (Plot/moved x y z u v w ho ct sn))))))
            runs (subvec runs (quot frames 4))]
        (printf "PICTURE %d particles, %d counted frames, physics (8 steps, GPU, 32 bit) %.2f ms a frame%n" n (count runs) (double (median (map :phys runs))))
        (doseq [k [:a :b :c :d :e]]
          (let [[g r p] (apply map (fn [& xs] (double (median xs))) (map #(get-in % [k :t]) runs)) tot (double (median (map #(reduce + (get-in % [k :t])) runs)))
                ds (map #(vec (Plot/differ (get-in % [:a :pix]) (get-in % [k :pix]))) runs)]
            (printf "%-28s %5.1f MB | GPU %6.2f + bring back %6.2f + draw %6.2f = %6.2f ms | pixels that differ: worst frame %d, by at most %d of 255 | %s%n"
                    (names k) (/ (size k) 1e6) g r p tot (reduce max (map first ds)) (reduce max (map second ds)) (verdict ds))))
        (printf "c: particles on another pixel, worst frame %d, moved by at most %d%n" (reduce max (map (comp first :moved) runs)) (reduce max (map (comp second :moved) runs)))
        (every? (fn [k] (not= "DIFFERENT" (verdict (map #(vec (Plot/differ (get-in % [:a :pix]) (get-in % [k :pix]))) runs)))) [:b :d :e])))))
(defn physics [n calls sub]
  (with-gpu n
    (fn [{:keys [pic orb buf write kern finish read]}]
      (let [st (gs/start-state n) bs (mapv (fn [_] (buf (* 4 n))) st) reset (fn [] (doseq [[b a] (map vector bs st)] (write b (fseg a))))
            h (buf (* 12 n)) six (vec (take 6 bs)) out (fn [] (mapv (fn [b] (let [a (float-array n)] (read b (fseg a)) a)) bs))
            in (kern pic "to_h" (conj six h) n) back (kern pic "from_h" (conj six h) n)
            go (fn [k] (let [ts (vec (repeatedly calls #(let [t (System/nanoTime)] (k) (finish) (ms t))))] (/ (double (median ts)) sub)))
            k32 (kern orb "orbit_steps" (conj bs sub) n)
            _ (do (reset) (k32) (finish) (reset)) t32 (go k32) r32 (out) ; the first call is not counted
            m (min n 20000) few (mapv (fn [a] (java.util.Arrays/copyOf ^floats a (int m))) st)
            _ (StepsPlain/run (into-array (subvec few 0 6)) ^floats (peek few) (* calls sub))
            off (reduce max (for [k [0 1 2] i (range m)] (Math/abs (- (double (aget ^floats (r32 k) (int i))) (double (aget ^floats (few k) (int i)))))))
            [px py pz] r32]
        (printf "PHYSICS %d particles, %d calls of %d steps | 32 bit %.4f ms a step | %d of them against plain Java on the processor: at most %.1e apart, %s%n" n calls sub t32 m (double off) (if (< off 1e-4) "ok" "WRONG"))
        (doseq [[label nm] [["stored 16, calculated 32" "step_store16"] ["all 16" "step_all16"]]]
          (reset) (in) (finish)
          (let [k (kern pic nm [h (bs 6) sub] n) _ (do (k) (finish) (reset) (in) (finish)) t (go k) _ (do (back) (finish)) r (out)
                still (count (filter true? (map (fn [i] (let [i (int i)] (and (zero? (aget ^floats (r32 6) i)) (< (Math/abs (- (aget ^floats (r 0) i) (Float/float16ToFloat (Float/floatToFloat16 (aget ^floats (st 0) i))))) 1e-9)
                                                                          (< (Math/abs (- (aget ^floats (r 1) i) (Float/float16ToFloat (Float/floatToFloat16 (aget ^floats (st 1) i))))) 1e-9)))) (range 0 n (max 1 (quot n 20000))))))
                errs (sort (map (fn [i] (let [i (int i) d (fn [k] (- (double (aget ^floats (r k) i)) (double (aget ^floats (r32 k) i)))) e (* 391.3 (Math/sqrt (+ (* (d 0) (d 0)) (* (d 1) (d 1)) (* (d 2) (d 2)))))] (if (< e 1e9) e 1e9))) (range 0 n (max 1 (quot n 20000)))))
                wrong (count (remove true? (map == (r 6) (r32 6))))]
            (printf "  %-25s %.4f ms a step = %.2f x as fast | error in pixels: middle %.2f, 99 of 100 below %.1f, worst %.1f | standing still %.1f %% of a sample | fallen in differently %d%n"
                    label t (/ t32 t) (double (median errs)) (double (nth errs (quot (* 99 (count errs)) 100))) (double (last errs)) (* 100.0 (/ still (double (count errs)))) wrong)))
        (< off 1e-4)))))
(defn look
  "Pictures after `steps` steps: 32-bit, all 16-bit, 16-bit storage at every step and every 100 steps."
  [n steps file]
  (with-gpu n
    (fn [{:keys [pic orb buf write kern finish read]}]
      (let [st (gs/start-state n) bs (mapv (fn [_] (buf (* 4 n))) st) reset (fn [] (doseq [[b a] (map vector bs st)] (write b (fseg a))))
            h (buf (* 12 n)) six (vec (take 6 bs)) out (fn [] (finish) (mapv (fn [b] (let [a (float-array n)] (read b (fseg a)) a)) bs))
            in (kern pic "to_h" (conj six h) n) back (kern pic "from_h" (conj six h) n)
            run (fn [k times] (dotimes [i times] (k) (when (zero? (mod i 20)) (finish))) (finish))
            snap (fn [k sub] (reset) (in) (run k (quot steps sub)) (let [a (do (back) (out)) _ (do (run k (quot 100 sub)) (back)) b (out)] [a b]))
            r0 (do (reset) (run (kern orb "orbit_steps" (conj bs 100) n) (quot steps 100)) (out))
            r1 (do (run (kern orb "orbit_steps" (conj bs 100) n) 1) (out))
            all [["32 bit" [r0 r1]] ["all 16" (snap (kern pic "step_all16" [h (bs 6) 100] n) 100)]
                 ["stored 16 every step" (snap (kern pic "step_store16" [h (bs 6) 1] n) 1)]
                 ["stored 16 every 100 steps" (snap (kern pic "step_store16" [h (bs 6) 100] n) 100)]]
            img (java.awt.image.BufferedImage. 1800 1800 java.awt.image.BufferedImage/TYPE_INT_RGB)
            energy (fn [r i] (let [i (int i) g (fn [k] (double (aget ^floats (r k) i))) d (Math/sqrt (+ (* (g 0) (g 0)) (* (g 1) (g 1)) (* (g 2) (g 2)) 1e-4))] (- (* 0.5 (+ (* (g 3) (g 3)) (* (g 4) (g 4)) (* (g 5) (g 5)))) (/ 1.0 d))))]
        (doseq [[j [nm [a b]]] (map-indexed vector all)]
          (let [p (int-array 810000) [x y z u v w hh] a idx (range 1 (quot n 2) 7)
                live (filter #(zero? (aget ^floats (r0 6) (int %))) idx)
                err (sort (map (fn [i] (let [i (int i) d (fn [k] (- (double (aget ^floats (a k) i)) (double (aget ^floats (r0 k) i)))) e (* 391.3 (Math/sqrt (+ (* (d 0) (d 0)) (* (d 1) (d 1)) (* (d 2) (d 2)))))] (if (< e 1e9) e 1e9))) live))
                still3 (count (filter (fn [i] (let [i (int i)] (every? (fn [k] (== (aget ^floats (a k) i) (aget ^floats (b k) i))) [0 1 2]))) live))
                still (count (filter (fn [i] (let [i (int i)] (every? (fn [k] (== (aget ^floats (a k) i) (aget ^floats (b k) i))) [0 1]))) live))
                de (sort (map (fn [i] (let [e (energy st i)] (let [d (Math/abs (double (/ (- (double (energy a i)) (double e)) (double e))))] (if (< d 1e9) d 1e9)))) live))]
            (Plot/all p lut x y z u v w (float 0.8) (float 0.6))
            (.setRGB img (* 900 (mod j 2)) (* 900 (quot j 2)) 900 900 p 0 900)
            (printf "LOOK %-26s after %d steps: distance from 32 bit, middle particle %.1f pixels, 99 of 100 below %.1f | same x and y 100 steps later %.1f %%, x y and z %.1f %% | energy off, middle %.2e | fallen in %d%n"
                    nm steps (double (nth err (quot (count err) 2))) (double (nth err (quot (* 99 (count err)) 100))) (* 100.0 (/ still (double (count live)))) (* 100.0 (/ still3 (double (count live)))) (double (nth de (quot (count de) 2))) (count (filter pos? hh)))))
        (let [g (.createGraphics img)]
          (.setFont g (java.awt.Font. "SansSerif" java.awt.Font/BOLD 40)) (.setColor g java.awt.Color/WHITE)
          (doseq [[j t] (map-indexed vector ["32 bit (right)" "Everything in 16 bit" "16-bit storage, every step" "16-bit storage, every 100 steps"])]
            (.drawString g ^String t (int (+ 30 (* 900 (mod j 2)))) (int (+ 60 (* 900 (quot j 2)))))))
        (javax.imageio.ImageIO/write img "png" (io/file file))))))
(defn -main [what & args]
  (let [[n c s] (map #(if (re-matches #"\d+" %) (parse-long %) %) args)]
    (let [ok (case what "picture" (picture n c (boolean s)) "physics" (physics n c s) "look" (look n c s))]
      (flush) (shutdown-agents) (System/exit (if (and (not= what "look") (not ok)) 2 0)))))
