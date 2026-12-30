(ns valhalla.simd
  "Specialize one particle loop at compile time. The JIT sees the JDK's
  static preferred species and direct calls for the chosen element type.")

(defmacro def-pass
  "The caller supplies GM, SOFT and HORIZON2. Only the live simulation
  uses drag and tests the unsoftened radius. The hit handler gets the
  state, particle index, prior hit count and optional random generator."
  [pass precision physics respawn]
  (let [[cls tag cast] (case precision
                         :double ['jdk.incubator.vector.DoubleVector 'doubles 'double]
                         :float  ['jdk.incubator.vector.FloatVector 'floats 'float])
        live? (case physics :disk false :live true)
        args (if live? '[state dt damp rng start end] '[state ^double dt])
        static #(symbol (str cls) %)
        [px py pz vx vy vz :as arrays] (mapv #(with-meta % {:tag tag}) '[px py pz vx vy vz])]
    `(defn ~pass ~args
       (let [~arrays ~'state
             species# ~(static "SPECIES_PREFERRED")
             width# (.length species#)
             gravity# (~(static "broadcast") species# (~cast (- ~'GM)))
             delta# (~cast ~'dt)
             damping# (~cast ~(if live? 'damp 1.0))
             n# ~(if live? `(int ~'end) `(alength ~px))]
         (loop [i# ~(if live? `(long ~'start) 0) eaten# 0]
           (if (< i# n#)
             (let [j# (int i#)
                   active# (.indexInRange species# j# n#)
                   x# (~(static "fromArray") species# ~px j# active#)
                   y# (~(static "fromArray") species# ~py j# active#)
                   z# (~(static "fromArray") species# ~pz j# active#)
                   r2# (-> (.mul x# x#) (.add (.mul y# y#)) (.add (.mul z# z#)))
                   d2# (.add r2# (~cast ~'SOFT))
                   k# (.mul (.div gravity# (.mul d2# (.sqrt d2#))) delta#)
                   nx# (cond-> (.add (~(static "fromArray") species# ~vx j# active#) (.mul x# k#))
                         ~live? (.mul damping#))
                   ny# (cond-> (.add (~(static "fromArray") species# ~vy j# active#) (.mul y# k#))
                         ~live? (.mul damping#))
                   nz# (cond-> (.add (~(static "fromArray") species# ~vz j# active#) (.mul z# k#))
                         ~live? (.mul damping#))
                   hits# (.and (.lt (if ~live? r2# d2#) (~cast ~'HORIZON2)) active#)]
               (.intoArray nx# ~vx j# active#)
               (.intoArray ny# ~vy j# active#)
               (.intoArray nz# ~vz j# active#)
               (.intoArray (.add x# (.mul nx# delta#)) ~px j# active#)
               (.intoArray (.add y# (.mul ny# delta#)) ~py j# active#)
               (.intoArray (.add z# (.mul nz# delta#)) ~pz j# active#)
               ;; Visit hits in particle order so seeds and RNG draws match
               ;; scalar. Each respawn replaces all six stored components.
               (recur (+ i# width#)
                      (if (.anyTrue hits#)
                        (long
                         (loop [bits# (.toLong hits#) e# eaten#]
                           (if (zero? bits#)
                             e#
                             (do (~respawn ~'state (+ i# (Long/numberOfTrailingZeros bits#)) e# ~(when live? 'rng))
                                 (recur (bit-and bits# (dec bits#)) (inc e#))))))
                        eaten#)))
             eaten#))))))
