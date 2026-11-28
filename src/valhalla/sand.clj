(ns ^{:clj-kondo/config '{:linters {:unresolved-symbol {:exclude [MAT TMP LIF EMIT! INTENT ACCEPTED LEAVES STEP]}}}}
 valhalla.sand
  "Falling sand: the demo where JEP 401 value classes are a CLEAR win.

  Why this one (docs/06): in the black hole the vectors were temporaries, and
  escape analysis scalarized identity objects just as well. Here the state
  that SURVIVES between frames is a grid of small cells. No JIT can flatten an
  array of identity objects; a value class whose payload + null marker fits
  one atomic 64-bit access IS flattened. Cell is exactly 32 bits:
      (defvalue Cell [^byte material ^byte temp ^short life])
  measured at 8 B/element in a Cell[], against 4 B ref + 16 B object = 20 B
  for an identity cell (JDK 28 EA, compact headers).

  Four representations run byte-for-byte the same rules source (def-sand):
    1 identity  immutable deftype ICell in Object[]; a new ICell only when a
                cell's state changes (unchanged cells keep their object)
    2 value     Cell (defvalue) in a flat Cell[]
    3 packed    int[] with hand bit-packing (the ceiling)
    4 mutable   deftype MCell with unsynchronized-mutable fields, set in place

  Rules (double buffered, read cur -> write nxt, order independent):
    Every movable cell has at most one INTENT (a target index), a pure
    function of cur: sand  down, else a diagonal-down in hash order (into
    empty OR water); water down, else diagonal-down, else sideways; fire (1/2 of
    frames) and smoke (3/4) up, else diagonal-up, (smoke) else sideways.
    Targets are EMPTY cells, plus WATER for sand (a water target only
    considers the sand above it, then the two diagonals above).
    Each target ACCEPTS at most one source, in a fixed priority: above, below,
    then diagonals above, diagonals below, then sides (pair order hashed).
    A source leaves iff its target accepted it, so nothing is duplicated or
    lost. Sand into water is a swap: the water moves up into the sand's old
    cell, unless that water was itself accepted elsewhere (then the cell
    empties). Sand and water are never created or destroyed except by the
    emitters/drains (flag bit 0), so with emit off their counts are constant.
    Heat is a positional field: temp' = (3t + 2*below + left + right + above)/8
    - 1, fire pins it to >= 250, water halves it. Wood ignites at temp > 80 (1/256
    per frame) or touching fire (1/256), fire burns life down and turns to smoke (or at once next to
    water), smoke fades to empty.
    Every 'random' choice is (mix index frame): no RNG, so all four
    representations produce bit-identical grids (see `snapshot`).
  Run:  ./run28 -M:valhalla -m valhalla.sand
        ./run28 -M:valhalla -m valhalla.sand --headless [W H] [frames]"
  (:require [valhalla.defvalue :refer [defvalue]]
            [valhalla.ui :as ui])
  (:import (java.awt Graphics2D)
           (java.awt.event KeyEvent)
           (java.util Arrays)
           (java.util.concurrent ConcurrentLinkedQueue)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* true)          ; docs/06 §5: checked math hides the flattening win

;; ---------------------------------------------------------------------------
;; The four cell types
(defvalue Cell [^byte material ^byte temp ^short life])
(deftype ICell [^byte material ^byte temp ^short life])

(definterface IMCell
  (^long m [])
  (^long t [])
  (^long l [])
  (^void set [^long m ^long t ^long l]))

(deftype MCell [^:unsynchronized-mutable ^byte material
                ^:unsynchronized-mutable ^byte temp
                ^:unsynchronized-mutable ^short life]
  IMCell
  (m [_] (long material))
  (t [_] (long temp))
  (l [_] (long life))
  (set [_ m t l]
    (set! material (unchecked-byte m))
    (set! temp (unchecked-byte t))
    (set! life (unchecked-short l))))

;; ---------------------------------------------------------------------------
;; Materials and tuning
(def ^:const EMPTY 0)
(def ^:const STONE 1)
(def ^:const SAND 2)
(def ^:const WATER 3)
(def ^:const WOOD 4)
(def ^:const FIRE 5)
(def ^:const SMOKE 6)

(def ^:const FIRE-T 250)     ; fire pins temp to at least this
(def ^:const IGNITE 80)      ; wood ignites above this temp (1/256 chance per frame)
(def ^:const EMIT 1)         ; flags bit 0: emitters + drains on

(defn mix
  "SplitMix64 finalizer over (index, frame): the only source of 'randomness'."
  ^long [^long i ^long f]
  (let [z (+ (* i -7046029254386353131) (* f 0x632BE59BD9B4E019))
        z (* (bit-xor z (unsigned-bit-shift-right z 30)) -4658895280553007687)
        z (* (bit-xor z (unsigned-bit-shift-right z 27)) -7723592293110705685)]
    (bit-xor z (unsigned-bit-shift-right z 31))))

(defn pack ^long [^long m ^long t ^long l]
  (unchecked-int (bit-or (bit-and m 255) (bit-shift-left (bit-and t 255) 8) (bit-shift-left l 16))))
(defn p-mat ^long [^long p] (bit-and p 255))
(defn p-tmp ^long [^long p] (bit-and (bit-shift-right p 8) 255))
(defn p-lif ^long [^long p] (bit-shift-right (unchecked-int p) 16))

;; Scene zones (pure function of position): 1 sand emitter, 2 water emitter,
;; 3 burner, 4 drain.
(defn zone ^long [^long x ^long y ^long w ^long h]
  (let [fx (/ (double x) w)]
    (cond
      (== y 2)
      (cond (and (>= fx 0.20) (< fx 0.24)) 1
            (and (>= fx 0.885) (< fx 0.91)) 1
            (and (>= fx 0.44) (< fx 0.475)) 2
            :else 0)
      (== y (- h 2))
      (cond (or (< fx 0.04) (> fx 0.955) (and (>= fx 0.545) (< fx 0.58))) 4
            (and (>= fx 0.60) (< fx 0.84)) 3
            :else 0)
      :else 0)))

;; ---------------------------------------------------------------------------
(defmacro pcond
  "cond that stays primitive. `cond` expands its :else into (if :else x nil);
  the nil branch makes the whole chain an Object, so every long result was
  BOXED (Numbers.num) -- C2 removed the boxes for value/packed/mutable but not
  for identity, inflating its allocation 3x. The last clause must be :else."
  [& clauses]
  (let [[t e & more] clauses]
    (cond (= t :else) e
          (nil? more) (throw (IllegalArgumentException. "pcond needs a final :else"))
          :else `(if ~t ~e (pcond ~@more)))))

;; Intent direction codes (low 4 bits of the pass-1 byte; bit 4 = pair order).
(def ^:const D 1) (def ^:const DL 2) (def ^:const DR 3) (def ^:const L 4)
(def ^:const R 5) (def ^:const U 6) (def ^:const UL 7) (def ^:const UR 8)

(defn enc "Direction code of offset `off` in a grid of width w (0 = none)."
  ^long [^long off ^long w]
  (pcond (== off w) D (== off (dec w)) DL (== off (inc w)) DR (== off -1) L (== off 1) R
         (== off (- w)) U (== off (- -1 w)) UL (== off (- 1 w)) UR :else 0))

(defn target "Index that direction code c points to from i."
  ^long [^long i ^long c ^long w]
  (case c 1 (+ i w) 2 (dec (+ i w)) 3 (inc (+ i w)) 4 (dec i) 5 (inc i)
          6 (- i w) 7 (dec (- i w)) 8 (inc (- i w)) -1))

(defmacro dcode [dir n] `(bit-and (long (aget ~(with-meta dir {:tag 'bytes}) ~n)) 15))

;; ---------------------------------------------------------------------------
;; THE RULES. One source, substituted per representation: MAT/TMP/LIF read a
;; cell's fields from grid `g` at index i, EMIT! writes cell i of `nxt` from
;; (m t l) given j, the cur index the content came from (-1 = none).
(def ^:private rules-src
  '(do
     (defn INTENT
       "Target index cell i wants to move into this frame, or -1."
       ^long [g ^long i ^long w ^long f]
       (let [m (MAT g i)]
         (pcond
           (== m SAND)
           (let [d (+ i w) md (MAT g d)]
             (if (or (== md EMPTY) (== md WATER))
               d
               (let [lft (zero? (bit-and (mix i f) 1))
                     a (if lft (dec d) (inc d)) b (if lft (inc d) (dec d))
                     ma (MAT g a) mb (MAT g b)]
                 (pcond (or (== ma EMPTY) (== ma WATER)) a
                       (or (== mb EMPTY) (== mb WATER)) b
                       :else -1))))
           (== m WATER)
           (let [d (+ i w)]
             (if (== (MAT g d) EMPTY)
               d
               (let [lft (zero? (bit-and (mix i f) 1))
                     a (if lft (dec d) (inc d)) b (if lft (inc d) (dec d))]
                 (pcond (== (MAT g a) EMPTY) a
                       (== (MAT g b) EMPTY) b
                       :else (let [a (if lft (dec i) (inc i)) b (if lft (inc i) (dec i))]
                               (pcond (== (MAT g a) EMPTY) a
                                     (== (MAT g b) EMPTY) b
                                     :else -1))))))
           (or (== m FIRE) (== m SMOKE))
           (let [h (mix i f)]
             (if (< (bit-and (bit-shift-right h 8) 3) (if (== m FIRE) 2 3))
               (let [u (- i w)]
                 (if (== (MAT g u) EMPTY)
                   u
                   (let [lft (zero? (bit-and h 1))
                         a (if lft (dec u) (inc u)) b (if lft (inc u) (dec u))]
                     (pcond (== (MAT g a) EMPTY) a
                           (== (MAT g b) EMPTY) b
                           (== m FIRE) -1
                           :else (let [a (if lft (dec i) (inc i)) b (if lft (inc i) (dec i))]
                                   (pcond (== (MAT g a) EMPTY) a
                                         (== (MAT g b) EMPTY) b
                                         :else -1))))))
               -1))
           :else -1)))

     (defn ACCEPTED
       "The source index target t accepts this frame (fixed priority), or -1.
       Reads the intent codes pass 1 left in `dir`: a neighbour n intends t
       iff its code is the direction from n to t."
       ^long [g dir ^long t ^long w]
       (let [mt (MAT g t)
             up (- t w)
             lft (zero? (bit-and (long (aget ^bytes dir t)) 16))]
         (pcond
           (== mt EMPTY)
           (let [dn (+ t w)]
             (pcond
               (== (dcode dir up) D) up
               (== (dcode dir dn) U) dn
               :else
               (let [ua (if lft (dec up) (inc up)) ub (if lft (inc up) (dec up))
                     da (if lft (dec dn) (inc dn)) db (if lft (inc dn) (dec dn))
                     sa (if lft (dec t) (inc t))   sb (if lft (inc t) (dec t))]
                 (pcond (== (dcode dir ua) (if lft DR DL)) ua
                        (== (dcode dir ub) (if lft DL DR)) ub
                        (== (dcode dir da) (if lft UR UL)) da
                        (== (dcode dir db) (if lft UL UR)) db
                        (== (dcode dir sa) (if lft R L)) sa
                        (== (dcode dir sb) (if lft L R)) sb
                        :else -1))))
           (== mt WATER)                 ; only sand targets water (a swap)
           (let [ua (if lft (dec up) (inc up)) ub (if lft (inc up) (dec up))]
             (pcond (== (dcode dir up) D) up
                    (== (dcode dir ua) (if lft DR DL)) ua
                    (== (dcode dir ub) (if lft DL DR)) ub
                    :else -1))
           :else -1)))

     (defn LEAVES
       "1 if the content of cell i moves out this frame, else 0."
       ^long [g dir ^long i ^long w]
       (let [c (dcode dir i)]
         (if (and (> c 0) (== (ACCEPTED g dir (target i c w) w) i)) 1 0)))

     (defn STEP
       "One frame: read cur, write every interior cell of nxt. Pass 1 caches
       every cell's INTENT (direction code + its pair-order bit) in the byte[]
       `dir`; pass 2 resolves moves from those codes and writes nxt."
       [cur nxt dir w h f flags]
       (let [w (long w) h (long h) f (long f)
             emit? (== EMIT (bit-and (long flags) EMIT))
             h1 (dec h) w1 (dec w)]
         (loop [y 1]
           (when (< y h1)
             (loop [x 1]
               (when (< x w1)
                 (let [i (+ (* y w) x)
                       u (INTENT cur i w f)]
                   (aset ^bytes dir i
                         (unchecked-byte (bit-or (if (< u 0) 0 (enc (- u i) w)) (bit-and (mix i f) 16))))
                   (recur (inc x)))))
             (recur (inc y))))
         (loop [y 1]
           (when (< y h1)
             (loop [x 1]
               (when (< x w1)
                 (let [i  (+ (* y w) x)
                       m0 (MAT cur i)
                       ;; where this cell's next content comes from
                       j  (pcond
                            (== m0 EMPTY) (ACCEPTED cur dir i w)
                            (== m0 WATER) (let [a (ACCEPTED cur dir i w)]
                                            (pcond (>= a 0) a
                                                  (== 1 (LEAVES cur dir i w)) -1
                                                  :else i))
                            (or (== m0 SAND) (== m0 FIRE) (== m0 SMOKE))
                            (if (== 1 (LEAVES cur dir i w))
                              (let [u (target i (dcode dir i) w)]
                                (if (and (== m0 SAND) (== (MAT cur u) WATER)
                                         (== 0 (LEAVES cur dir u w)))
                                  u -1))
                              i)
                            :else i)
                       ;; positional heat field
                       t0 (TMP cur i)
                       tt (bit-shift-right (+ (* 3 t0) (* 2 (TMP cur (+ i w)))
                                              (TMP cur (dec i)) (TMP cur (inc i)) (TMP cur (- i w)))
                                           3)
                       tt (if (> tt 0) (dec tt) 0)
                       tt (pcond (== m0 FIRE) (max tt FIRE-T)
                                (== m0 WATER) (bit-shift-right tt 1)
                                :else tt)
                       m  (if (< j 0) EMPTY (MAT cur j))
                       l  (if (< j 0) 0 (LIF cur j))
                       hs (mix i f)]
                   (pcond
                     (== m FIRE)
                     (if (or (<= l 1)
                             (== WATER (MAT cur (dec i))) (== WATER (MAT cur (inc i)))
                             (== WATER (MAT cur (- i w))) (== WATER (MAT cur (+ i w))))
                       (EMIT! cur nxt i j SMOKE tt (+ 40 (bit-and hs 31)))
                       (EMIT! cur nxt i j FIRE tt (dec l)))
                     (== m SMOKE)
                     (if (<= l 1)
                       (EMIT! cur nxt i j EMPTY tt 0)
                       (EMIT! cur nxt i j SMOKE tt (dec l)))
                     (== m WOOD)
                     (if (or (and (> tt IGNITE) (== 0 (bit-and hs 255)))
                             (and (== 0 (bit-and (bit-shift-right hs 16) 255))
                                  (or (== FIRE (MAT cur (dec i))) (== FIRE (MAT cur (inc i)))
                                      (== FIRE (MAT cur (- i w))) (== FIRE (MAT cur (+ i w))))))
                       (EMIT! cur nxt i j FIRE tt (+ 50 (bit-and (bit-shift-right hs 8) 63)))
                       (EMIT! cur nxt i j WOOD tt l))
                     (and emit? (or (== m EMPTY) (== m SAND) (== m WATER)))
                     (let [z (zone x y w h)]
                       (pcond
                         (and (== m EMPTY) (== z 1) (== 0 (bit-and hs 15)))
                         (EMIT! cur nxt i j SAND tt (bit-and (bit-shift-right hs 8) 3))
                         (and (== m EMPTY) (== z 2) (== 0 (bit-and hs 15)))
                         (EMIT! cur nxt i j WATER tt (bit-and (bit-shift-right hs 8) 3))
                         (and (== m EMPTY) (== z 3) (== 0 (bit-and hs 1)))
                         (EMIT! cur nxt i j FIRE tt (+ 40 (bit-and (bit-shift-right hs 8) 63)))
                         (and (== z 4) (not (== m EMPTY)))
                         (EMIT! cur nxt i j EMPTY tt 0)
                         :else
                         (EMIT! cur nxt i j m tt l)))
                     :else
                     (EMIT! cur nxt i j m tt l))
                   (recur (inc x)))))
             (recur (inc y))))
         nil))))

(defn- subst
  "postwalk-replace that keeps metadata (type hints) on every form."
  [smap form]
  (cond
    (symbol? form) (get smap form form)
    (seq? form) (with-meta (apply list (map #(subst smap %) form)) (meta form))
    (vector? form) (with-meta (mapv #(subst smap %) form) (meta form))
    (map? form) (with-meta (into {} (map (fn [[k v]] [(subst smap k) (subst smap v)])) form) (meta form))
    :else form))

(defmacro def-sand
  "Instantiate the rules for one representation. `ops` names this rep's
  MAT/TMP/LIF/EMIT! macros; fns get suffix `sfx`."
  [sfx ops]
  (let [nm #(symbol (str % sfx))]
    (subst (merge ops {'INTENT (nm "intent") 'ACCEPTED (nm "accepted")
                       'LEAVES (nm "leaves") 'STEP (nm "step!")})
           rules-src)))

;; --- 1 identity: immutable ICell in Object[] --------------------------------
;; Accessors bind a hinted local (a :tag on a macro-call form is lost on expansion).
(defn- with-cell
  "`(let [^cell-tag c (aget ^arr-tag g i)] body)`"
  [g i arr-tag cell-tag body-fn]
  (let [c (with-meta (gensym "c") {:tag cell-tag})]
    `(let [~c (aget ~(with-meta g {:tag arr-tag}) ~i)] ~(body-fn c))))

(defmacro id-mat [g i] (with-cell g i 'objects 'valhalla.sand.ICell (fn [c] `(long (.-material ~c)))))
(defmacro id-tmp [g i] (with-cell g i 'objects 'valhalla.sand.ICell (fn [c] `(bit-and (long (.-temp ~c)) 255))))
(defmacro id-lif [g i] (with-cell g i 'objects 'valhalla.sand.ICell (fn [c] `(long (.-life ~c)))))
(defmacro id-emit!
  "Reuse the source object (cur[j], or this cell's own cur[i] when nothing
  moved in) when the state is unchanged; allocate a new ICell otherwise."
  [cur nxt i j m t l]
  `(let [m# (long ~m) t# (long ~t) l# (long ~l) j# (long ~j) i# (long ~i)
         ^ICell o# (aget ~(with-meta cur {:tag 'objects}) (if (< j# 0) i# j#))]
     (aset ~(with-meta nxt {:tag 'objects}) i#
           (if (and (== m# (long (.-material o#))) (== t# (bit-and (long (.-temp o#)) 255))
                    (== l# (long (.-life o#))))
             o#
             (ICell. (unchecked-byte m#) (unchecked-byte t#) (unchecked-short l#))))))
(def-sand "-id" {MAT id-mat TMP id-tmp LIF id-lif EMIT! id-emit!})

;; --- 2 value: flat Cell[] ---------------------------------------------------
(defmacro val-mat [g i] (with-cell g i "[Lvalhalla.sand.Cell;" 'valhalla.sand.Cell (fn [c] `(long (.-material ~c)))))
(defmacro val-tmp [g i] (with-cell g i "[Lvalhalla.sand.Cell;" 'valhalla.sand.Cell (fn [c] `(bit-and (long (.-temp ~c)) 255))))
(defmacro val-lif [g i] (with-cell g i "[Lvalhalla.sand.Cell;" 'valhalla.sand.Cell (fn [c] `(long (.-life ~c)))))
(defmacro val-emit! [_cur nxt i _j m t l]
  `(aset ~(with-meta nxt {:tag "[Lvalhalla.sand.Cell;"}) ~i (->Cell ~m ~t ~l)))
(def-sand "-val" {MAT val-mat TMP val-tmp LIF val-lif EMIT! val-emit!})

;; --- 3 packed: int[] --------------------------------------------------------
(defmacro ^:private pk-cell [g i] `(aget ~(with-meta g {:tag 'ints}) ~i))
(defmacro pk-mat [g i] `(p-mat (pk-cell ~g ~i)))
(defmacro pk-tmp [g i] `(p-tmp (pk-cell ~g ~i)))
(defmacro pk-lif [g i] `(p-lif (pk-cell ~g ~i)))
(defmacro pk-emit! [_cur nxt i _j m t l]
  `(aset ~(with-meta nxt {:tag 'ints}) ~i (unchecked-int (pack ~m ~t ~l))))
(def-sand "-pk" {MAT pk-mat TMP pk-tmp LIF pk-lif EMIT! pk-emit!})

;; --- 4 mutable: MCell objects in Object[], each buffer owns its objects ----
(defmacro mu-mat [g i] (with-cell g i 'objects 'valhalla.sand.IMCell (fn [c] `(.m ~c))))
(defmacro mu-tmp [g i] (with-cell g i 'objects 'valhalla.sand.IMCell (fn [c] `(bit-and (.t ~c) 255))))
(defmacro mu-lif [g i] (with-cell g i 'objects 'valhalla.sand.IMCell (fn [c] `(.l ~c))))
(defmacro mu-emit! [_cur nxt i _j m t l]
  (with-cell nxt i 'objects 'valhalla.sand.IMCell (fn [c] `(.set ~c ~m ~t ~l))))
(def-sand "-mu" {MAT mu-mat TMP mu-tmp LIF mu-lif EMIT! mu-emit!})

;; ---------------------------------------------------------------------------
;; Building grids from / snapshotting them to packed int[] (the cross-check)
(defn- build [^long mode ^ints init]
  (let [n (alength init)]
    (case mode
      1 (let [a (object-array n)]
          (dotimes [i n] (let [p (aget init i)]
                           (aset a i (ICell. (unchecked-byte (p-mat p)) (unchecked-byte (p-tmp p))
                                             (unchecked-short (p-lif p))))))
          a)
      2 (let [^"[Lvalhalla.sand.Cell;" a (make-array Cell n)]
          (dotimes [i n] (let [p (aget init i)] (aset a i (->Cell (p-mat p) (p-tmp p) (p-lif p)))))
          a)
      3 (aclone init)
      4 (let [a (object-array n)]
          (dotimes [i n] (let [p (aget init i)]
                           (aset a i (MCell. (unchecked-byte (p-mat p)) (unchecked-byte (p-tmp p))
                                             (unchecked-short (p-lif p))))))
          a))))

(defn snapshot!
  "Pack any representation's grid into `out` (int[]); returns out."
  ^ints [^long mode g ^ints out]
  (let [n (alength out)]
    (case mode
      1 (dotimes [i n] (aset out i (unchecked-int (pack (id-mat g i) (id-tmp g i) (id-lif g i)))))
      2 (dotimes [i n] (aset out i (unchecked-int (pack (val-mat g i) (val-tmp g i) (val-lif g i)))))
      3 (System/arraycopy g 0 out 0 n)
      4 (dotimes [i n] (aset out i (unchecked-int (pack (mu-mat g i) (mu-tmp g i) (mu-lif g i))))))
    out))

(defn snapshot ^ints [world]
  (snapshot! (:mode world) (:cur world) (int-array (* (long (:w world)) (long (:h world))))))

(defn- poke!
  "Write packed cell p at index i of grid g (brush painting, between frames)."
  [^long mode g ^long i ^long p]
  (case mode
    1 (aset ^objects g i (ICell. (unchecked-byte (p-mat p)) (unchecked-byte (p-tmp p)) (unchecked-short (p-lif p))))
    2 (aset ^"[Lvalhalla.sand.Cell;" g i (->Cell (p-mat p) (p-tmp p) (p-lif p)))
    3 (aset ^ints g i (unchecked-int p))
    4 (.set ^IMCell (aget ^objects g i) (p-mat p) (p-tmp p) (p-lif p))))

;; ---------------------------------------------------------------------------
;; World
(defn initial-state
  "Packed int[] for the starting scene: stone border, a zig-zag stone chute, a
  stone basin full of water, a sand dune, a dam wall, and a wooden tower over
  the burner."
  ^ints [^long w ^long h]
  (let [a (int-array (* w h))
        put (fn [^long x ^long y ^long m ^long l]
              (when (and (< 0 x (dec w)) (< 0 y (dec h)))
                (aset a (+ (* y w) x) (unchecked-int (pack m 0 l)))))
        fx (fn ^long [^double f] (long (* f w)))
        fy (fn ^long [^double f] (long (* f h)))]
    (dotimes [y h]
      (dotimes [x w]
        (when (or (== x 0) (== y 0) (== x (dec w)) (== y (dec h)))
          (aset a (+ (* y w) x) (unchecked-int (pack STONE 0 0))))))
    ;; ledges: (x0,y0)->(x1,y1), 3 cells thick
    (doseq [[x0 y0 x1 y1] [[0.84 0.12 0.94 0.22] [1.0 0.28 0.86 0.42]
                           [0.82 0.50 0.955 0.635]]]
      (let [ax (fx x0) ay (fy y0) bx (fx x1) by (fy y1)
            steps (max 1 (Math/abs (long (- bx ax))))]
        (dotimes [s (inc steps)]
          (let [x (+ ax (quot (* s (- bx ax)) steps)) y (+ ay (quot (* s (- by ay)) steps))]
            (dotimes [k 3] (put x (+ y k) STONE 0))))))
    ;; basin with water
    (let [x0 (fx 0.10) x1 (fx 0.36) y0 (fy 0.50) y1 (fy 0.64)]
      (doseq [x (range x0 (inc x1))] (dotimes [k 3] (put x (+ y1 k) STONE 0)))
      (doseq [y (range y0 (+ y1 3))] (dotimes [k 3] (put (+ x0 k) y STONE 0) (put (- x1 k) y STONE 0)))
      (doseq [y (range (+ y0 3) y1) x (range (+ x0 3) (- x1 2))]
        (put x y WATER (mod (* 7 (+ x y)) 4))))
    ;; sand dune on the floor, left
    (let [cx (fx 0.31) r (fx 0.16) top (fy 0.12)]
      (doseq [x (range (- cx r) (+ cx r))]
        (let [ht (long (* top (- 1.0 (/ (Math/abs (double (- x cx))) r))))]
          (dotimes [k ht] (put x (- h 2 k) SAND (mod (* 13 (+ x k)) 4))))))
    ;; dam wall between the water side and the fire side
    (let [x (fx 0.52)]
      (doseq [y (range (fy 0.84) (dec h))] (dotimes [k 3] (put (+ x k) y STONE 0))))
    ;; wooden tower over the burner: posts, floors, and a roof
    (let [x0 (fx 0.58) x1 (fx 0.86) yb (- h 2 (fy 0.04)) yt (fy 0.58)]
      (doseq [y (range yt yb) x [x0 (+ x0 1) (fx 0.72) (+ (fx 0.72) 1) (- x1 1) x1]] (put x y WOOD 0))
      (doseq [yy (range yb yt (- (max 1 (fy 0.075)))) x (range x0 (inc x1))]
        (dotimes [k 2] (put x (- yy k) WOOD 0)))
      (doseq [k (range (fy 0.08))]
        (doseq [x (range (+ x0 k) (- (inc x1) k))] (put x (- yt k) WOOD 0))))
    a))

(def mode-names {1 "identity" 2 "value" 3 "packed int[]" 4 "mutable"})

(defn make-world
  "World in `mode` from a packed int[] state."
  [mode w h ^ints init frame]
  {:mode (long mode) :w (long w) :h (long h) :frame (long frame)
   :cur (build mode init) :nxt (build mode init)
   :dir (byte-array (* (long w) (long h)))})       ; pass-1 scratch, same for every mode

(defn switch-rep
  "Same state, different representation."
  [world mode]
  (make-world mode (:w world) (:h world) (snapshot world) (:frame world)))

(defn step-world!
  "Advance one frame; returns the world with the buffers swapped."
  [world flags]
  (let [{:keys [mode cur nxt dir w h frame]} world]
    (case (long mode)
      1 (step!-id cur nxt dir w h frame flags)
      2 (step!-val cur nxt dir w h frame flags)
      3 (step!-pk cur nxt dir w h frame flags)
      4 (step!-mu cur nxt dir w h frame flags))
    (assoc world :cur nxt :nxt cur :frame (inc (long frame)))))

(defn run-frames
  "Advance `n` frames from `world`; returns the new world."
  [world ^long n flags]
  (loop [w world k 0] (if (< k n) (recur (step-world! w flags) (inc k)) w)))

(defn counts
  "{material count} of a packed snapshot."
  [^ints s]
  (let [c (long-array 8)]
    (dotimes [i (alength s)] (let [m (p-mat (aget s i))] (aset c m (inc (aget c m)))))
    (zipmap [:empty :stone :sand :water :wood :fire :smoke] (vec c))))

(defn grid-bytes-per-cell
  "Measured: bytes allocated building ONE buffer of `mode`, per cell (array +
  any cell objects). Min of 3 builds: a cold (interpreted/C1) build loop
  heap-buffers each value before copying it in (docs/03 E4 footnote), which
  would report 24 B/cell for Cell[] instead of its 8 B layout."
  ^double [^long mode ^ints init]
  (reduce min (for [_ (range 3)]
                (let [a0 (ui/thread-alloc-bytes)
                      g (build mode init)
                      a1 (ui/thread-alloc-bytes)]
                  (when (nil? g) (throw (IllegalStateException.)))
                  (/ (double (- a1 a0)) (alength init))))))

;; ---------------------------------------------------------------------------
;; Rendering: 2x2 pixels per cell, written straight into the int[] (no scaling)
(def ^:const PX 2)

(defn color ^long [^long p ^long i]
  (let [m (p-mat p) t (p-tmp p) l (p-lif p)]
    (case m
      0 (let [r (bit-shift-right t 1) g (bit-shift-right t 4)]  ; heat glow in air
          (bit-or (bit-shift-left (+ 8 r) 16) (bit-shift-left (+ 6 g) 8) 12))
      1 (let [v (+ 70 (bit-and (mix i 7) 15))] (bit-or (bit-shift-left v 16) (bit-shift-left v 8) (+ v 6)))
      2 (case l 0 0xE2C27A 1 0xD9B76C 2 0xEBCD8A 0xCFAE62)
      3 (case l 0 0x2F6FD8 1 0x3A7BE0 2 0x2864C8 0x3F84E8)
      4 (if (> t 60)
          (bit-or (bit-shift-left (min 255 (+ 110 t)) 16) (bit-shift-left 52 8) 20)
          (case (bit-and (mix i 3) 3) 0 0x7A4A22 1 0x6E4220 2 0x85532A 0x734623))
      5 (let [k (min 63 l)
              g (min 255 (+ 60 (* 3 k)))
              b (min 255 (max 0 (* 4 (- k 40))))]
          (bit-or 0xFF0000 (bit-shift-left g 8) b))
      6 (let [v (+ 40 (min 110 (* 2 l)))] (bit-or (bit-shift-left v 16) (bit-shift-left v 8) v))
      0xFF00FF)))

(defn render!
  "Colour a packed snapshot into pix (PX*w wide)."
  [^ints snap ^ints pix ^long w ^long h]
  (let [pw (* PX w)]
    (dotimes [y h]
      (dotimes [x w]
        (let [i (+ (* y w) x)
              c (unchecked-int (color (aget snap i) i))
              o (+ (* PX y pw) (* PX x))]
          (aset pix o c) (aset pix (inc o) c)
          (aset pix (+ o pw) c) (aset pix (+ o pw 1) c))))))

;; ---------------------------------------------------------------------------
;; Window
(def ^:const W 450)
(def ^:const H 450)
(def ^:const HUD-H 186)
(def ^:const BRUSH-R 5)
(def brushes [SAND WATER WOOD FIRE STONE EMPTY])
(def brush-names {SAND "sand" WATER "water" WOOD "wood" FIRE "fire" STONE "stone" EMPTY "erase"})

(defonce app (atom nil))
(defonce ^:private paint-q (ConcurrentLinkedQueue.))

(defn- on-key [^KeyEvent e]
  (let [c (.getKeyChar e)]
    (case c
      (\1 \2 \3 \4) (swap! app assoc :want-mode (- (long (int c)) (long (int \0))))
      \space (swap! app update :paused not)
      (\r \R) (swap! app assoc :want-reset true)
      (\e \E) (swap! app update :emit not)
      (\b \B) (swap! app update :brush #(nth brushes (mod (inc (long (.indexOf ^java.util.List brushes %))) (count brushes))))
      \u001b (System/exit 0)
      nil)))

(defn- on-mouse [kind x y]
  (when (#{:press :drag} kind)
    (.add ^ConcurrentLinkedQueue paint-q [(quot (long x) PX) (quot (long y) PX)])))

(defn- apply-paint! [world]
  (let [{:keys [mode cur w h]} world brush (long (:brush @app)) w (long w) h (long h)]
    (loop []
      (when-let [[cx cy] (.poll ^ConcurrentLinkedQueue paint-q)]
        (doseq [dy (range (- BRUSH-R) (inc BRUSH-R)) dx (range (- BRUSH-R) (inc BRUSH-R))
                :let [x (+ (long cx) (long dx)) y (+ (long cy) (long dy))]
                :when (and (<= (+ (* (long dx) (long dx)) (* (long dy) (long dy))) (* BRUSH-R BRUSH-R))
                           (< 0 x (dec w)) (< 0 y (dec h)))]
          (let [i (+ (* y w) x)]
            (poke! mode cur i (pack brush 0 (if (== brush FIRE) 60 (bit-and (mix i 9) 3))))))
        (recur)))))

(defn- fresh [mode] (make-world mode W H (initial-state W H) 0))

(defn- frame-once! [^ints pix ^ints snap]
  (let [{:keys [paused want-mode want-reset emit world]} @app]
    (when want-reset
      (swap! app assoc :want-reset false :world (fresh (:mode world))))
    (when (and want-mode (not= (long want-mode) (long (:mode (:world @app)))))
      (swap! app (fn [a] (assoc a :world (switch-rep (:world a) want-mode)))))
    (swap! app assoc :want-mode nil)
    (let [world (:world @app)]
      (apply-paint! world)
      (if paused
        (snapshot! (:mode world) (:cur world) snap)
        (let [mode (:mode world)
              a0 (ui/thread-alloc-bytes)
              t0 (System/nanoTime)
              w2 (step-world! world (if emit EMIT 0))
              t1 (System/nanoTime)
              a1 (ui/thread-alloc-bytes)
              ms (/ (- t1 t0) 1e6)
              mb (/ (- a1 a0) 1048576.0)]
          (snapshot! (:mode w2) (:cur w2) snap)
          (swap! app (fn [a] (-> a (assoc :world w2)
                                 (assoc :sim-ms (ui/smooth (:sim-ms a) 0.92 ms))
                                 (assoc :alloc-mb (ui/smooth (:alloc-mb a) 0.92 mb))
                                 (update-in [:mode-ms mode] #(ui/smooth % 0.92 ms)))))))
      (render! snap pix W H))))

(defn- hud-draw! [^Graphics2D g st]
  (let [{:keys [sim-ms alloc-mb paused mode-ms emit brush bpc world]} st
        mode (:mode world)
        cells (* W H)
        b (double (get bpc mode 0.0))]
    (ui/antialias! g)
    (ui/mode-bar! g [1 2 3 4] mode #(str % " " (mode-names %)) #(get mode-ms %))
    (.setFont g (ui/bold 15))
    (ui/text! g ui/c-text (format "%s   cells %,d   %.1f B/cell -> %.1f MB grid (2 buffers)   alloc %.2f MB/frame"
                                  (mode-names mode) cells b (/ (* 2.0 b cells) 1048576.0) (double (or alloc-mb 0.0)))
              16 82)
    (ui/text! g ui/c-text (format "sim %s fps (%.2f ms)   screen %.0f fps, paint %.1f ms   frame %,d"
                                  (if (pos? (double (or sim-ms 0.0))) (format "%.0f" (/ 1000.0 (double sim-ms))) "-")
                                  (double (or sim-ms 0.0))
                                  (double (or (:screen-fps st) 0.0)) (double (or (:paint-ms st) 0.0))
                                  (long (:frame world)))
              16 102)
    (let [x (ui/pill! g 16 112 "B brush (drag)" (brush-names brush) ui/c-active)
          x (ui/pill! g x 112 "E emitters" (if emit " ON " " OFF ") (when emit ui/c-on))]
      (ui/pill! g x 112 "R" "reset" nil))
    (ui/pause-or-running! g paused 146)))

(defn run-window []
  (let [init (initial-state W H)
        bpc (into {} (for [m [1 2 3 4]] [m (grid-bytes-per-cell m init)]))
        snap (int-array (* W H))]
    (reset! app {:paused false :emit true :brush SAND :bpc bpc
                 :world (fresh 2) :sim-ms 0.0 :alloc-mb 0.0 :fps 0.0 :mode-ms {}})
    (ui/run-window! {:title "Valhalla falling sand" :img-w (* PX W) :img-h (* PX H) :hud-h HUD-H
                     :w (* PX W) :app app
                     :frame! (fn [pix] (frame-once! pix snap))
                     :hud-draw! hud-draw!
                     :on-key on-key
                     :mouse on-mouse
                     :thread "sand-render"})))

;; ---------------------------------------------------------------------------
;; Headless benchmark
(def ^:private headless-cols
  [["mode" "%-12s" "%-12s"] ["ms/frame" "%9s" "%9.3f"] ["sim fps" "%8s" "%8.0f"] ["x id" "%6s" "%5.2fx"]
   ["MB/frame" "%9s" "%9.2f"] ["GC ms/f" "%8s" "%8.2f"] ["B/cell" "%7s" "%7.1f"] ["grid MB" "%8s" "%8.1f"]
   ["checksum" "%11s" "%11d"]])

(defn headless [w h frames]
  (let [w (long w) h (long h) frames (long frames)
        warm (max 10 (quot frames 4))
        init (initial-state w h)
        base (volatile! nil)
        sums (volatile! #{})]
    (println "java" (System/getProperty "java.version") "| grid" w "x" h "=" (format "%,d" (* w h)) "cells |"
             warm "warmup +" frames "timed frames | 1 thread | emitters on")
    (ui/table-header headless-cols)
    (doseq [mode [1 2 3 4]]
      (System/gc)
      (let [bpc (grid-bytes-per-cell mode init)
            world (run-frames (make-world mode w h init 0) warm EMIT)
            a0 (ui/thread-alloc-bytes) g0 (ui/gc-ms) t0 (System/nanoTime)
            world (run-frames world frames EMIT)
            t1 (System/nanoTime) g1 (ui/gc-ms) a1 (ui/thread-alloc-bytes)
            ms (/ (- t1 t0) 1e6 frames)
            sum (long (Arrays/hashCode (snapshot world)))]
        (when (nil? @base) (vreset! base ms))
        (vswap! sums conj sum)
        (ui/table-row headless-cols
                      [(mode-names mode) ms (/ 1000.0 ms) (/ (double @base) ms)
                       (/ (- a1 a0) 1048576.0 frames) (/ (- g1 g0) (double frames))
                       bpc (/ (* 2.0 bpc w h) 1048576.0) sum])
        (flush)))
    (println (if (= 1 (count @sums)) "checksums match: all 4 representations bit-identical"
                 "CHECKSUM MISMATCH between representations"))
    (flush)))

(defn -main [& args]
  (let [headless? (some #{"--headless"} args)
        nums (keep parse-long args)
        [w h frames] (case (count nums)
                       0 [W H 500]
                       1 [W H (first nums)]
                       2 [(first nums) (second nums) 500]
                       nums)]
    (if headless?
      (do (headless w h frames) (shutdown-agents))
      (run-window))))
