(ns ^{:clj-kondo/config '{:linters {:unresolved-symbol {:exclude [V3 x y z vdot-val v*-val v+-val ->V3 pass!-id pass!-val carry!-id carry!-val]}}}}
 valhalla.viz
  "Live Swing renderer for a black-hole particle sim that actually eats.
  Seven switchable step implementations over the same particle state:
    1 identity - per-particle deftype IV3 objects, vector math in small defns
    2 value    - the identical source, compiled against a JEP 401 (defvalue V3)
    3 arrays   - hand-written primitive double math, no objects
    4 naive    - particles live in Object[] of V3 value objects (E2 in docs/03)
  Modes 5/6 carry p/v across substeps (identity / value, E9).
  Mode 7 uses the JDK Vector API for the same physics as mode 3.
  Multicore: particles never interact, so each frame splits them into CHUNKS
  disjoint slices run on a fixed daemon pool (P toggles, ]/[ set threads).
  Results are bit-identical for any thread count.
  Run:  ./run28 -M:valhalla -m valhalla.viz [n]
        ./run28 -M:valhalla -m valhalla.viz --headless [n]
        ./run28 -M:valhalla -m valhalla.viz --headless [n] --threads 1,2,4,8"
  (:require [valhalla.defvalue :refer [defvalue]]
            [valhalla.ui :as ui]
            [valhalla.simd :as simd])
  (:import (java.awt Graphics2D GraphicsEnvironment)
           (java.awt.event KeyEvent)
           (java.awt.image BufferedImage)
           (java.util SplittableRandom)
           (java.util.concurrent Callable ExecutorService Executors Future ThreadFactory)
           (java.util.concurrent.atomic AtomicLong)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defvalue V3 [^double x ^double y ^double z])
(deftype IV3 [^double x ^double y ^double z])

;; ---------------------------------------------------------------------------
;; Physics parameters (this namespace's own; not shared with blackhole.clj)
(def ^:const GM 1.0)
(def ^:const SOFT 1.0e-4)
(def ^:const DT 5.0e-4)
(def ^:const HORIZON 0.04)
(def ^:const HORIZON2 (* HORIZON HORIZON))
(def ^:const TILT 0.35)
(def ^:const SIZE 900)

;; ---------------------------------------------------------------------------
;; Spawning. State is `arrs` = [px py pz vx vy vz] (double[] each).
(defn spawn-into!
  "Place particle i on the disk with r in [rmin,rmax], tangential speed
  f * circular speed with f in [0.55,1.0] (eccentric, so low f plunges)."
  [arrs i ^SplittableRandom rng rmin rmax]
  (let [i (long i) rmin (double rmin) rmax (double rmax)
        [^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        r  (+ rmin (* (- rmax rmin) (.nextDouble rng)))
        th (* 2.0 Math/PI (.nextDouble rng))
        f  (+ 0.55 (* 0.45 (.nextDouble rng)))
        sp (* f (Math/sqrt (/ GM r)))
        c  (Math/cos th) s (Math/sin th)]
    (aset px i (* r c)) (aset py i (* r s))
    (aset pz i (* 0.03 r (- (.nextDouble rng) 0.5)))
    (aset vx i (* -1.0 sp s)) (aset vy i (* sp c)) (aset vz i 0.0)
    nil))

(defn respawn!
  "Eaten particle returns at the outer rim, r in [0.85, 1.0]."
  [arrs ^long i rng]
  (spawn-into! arrs i rng 0.85 1.0))

(defn make-arrs [^long n] (vec (repeatedly 6 #(double-array n))))

(defn init-arrs! [arrs ^SplittableRandom rng]
  (let [n (alength ^doubles (first arrs))]
    (dotimes [i n] (spawn-into! arrs i rng 0.25 1.0))
    arrs))

;; ---------------------------------------------------------------------------
;; One macro writes the vector ops + sweep for a class, so identity and value
;; are byte-for-byte the same Clojure source.
(defn- fld [obj f] (list '. obj (symbol (str "-" f))))

(defmacro def-hybrid [cls sfx]
  (let [nm   #(symbol (str % sfx))
        t    #(vary-meta % assoc :tag cls)
        [a b p v acc v2 p2] (map t '[a b p v acc v2 p2])
        dbl  #(vary-meta % assoc :tag 'double)
        mk   (fn [& xs] `(new ~cls ~@xs))
        binds (vec (mapcat (fn [s i] [(vary-meta s assoc :tag 'doubles) (list 'nth 'arrs i)])
                           '[px py pz vx vy vz] (range)))
        put  (fn [[ax ay az] o]
               [(list 'aset ax 'i (fld o 'x)) (list 'aset ay 'i (fld o 'y)) (list 'aset az 'i (fld o 'z))])]
    `(do
       (defn ~(nm "v+") ~(t [a b])
         ~(mk `(+ ~(fld a 'x) ~(fld b 'x)) `(+ ~(fld a 'y) ~(fld b 'y)) `(+ ~(fld a 'z) ~(fld b 'z))))
       (defn ~(nm "v*") ~(t [a (dbl 'k)])
         ~(mk `(* ~(fld a 'x) ~'k) `(* ~(fld a 'y) ~'k) `(* ~(fld a 'z) ~'k)))
       (defn ~(nm "vdot") ~(with-meta [a b] {:tag 'double})
         (+ (* ~(fld a 'x) ~(fld b 'x)) (* ~(fld a 'y) ~(fld b 'y)) (* ~(fld a 'z) ~(fld b 'z))))
       ;; one sweep over particles [start,end); returns number eaten.
       ;; (>4 args, so no primitive signature: coerced once per call instead.)
       (defn ~(nm "pass!") ~'[arrs dt damp rng start end]
         (let [~@binds
               ~'dt (double ~'dt) ~'damp (double ~'damp)
               ~'n (long ~'end)]
           (loop [~'i (long ~'start) ~'eaten 0]
             (if (< ~'i ~'n)
               (let [~p   ~(mk `(aget ~'px ~'i) `(aget ~'py ~'i) `(aget ~'pz ~'i))
                     ~v   ~(mk `(aget ~'vx ~'i) `(aget ~'vy ~'i) `(aget ~'vz ~'i))
                     ~'r2 (~(nm "vdot") ~p ~p)
                     ~'d2 (+ ~'r2 SOFT)
                     ~acc (~(nm "v*") ~p (/ (- GM) (* ~'d2 (Math/sqrt ~'d2))))
                     ~v2  (~(nm "v*") (~(nm "v+") ~v (~(nm "v*") ~acc ~'dt)) ~'damp)
                     ~p2  (~(nm "v+") ~p (~(nm "v*") ~v2 ~'dt))]
                 (if (< ~'r2 HORIZON2)
                   (do (respawn! ~'arrs ~'i ~'rng)
                       (recur (inc ~'i) (inc ~'eaten)))
                   (do ~@(put '[px py pz] p2) ~@(put '[vx vy vz] v2)
                       (recur (inc ~'i) ~'eaten))))
               ~'eaten))))
       ;; Modes 5/6: per particle, carry p and v as LOOP LOCALS across all
       ;; substeps (write back once per frame). The vectors now cross a loop
       ;; phi -- where escape analysis gives up on identity objects but value
       ;; objects still scalarize (E3). An eaten particle sits out the rest of
       ;; the frame's substeps, so eaten counts differ slightly from modes 1-4.
       (defn ~(nm "carry!") ~'[arrs damp substeps rng start end]
         (let [~@binds
               ~'damp (double ~'damp) ~'substeps (long ~'substeps)
               ~'n (long ~'end)
               ~'dt DT]
           (loop [~'i (long ~'start) ~'eaten 0]
             (if (< ~'i ~'n)
               (let [~'gone (loop [~'s 0
                                   ~p ~(mk `(aget ~'px ~'i) `(aget ~'py ~'i) `(aget ~'pz ~'i))
                                   ~v ~(mk `(aget ~'vx ~'i) `(aget ~'vy ~'i) `(aget ~'vz ~'i))]
                              (if (< ~'s ~'substeps)
                                (let [~'r2 (~(nm "vdot") ~p ~p)
                                      ~'d2 (+ ~'r2 SOFT)
                                      ~acc (~(nm "v*") ~p (/ (- GM) (* ~'d2 (Math/sqrt ~'d2))))
                                      ~v2  (~(nm "v*") (~(nm "v+") ~v (~(nm "v*") ~acc ~'dt)) ~'damp)
                                      ~p2  (~(nm "v+") ~p (~(nm "v*") ~v2 ~'dt))]
                                  (if (< ~'r2 HORIZON2)
                                    1
                                    (recur (inc ~'s) ~p2 ~v2)))
                                (do ~@(put '[px py pz] p) ~@(put '[vx vy vz] v) 0)))]
                 (if (== 1 (long ~'gone))
                   (do (respawn! ~'arrs ~'i ~'rng) (recur (inc ~'i) (inc ~'eaten)))
                   (recur (inc ~'i) ~'eaten)))
               ~'eaten)))))))

(def-hybrid IV3 "-id")
(def-hybrid V3 "-val")

;; ---------------------------------------------------------------------------
;; Mode 3: hand-written primitives, over particles [start,end)
(defn pass-arr! [arrs dt damp rng start end]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        dt (double dt) damp (double damp)
        n (long end)]
    (loop [i (long start) eaten 0]
      (if (< i n)
        (let [x (aget px i) y (aget py i) z (aget pz i)
              r2 (+ (* x x) (* y y) (* z z))
              d2 (+ r2 SOFT)
              k  (* dt (/ (- GM) (* d2 (Math/sqrt d2))))
              nvx (* damp (+ (aget vx i) (* x k)))
              nvy (* damp (+ (aget vy i) (* y k)))
              nvz (* damp (+ (aget vz i) (* z k)))]
          (if (< r2 HORIZON2)
            (do (respawn! arrs i rng) (recur (inc i) (inc eaten)))
            (do (aset vx i nvx) (aset vy i nvy) (aset vz i nvz)
                (aset px i (+ x (* nvx dt))) (aset py i (+ y (* nvy dt))) (aset pz i (+ z (* nvz dt)))
                (recur (inc i) eaten))))
        eaten))))

;; Same chunk boundaries and random stream as mode 3.
(defn- respawn-simd! [state ^long i _ rng]
  (respawn! state i rng))

(simd/def-pass pass-simd! :double :live respawn-simd!)

;; Mode 4: Object[] of V3 value objects. st = [pos vel arrs]; the range
;; slices the Object[] pair exactly as the other modes slice the double[]s.
(defn pass-naive! [st dt damp rng start end]
  (let [[^objects pos ^objects vel arrs] st
        [^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        dt (double dt) damp (double damp)
        n (long end)]
    (loop [i (long start) eaten 0]
      (if (< i n)
        (let [^V3 p (aget pos i)
              ^V3 v (aget vel i)
              r2  (vdot-val p p)
              d2  (+ r2 SOFT)
              ^V3 acc (v*-val p (/ (- GM) (* d2 (Math/sqrt d2))))
              ^V3 v2  (v*-val (v+-val v (v*-val acc dt)) damp)
              ^V3 p2  (v+-val p (v*-val v2 dt))]
          (if (< r2 HORIZON2)
            (do (respawn! arrs i rng)
                (aset pos i (->V3 (aget px i) (aget py i) (aget pz i)))
                (aset vel i (->V3 (aget vx i) (aget vy i) (aget vz i)))
                (recur (inc i) (inc eaten)))
            (do (aset pos i p2) (aset vel i v2) (recur (inc i) eaten))))
        eaten))))

(defn naive-sync-in!
  "Rebuild the V3 object arrays from the primitive arrays (on mode switch)."
  [arrs]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        n (alength px) pos (object-array n) vel (object-array n)]
    (dotimes [i n]
      (aset pos i (->V3 (aget px i) (aget py i) (aget pz i)))
      (aset vel i (->V3 (aget vx i) (aget vy i) (aget vz i))))
    [pos vel arrs]))

(defn naive-sync-out!
  "Copy V3 objects into the primitive arrays so the renderer can read them."
  [st]
  (let [[^objects pos ^objects vel arrs] st
        [^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs]
    (dotimes [i (alength pos)]
      (let [^V3 p (aget pos i) ^V3 v (aget vel i)]
        (aset px i (.-x p)) (aset py i (.-y p)) (aset pz i (.-z p))
        (aset vx i (.-x v)) (aset vy i (.-y v)) (aset vz i (.-z v))))))

;; ---------------------------------------------------------------------------
;; Chunked stepping. Particles never interact (each feels only the hole), so
;; the index range splits into CHUNKS disjoint slices and each slice runs ALL
;; of a frame's substeps on its own: one fork/join per frame, no per-substep
;; barrier, no locks (a task writes only its own slice). Each chunk owns its
;; respawn RNG, and CHUNKS is fixed (independent of the thread count), so the
;; result is bit-identical on 1, 2, 4 or 8 threads; only the speed changes.
(def ^:const CHUNKS 32)

(defn chunk-rngs
  "CHUNKS independent respawn RNGs, split deterministically off `rng`."
  [^SplittableRandom rng]
  (vec (repeatedly CHUNKS #(.split rng))))

(defn- chunk-bounds ^longs [^long n ^long chunks]
  (let [b (long-array (inc chunks))]
    (dotimes [k (inc chunks)] (aset b k (quot (* k n) chunks)))
    b))

(defn run-chunk
  "All `substeps` of one frame for particles [start,end). Returns eaten.
  Modes 1-4 and 7 loop substeps outside the particle loop, as before; with a single
  chunk over [0,n) that is exactly the original whole-array order."
  [mode arrs naive damp substeps rng start end]
  (let [damp (double damp) substeps (long substeps)]
    (case (long mode)
      5 (long (carry!-id arrs damp substeps rng start end))
      6 (long (carry!-val arrs damp substeps rng start end))
      (loop [s 0 eaten 0]
        (if (< s substeps)
          (recur (inc s)
                 (+ eaten
                    (long (case (long mode)
                            1 (pass!-id arrs DT damp rng start end)
                            2 (pass!-val arrs DT damp rng start end)
                            3 (pass-arr! arrs DT damp rng start end)
                            4 (pass-naive! naive DT damp rng start end)
                            7 (pass-simd! arrs DT damp rng start end)))))
          eaten)))))

;; Pool: fixed-size, daemon threads; rebuilt when the size changes.
(defonce ^:private pool-state (atom {:threads 0 :pool nil}))

(defn pool
  "ExecutorService with `threads` daemon threads (nil for 1: run inline)."
  ^ExecutorService [threads]
  (let [threads (long threads)]
    (when (> threads 1)
      (let [{:keys [pool] :as st} @pool-state]
        (if (= threads (long (:threads st)))
          pool
          (locking pool-state
            (let [st @pool-state]
              (if (= threads (long (:threads st)))
                (:pool st)
                (let [ctr (AtomicLong.)
                      tf  (reify ThreadFactory
                            (newThread [_ r]
                              (doto (Thread. r (str "viz-sim-" (.incrementAndGet ctr)))
                                (.setDaemon true))))
                      p   (Executors/newFixedThreadPool (int threads) tf)]
                  (when-let [^ExecutorService old (:pool st)] (.shutdown old))
                  (reset! pool-state {:threads threads :pool p})
                  p)))))))))

(defn pool-threads
  "The live Threads of the current pool (for per-thread allocation)."
  []
  (filter #(.startsWith (.getName ^Thread %) "viz-sim-") (.keySet (Thread/getAllStackTraces))))

(defn- step-chunks [mode arrs naive damp substeps rngs ^ExecutorService ex]
  (let [n      (alength ^doubles (first arrs))
        chunks (count rngs)
        b      (chunk-bounds n chunks)
        task   (fn [^long k]
                 (run-chunk mode arrs naive damp substeps (nth rngs k) (aget b k) (aget b (inc k))))]
    (if (nil? ex)
      (loop [k 0 e 0]
        (if (< k chunks) (recur (inc k) (+ e (long (task k)))) e))
      (let [futs (.invokeAll ex ^java.util.Collection
                             (mapv (fn [k] (reify Callable (call [_] (task k)))) (range chunks)))]
        (loop [fs (seq futs) e 0]
          (if fs
            (recur (next fs) (+ e (long (.get ^Future (first fs)))))
            e))))))

(defn step!
  "Advance `substeps` steps in the given mode. `naive` is the state from
  naive-sync-in! (mode 4 only). Returns number eaten.
  `rng` is either one SplittableRandom (legacy: a single chunk over all
  particles, identical to the original serial loop; the JMH E9Sim harness
  uses this) or a vector of chunk RNGs from `chunk-rngs` (chunked; run on
  `ex`, an ExecutorService, or inline when ex is nil)."
  ([mode arrs naive drag substeps rng] (step! mode arrs naive drag substeps rng nil))
  ([mode arrs naive drag substeps rng ex]
   (let [damp (- 1.0 (* (double drag) DT)) substeps (long substeps)]
     (if (vector? rng)
       (step-chunks mode arrs naive damp substeps rng ex)
       (run-chunk mode arrs naive damp substeps rng 0 (alength ^doubles (first arrs)))))))

(def modes [1 2 3 4 5 6 7])
(def mode-names {1 "identity" 2 "value" 3 "arrays" 4 "naive" 5 "id-carry" 6 "val-carry" 7 "SIMD"})

;; ---------------------------------------------------------------------------
;; Headless benchmark
(def ^:private headless-cols
  [["mode" "%-9s" "%-9s"] ["ms/frame" "%10s" "%10.3f"] ["sim fps" "%9s" "%9.0f"] ["eaten" "%8s" "%8d"]])

(defn headless [n]
  (println "java" (System/getProperty "java.version") "| particles" n "| 300 frames/mode | substeps 8 | drag 0.15")
  (ui/table-header headless-cols)
  (doseq [mode modes]
    (let [rng   (SplittableRandom. 42)
          arrs  (init-arrs! (make-arrs n) rng)
          naive (when (= mode 4) (naive-sync-in! arrs))
          t0    (System/nanoTime)
          eaten (loop [f 0 e 0]
                  (if (< f 300) (recur (inc f) (+ e (long (step! mode arrs naive 0.15 8 rng)))) e))
          ms    (/ (- (System/nanoTime) t0) 1e6 300)]
      (ui/table-row headless-cols [(mode-names mode) ms (/ 1000.0 (double ms)) eaten])))
  (flush))

;; Parallel headless benchmark: every mode x thread count, fresh world (seed
;; 42) each run, 30 warmup frames then 100 timed. Eaten must match across
;; thread counts (CHUNKS is fixed), which the table shows directly.
(defn- total-alloc-bytes
  "Bytes allocated by ALL live threads so far (falls back to caller + sim pool)."
  ^long [] (ui/total-alloc-bytes pool-threads))

(def ^:private threads-cols
  [["mode" "%-9s" "%-9s"] ["threads" "%7s" "%7d"] ["ms/frame" "%9s" "%9.3f"] ["sim fps" "%8s" "%8.0f"]
   ["speedup" "%8s" "%7.2fx"] ["MB/frame" "%9s" "%9.2f"] ["GC ms/f" "%8s" "%8.2f"] ["eaten" "%7s" "%7d"]])

(defn headless-threads [n thread-counts]
  (let [warm 30 frames 100]
    (println "java" (System/getProperty "java.version") "| particles" n "| cores" (.availableProcessors (Runtime/getRuntime))
             "|" CHUNKS "chunks |" warm "warmup +" frames "timed frames | substeps 8 | drag 0.15")
    (ui/table-header threads-cols)
    (doseq [mode modes]
      (let [base (volatile! nil)]
        (doseq [t thread-counts]
          (let [rng   (SplittableRandom. 42)
                arrs  (init-arrs! (make-arrs n) rng)
                rngs  (chunk-rngs rng)
                naive (when (= mode 4) (naive-sync-in! arrs))
                ex    (pool t)
                run   (fn [^long k] (loop [f 0 e 0]
                                      (if (< f k) (recur (inc f) (+ e (long (step! mode arrs naive 0.15 8 rngs ex)))) e)))
                _     (run warm)
                a0 (total-alloc-bytes) g0 (ui/gc-ms) t0 (System/nanoTime)
                eaten (run frames)
                t1 (System/nanoTime) g1 (ui/gc-ms) a1 (total-alloc-bytes)
                ms (/ (- t1 t0) 1e6 frames)
                _  (when (nil? @base) (vreset! base ms))]
            (ui/table-row threads-cols
                          [(mode-names mode) (long t) ms (/ 1000.0 ms) (/ (double @base) ms)
                           (/ (- a1 a0) 1048576.0 frames) (/ (- g1 g0) (double frames)) eaten])
            (flush))))))
  (flush))

;; ---------------------------------------------------------------------------
;; Rendering
(set! *unchecked-math* false)
(def ^:private ^"[I" lut
  "256-entry packed RGB: slow = deep red/orange, fast = yellow-white (dim: overlaps accumulate)."
  (let [stops [[0.0 [90 8 2]] [0.35 [235 70 10]] [0.65 [255 175 45]] [1.0 [255 245 215]]]
        gain 0.5
        out (int-array 256)]
    (dotimes [i 256]
      (let [t (/ i 255.0)
            [[t0 c0] [t1 c1]] (or (first (filter (fn [[[_ _] [b _]]] (<= t b)) (partition 2 1 stops)))
                                  (last (partition 2 1 stops)))
            u (/ (- t t0) (- t1 t0))
            ch (fn [k] (long (* gain (+ (* (- 1 u) (nth c0 k)) (* u (nth c1 k))))))]
        (aset out i (unchecked-int (bit-or (bit-shift-left (ch 0) 16) (bit-shift-left (ch 1) 8) (ch 2))))))
    out))
(set! *unchecked-math* :warn-on-boxed)

(defn fade! [^ints pix]
  (let [n (alength pix)]
    (loop [i 0]
      (when (< i n)
        (let [p (aget pix i)
              r (bit-shift-right (* (bit-and (bit-shift-right p 16) 255) 220) 8)
              g (bit-shift-right (* (bit-and (bit-shift-right p 8) 255) 220) 8)
              b (bit-shift-right (* (bit-and p 255) 220) 8)]
          (aset pix i (unchecked-int (bit-or (bit-shift-left r 16) (bit-shift-left g 8) b)))
          (recur (inc i)))))))

(defn plot!
  "Additively plot each particle with saturating add, coloured by speed."
  [^ints pix arrs ^doubles cam]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        scale (aget cam 0) cx (aget cam 1) cy (aget cam 2) ct (aget cam 3) st (aget cam 4)
        n (alength px) w SIZE]
    (loop [i 0]
      (when (< i n)
        (let [sx (long (+ cx (* scale (aget px i))))
              sy (long (+ cy (* scale (+ (* ct (aget py i)) (* st (aget pz i))))))]
          (when (and (>= sx 0) (< sx w) (>= sy 0) (< sy w))
            (let [ux (aget vx i) uy (aget vy i) uz (aget vz i)
                  sp (Math/sqrt (+ (* ux ux) (* uy uy) (* uz uz)))
                  ti (max 0 (min 255 (long (* 255.0 (/ (- sp 0.8) 4.2)))))
                  c  (aget lut ti)
                  idx (+ (* sy w) sx)
                  q  (aget pix idx)
                  r (min 255 (+ (bit-and (bit-shift-right q 16) 255) (bit-and (bit-shift-right c 16) 255)))
                  g (min 255 (+ (bit-and (bit-shift-right q 8) 255) (bit-and (bit-shift-right c 8) 255)))
                  b (min 255 (+ (bit-and q 255) (bit-and c 255)))]
              (aset pix idx (unchecked-int (bit-or (bit-shift-left r 16) (bit-shift-left g 8) b))))))
        (recur (inc i))))))

(defn draw-hole!
  "Black horizon disk plus a bright photon ring at 1.5x horizon: a white-hot
  2px core with an additive gold glow falling off over ~6px."
  [^ints pix ^doubles cam]
  (let [scale (aget cam 0) cx (aget cam 1) cy (aget cam 2)
        hr (* HORIZON scale) pr (* 1.5 hr) glow 6.0
        x0 (max 0 (long (- cx pr glow 1))) x1 (min (dec SIZE) (long (+ cx pr glow 1)))
        y0 (max 0 (long (- cy pr glow 1))) y1 (min (dec SIZE) (long (+ cy pr glow 1)))]
    (loop [y y0]
      (when (<= y y1)
        (loop [x x0]
          (when (<= x x1)
            (let [d   (Math/hypot (- (double x) cx) (- (double y) cy))
                  off (Math/abs (- d pr))
                  idx (+ (* y SIZE) x)]
              (cond
                (< d hr)    (aset pix idx 0)
                (< off 1.1) (aset pix idx (unchecked-int 0xFFFDF4))
                (< off glow)
                (let [k (let [u (- 1.0 (/ off glow))] (* u u))
                      q (aget pix idx)
                      r (min 255 (+ (bit-and (bit-shift-right q 16) 255) (long (* k 255.0))))
                      g (min 255 (+ (bit-and (bit-shift-right q 8) 255) (long (* k 200.0))))
                      b (min 255 (+ (bit-and q 255) (long (* k 110.0))))]
                  (aset pix idx (unchecked-int (bit-or (bit-shift-left r 16) (bit-shift-left g 8) b))))))
            (recur (inc x))))
        (recur (inc y))))))

;; ---------------------------------------------------------------------------
;; App state
(defonce app (atom nil))

(defn- fresh-world [n]
  (let [rng  (SplittableRandom. 42)
        arrs (init-arrs! (make-arrs n) rng)]
    {:rng rng :rngs (chunk-rngs rng) :arrs arrs :naive nil}))

(defn- switch-mode! [mode]
  (swap! app (fn [a]
               (let [w (:world a)]
                 (-> a (assoc :mode mode)
                     (assoc-in [:world :naive] (when (= mode 4) (naive-sync-in! (:arrs w)))))))))

(defn- reset-world! []
  (swap! app (fn [a]
               (let [w (fresh-world (:n a))]
                 (-> a (assoc :world (cond-> w (= (:mode a) 4) (assoc :naive (naive-sync-in! (:arrs w)))))
                     (assoc :eaten 0 :rate-t (System/nanoTime) :rate-e 0 :rate 0.0))))))

(defn- on-key [^KeyEvent e]
  (let [c (.getKeyChar e)]
    (case c
      \1 (switch-mode! 1) \2 (switch-mode! 2) \3 (switch-mode! 3) \4 (switch-mode! 4)
      \5 (switch-mode! 5) \6 (switch-mode! 6) \7 (switch-mode! 7)
      \space (swap! app update :paused not)
      (\p \P) (swap! app update :parallel not)
      \] (swap! app update :threads #(min (.availableProcessors (Runtime/getRuntime)) (inc (long %))))
      \[ (swap! app update :threads #(max 1 (dec (long %))))
      (\r \R) (reset-world!)
      \D (swap! app update :drag #(min 5.0 (+ (double %) 0.05)))
      \d (swap! app update :drag #(max 0.0 (- (double %) 0.05)))
      \S (swap! app update :substeps #(min 256 (* 2 (long %))))
      \s (swap! app update :substeps #(max 1 (quot (long %) 2)))
      \u001b (System/exit 0)
      nil)))

(defn- frame-once!
  "step -> render. Returns nothing; updates the app atom's stats."
  [^ints pix ^doubles cam]
  (let [{:keys [mode paused drag substeps world parallel threads]} @app
        {:keys [arrs naive rngs]} world]
    (when-not paused
      (let [ex (when parallel (pool threads))
            t0 (System/nanoTime)
            e  (step! mode arrs naive drag substeps rngs ex)
            t1 (System/nanoTime)]
        (when (= mode 4) (naive-sync-out! naive))
        (let [ms (/ (- t1 t0) 1e6)]
          (swap! app (fn [a] (-> a (update :eaten + e)
                                 (update :sim-ms #(if (zero? (double %)) ms (+ (* 0.92 (double %)) (* 0.08 ms))))
                                 (update-in [:mode-ms [mode (if (:parallel a) (:threads a) 1)]] #(if (nil? %) ms (+ (* 0.92 (double %)) (* 0.08 ms))))))))
        (fade! pix)
        (plot! pix arrs cam)
        (draw-hole! pix cam)))))

(defn- update-rates! []
  (let [now (System/nanoTime)
        {:keys [rate-t rate-e eaten]} @app
        dt (/ (- now (long rate-t)) 1e9)]
    (when (>= dt 1.0)
      (swap! app assoc :rate (/ (double (- (long eaten) (long rate-e))) dt)
             :rate-t now :rate-e eaten))))

(defn- hud-draw! [^Graphics2D g st]
  (let [{:keys [mode n sim-ms eaten rate drag substeps paused mode-ms parallel threads]} st
        cores (.availableProcessors (Runtime/getRuntime))
        eff  (if parallel (long threads) 1)
        sim-fps (when (pos? (double sim-ms)) (/ 1000.0 (double sim-ms)))
        text! ui/text! pill! ui/pill! c-text ui/c-text c-active ui/c-active]
    (ui/antialias! g)
    ;; mode bar
    (ui/mode-bar! g modes mode #(str % " " (mode-names %)) #(get mode-ms [% eff]))
    ;; readouts
    (.setFont g (ui/bold 15))
    (text! g c-text (format "mode %d: %s   particles %,d   eaten %,d (%,.0f/s)"
                            mode (mode-names mode) n eaten (double rate)) 16 82)
    (text! g c-text (format "sim %s fps (%.2f ms) on %d thr%s   screen %.0f fps, paint %.1f ms"
                            (if sim-fps (format "%.0f" sim-fps) "-") (double sim-ms) eff
                            (if (= 1 eff) "" "s")
                            (double (or (:screen-fps st) 0.0)) (double (or (:paint-ms st) 0.0))) 16 102)
    ;; inputs
    (let [x (pill! g 16 112 "P parallel" (if parallel " ON " " OFF ") (when parallel ui/c-on))]
      (pill! g x 112 "[ ] threads"
             (if parallel (format "%d of %d cores" eff cores) (format "1 (of %d, off)" cores))
             (when parallel c-active)))
    (let [x (pill! g 16 144 "D d drag" (format "%.2f" (double drag)) c-active)
          x (pill! g x 144 "S s substeps" (str substeps) c-active)]
      (pill! g x 144 "R" "reset" nil))
    (ui/pause-or-running! g paused 180)))

(def ^:const HUD-H 224)   ; control strip height (HUD content ends ~y=212)
(def ^:const HUD-W 900)   ; natural width of the mode bar

(defn display-size
  "Sim display size S given available screen height: min(SIZE, availH - HUD-H - 40)."
  ^long [^long avail-h]
  (long SIZE))  ; no scaling: always 1:1 (scaled drawImage was slow and caused tearing)

(defn paint-panel!
  "Paint solid strip + HUD on top, the s x s sim image 1:1 below it, centered."
  [^Graphics2D g ^BufferedImage img st _s w]
  (ui/paint-strip! g img HUD-H w hud-draw! st))

(defn run-window [n]
  ;; Window, HUD strip and triple buffering live in valhalla.ui/run-window!.
  (let [avail-h (.height (.getMaximumWindowBounds (GraphicsEnvironment/getLocalGraphicsEnvironment)))
        s (display-size avail-h)
        w (max s (long HUD-W))
        cam (double-array [(/ SIZE 2.0 1.15) (/ SIZE 2.0) (/ SIZE 2.0) (Math/cos TILT) (Math/sin TILT)])
        world (fresh-world n)]
    (reset! app {:mode 1 :paused false :drag 0.40 :substeps 8 :n n :world world
                 :parallel false :threads (.availableProcessors (Runtime/getRuntime))
                 :eaten 0 :sim-ms 0.0 :fps 0.0 :rate 0.0
                 :rate-t (System/nanoTime) :rate-e 0})
    (ui/run-window! {:title "Valhalla black hole" :img-w SIZE :img-h SIZE :hud-h HUD-H :w w
                     :app app
                     :frame! (fn [pix] (frame-once! pix cam))
                     :after! update-rates!
                     :hud-draw! hud-draw!
                     :on-key on-key
                     :thread "viz-render"})))

(defn -main [& args]
  (let [headless? (some #{"--headless"} args)
        [threads-arg] (keep (fn [[a b]] (when (= a "--threads") b)) (partition 2 1 args))
        thread-counts (some->> threads-arg (re-seq #"\d+") (mapv parse-long))
        nums (->> args (remove #{"--headless" "--threads"}) (remove #{threads-arg}))
        n (or (some-> (first nums) parse-long) 150000)]
    (cond
      (and headless? thread-counts) (do (headless-threads n thread-counts) (shutdown-agents))
      headless? (do (headless n) (shutdown-agents))
      :else (run-window n))))
