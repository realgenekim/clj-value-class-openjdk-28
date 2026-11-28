(ns ^{:clj-kondo/config '{:linters {:unresolved-symbol {:exclude [acc-id vdot-id v*-id v+-id pass!-id carry!-id]}}}}
 valhalla.bench.ident
  "Identity-only benchmark code. Loads on any JDK 21+ WITHOUT --enable-preview,
  so the same code runs on HotSpot C2 and on GraalVM's JIT.

  Contains:
    def-acc   the E3 accumulator macro. Instantiated here for deftype IV3
              (acc-id); valhalla.bench.value instantiates the same macro for
              defvalue V3 (acc-val), so both are the same Clojure source.
    sim       a copy of valhalla.viz's identity-side sim (modes 1, 3, 5).
              viz.clj defines a defvalue class at load, so it cannot load
              without preview. The physics below is copied verbatim from
              viz.clj (constants, spawn, def-hybrid, pass-arr!, step!);
              only the value-class instantiation and modes 2/4/6 are left out.")

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(deftype IV3 [^double x ^double y ^double z])

;; ---------------------------------------------------------------------------
;; E3: a 3-vector accumulator carried through `loop` (crosses the loop phi).
(defmacro def-acc
  "(def-acc acc-id IV3) defines (acc-id n): carry a `cls` accumulator through
  n loop iterations and return it."
  [fname cls]
  (let [acc (with-meta 'acc {:tag cls})]
    `(defn ~fname [~(with-meta 'n {:tag 'long})]
       (loop [i# 0 ~acc (new ~cls 0.0 1.0 0.0)]
         (if (< i# ~'n)
           (let [d# (double i#)]
             (recur (inc i#)
                    (new ~cls
                         (+ (. ~acc ~'-x) d#)
                         (* (. ~acc ~'-y) 0.9999999)
                         (+ (. ~acc ~'-z) (* (. ~acc ~'-x) 1.0e-12)))))
           ~acc)))))

(def-acc acc-id IV3)

;; ---------------------------------------------------------------------------
;; Copied from valhalla.viz (physics parameters, spawning, def-hybrid).
(def ^:const GM 1.0)
(def ^:const SOFT 1.0e-4)
(def ^:const DT 5.0e-4)
(def ^:const HORIZON 0.04)
(def ^:const HORIZON2 (* HORIZON HORIZON))

(defn spawn-into!
  [arrs i ^java.util.SplittableRandom rng rmin rmax]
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

(defn respawn! [arrs ^long i rng]
  (spawn-into! arrs i rng 0.85 1.0))

(defn make-arrs [^long n] (vec (repeatedly 6 #(double-array n))))

(defn init-arrs! [arrs ^java.util.SplittableRandom rng]
  (let [n (alength ^doubles (first arrs))]
    (dotimes [i n] (spawn-into! arrs i rng 0.25 1.0))
    arrs))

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
       (defn ~(nm "pass!") ~(with-meta ['arrs (dbl 'dt) (dbl 'damp) 'rng] {:tag 'long})
         (let [~@binds
               ~'n (alength ~'px)]
           (loop [~'i 0 ~'eaten 0]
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
       (defn ~(nm "carry!") ~(with-meta ['arrs (dbl 'damp) (vary-meta 'substeps assoc :tag 'long) 'rng] {:tag 'long})
         (let [~@binds
               ~'n (alength ~'px)
               ~'dt DT]
           (loop [~'i 0 ~'eaten 0]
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

(defn pass-arr! ^long [arrs ^double dt ^double damp rng]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz] arrs
        n (alength px)]
    (loop [i 0 eaten 0]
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

(defn step!
  "Same shape as valhalla.viz/step!, identity modes only (1 sweep, 3 arrays,
  5 identity-carry). Returns number eaten."
  [mode arrs drag substeps rng]
  (let [damp (- 1.0 (* (double drag) DT)) substeps (long substeps)]
    (case (long mode)
      5 (carry!-id arrs damp substeps rng)
      (loop [s 0 eaten 0]
        (if (< s substeps)
          (recur (inc s)
                 (+ eaten
                    (case (long mode)
                      1 (pass!-id arrs DT damp rng)
                      3 (pass-arr! arrs DT damp rng))))
          eaten)))))
