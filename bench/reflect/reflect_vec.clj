(ns reflect-vec
  "Reads a @Reflect plain Java method via Babylon code reflection
  (jdk.incubator.code) and compiles it into a Clojure DoubleVector loop with
  structural constants, masked tails (indexInRange), and if-to-mask blend.

  Unknown operations, non-double constants, non-particle-index array accesses,
  and unsupported if shapes are refused loudly, never skipped."
  (:import (java.lang.management ManagementFactory)
           (java.util Random)
           (jdk.incubator.code Body Op Value)
           (jdk.incubator.code.dialect.core CoreOp$ConstantOp CoreOp$FuncOp
                                            CoreOp$VarOp CoreOp$VarAccessOp$VarLoadOp
                                            CoreOp$VarAccessOp$VarStoreOp)
           (jdk.incubator.code.dialect.java JavaOp$ArrayAccessOp$ArrayLoadOp
                                            JavaOp$ArrayAccessOp$ArrayStoreOp
                                            JavaOp$IfOp JavaOp$InvokeOp MethodRef)
           (jdk.incubator.vector DoubleVector VectorMask VectorOperators VectorSpecies)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; ---------------------------------------------------------------------------
;; Structural inspection (NO regex on .toText)

(defn model ^CoreOp$FuncOp [^Class cls ^String method-name param-types]
  (let [m (.getMethod cls method-name (into-array Class param-types))
        opt (Op/ofMethod m)]
    (when-not (.isPresent opt)
      (throw (ex-info "Method has no @Reflect code model" {:class (.getName cls) :method method-name})))
    (.get opt)))

(defn- op-kind ^String [^Op o] (.getSimpleName (class o)))

(defn- structural-double-const ^double [^CoreOp$ConstantOp o]
  (let [v (.value o)]
    (when-not (instance? Double v)
      (throw (ex-info "Unsupported non-double ConstantOp" {:value v :type (when v (class v)) :op (.toText o)})))
    (double v)))

(defn- math-sqrt-call? [^JavaOp$InvokeOp o]
  (let [^MethodRef ref (.invokeReference o)]
    (and (= "java.lang.Math" (str (.refType ref)))
         (= "sqrt" (.name ref))
         (= 1 (count (.argOperands o))))))

(defn- tag-vec [sym] (with-meta sym {:tag `DoubleVector}))
(defn- tag-mask [sym] (with-meta sym {:tag `VectorMask}))

(def ^:private cmp-ops
  {"LtOp"  `VectorOperators/LT
   "LeOp"  `VectorOperators/LE
   "GtOp"  `VectorOperators/GT
   "GeOp"  `VectorOperators/GE
   "EqOp"  `VectorOperators/EQ
   "NeqOp" `VectorOperators/NE})

;; ---------------------------------------------------------------------------
;; Translator: structured Babylon code model -> Clojure DoubleVector IR

(defn- translate-ops
  "Walk a single-block body's ops. Tracks:
    - val-env: SSA Value -> Clojure symbol (vector or mask) or {:arr sym} or :idx
    - var-env: VarOp result Value -> current Clojure vector symbol
    - binds:   flat vector of [sym expr ...]
    - stores:  vector of [arr-sym val-sym] (emitted at end or refused inside branches)
  Options:
    - :allow-return?   true at top level, false inside IfOp branches
    - :allow-yield?    true inside IfOp bodies
    - :allow-store?    true at top level, false inside IfOp branches (use VarStoreOp + blend)
    - :flip-lt?        fault-injection switch (flips LtOp -> GeOp) for planted-fault verification"
  [^Body body val-env var-env active-sym idx-sym opts]
  (when (not= 1 (count (.blocks body)))
    (throw (ex-info "Multi-block CFG body not supported (refused)" {:blocks (count (.blocks body))})))
  (let [entry (.entryBlock body)
        flip-lt? (:flip-lt? opts)]
    (loop [ops (seq (.ops entry))
           venv val-env
           varenv var-env
           binds []
           stores []]
      (if-not ops
        (throw (ex-info "Block ended without ReturnOp or YieldOp" {}))
        (let [^Op o (first ops)
              k (op-kind o)
              operands (vec (.operands o))
              resolve-val (fn [^Value v]
                            (if-let [x (get venv v)]
                              x
                              (throw (ex-info "Unbound operand value" {:op (.toText o) :operand v}))))
              resolve-vec (fn [^Value v]
                            (let [x (resolve-val v)]
                              (when-not (and (symbol? x) (= `DoubleVector (:tag (meta x))))
                                (throw (ex-info "Expected DoubleVector operand (refused non-vector value)"
                                                {:op (.toText o) :got x})))
                              x))]
          (cond
            (= k "VarOp")
            (let [^CoreOp$VarOp vo o]
              (when (.isUninitialized vo)
                (throw (ex-info "Uninitialized VarOp not supported" {:op (.toText o)})))
              (let [init-val (resolve-val (.initOperand vo))]
                (if (or (keyword? init-val) (map? init-val))
                  ;; Array parameter or loop index parameter stored into local VarOp slot
                  (recur (next ops) (assoc venv (.result o) init-val) varenv binds stores)
                  ;; Mutable double local variable tracked in var-env
                  (recur (next ops) venv (assoc varenv (.result o) init-val) binds stores))))

            (= k "VarLoadOp")
            (let [slot (first operands)]
              (cond
                (contains? varenv slot)
                (recur (next ops) (assoc venv (.result o) (get varenv slot)) varenv binds stores)
                (contains? venv slot)
                (recur (next ops) (assoc venv (.result o) (get venv slot)) varenv binds stores)
                :else
                (throw (ex-info "VarLoadOp from unknown slot" {:op (.toText o)}))))

            (= k "VarStoreOp")
            (let [slot (first operands)
                  new-v (resolve-vec (second operands))]
              (when-not (contains? varenv slot)
                (throw (ex-info "VarStoreOp to non-vector or unknown slot" {:op (.toText o)})))
              (recur (next ops) venv (assoc varenv slot new-v) binds stores))

            (= k "ConstantOp")
            (let [d (structural-double-const o)
                  bits (Double/doubleToRawLongBits d)
                  const-atom (:consts opts)
                  r (if-let [existing (get @const-atom bits)]
                      (:sym existing)
                      (let [sym (tag-vec (gensym "c"))]
                        (swap! const-atom assoc bits {:sym sym :val d})
                        sym))]
              (recur (next ops) (assoc venv (.result o) r) varenv binds stores))

            (= k "ArrayLoadOp")
            (do
              (when (or (:has-store? opts) (seq stores))
                (throw (ex-info "ArrayLoadOp after ArrayStoreOp refused (stores are deferred to end of step)"
                                {:op (.toText o)})))
              (let [arr-info (resolve-val (first operands))
                    idx-info (resolve-val (second operands))]
                (when-not (and (map? arr-info) (:arr arr-info) (= :idx idx-info))
                  (throw (ex-info "ArrayLoadOp must index an array parameter directly by loop index i"
                                  {:op (.toText o) :arr arr-info :idx idx-info})))
                (let [r (tag-vec (gensym "ld"))
                      expr (if active-sym
                             `(DoubleVector/fromArray DoubleVector/SPECIES_PREFERRED
                                                      ~(:arr arr-info) ~idx-sym ~active-sym)
                             `(DoubleVector/fromArray DoubleVector/SPECIES_PREFERRED
                                                      ~(:arr arr-info) ~idx-sym))]
                  (recur (next ops) (assoc venv (.result o) r) varenv (conj binds r expr) stores))))

            (= k "ArrayStoreOp")
            (do
              (when-not (:allow-store? opts)
                (throw (ex-info "ArrayStoreOp inside branch not supported (assign local var and store after if)"
                                {:op (.toText o)})))
              (let [arr-info (resolve-val (first operands))
                    idx-info (resolve-val (second operands))
                    val-sym  (resolve-vec (nth operands 2))]
                (when-not (and (map? arr-info) (:arr arr-info) (= :idx idx-info))
                  (throw (ex-info "ArrayStoreOp must index an array parameter directly by loop index i"
                                  {:op (.toText o) :arr arr-info :idx idx-info})))
                (recur (next ops) venv varenv binds (conj stores [(:arr arr-info) val-sym]))))

            (#{"AddOp" "SubOp" "MulOp" "DivOp"} k)
            (let [a (resolve-vec (first operands))
                  b (resolve-vec (second operands))
                  r (tag-vec (gensym "v"))
                  expr (case k
                         "AddOp" `(.add ~a ~b)
                         "SubOp" `(.sub ~a ~b)
                         "MulOp" `(.mul ~a ~b)
                         "DivOp" `(.div ~a ~b))]
              (recur (next ops) (assoc venv (.result o) r) varenv (conj binds r expr) stores))

            (= k "NegOp")
            (let [a (resolve-vec (first operands))
                  r (tag-vec (gensym "v"))]
              (recur (next ops) (assoc venv (.result o) r) varenv (conj binds r `(.neg ~a)) stores))

            (= k "InvokeOp")
            (if (math-sqrt-call? o)
              (let [a (resolve-vec (first operands))
                    r (tag-vec (gensym "sq"))]
                (recur (next ops) (assoc venv (.result o) r) varenv
                       (conj binds r `(.lanewise ~a VectorOperators/SQRT)) stores))
              (throw (ex-info "Unknown InvokeOp refused" {:ref (str (.invokeReference ^JavaOp$InvokeOp o)) :op (.toText o)})))

            (contains? cmp-ops k)
            (let [a (resolve-vec (first operands))
                  b (resolve-vec (second operands))
                  op-sym (if (and flip-lt? (= k "LtOp"))
                           `VectorOperators/GE
                           (get cmp-ops k))
                  r (tag-mask (gensym "m"))]
              (recur (next ops) (assoc venv (.result o) r) varenv
                     (conj binds r `(.compare ~a ~op-sym ~b)) stores))

            (= k "IfOp")
            (let [^JavaOp$IfOp ifop o
                  bodies (vec (.bodies ifop))
                  nb (count bodies)]
              (when-not (or (= nb 2) (= nb 3))
                (throw (ex-info "Unsupported IfOp body count (else-if chains not supported)" {:bodies nb :op (.toText o)})))
              ;; Condition body must yield a VectorMask (propagate :has-store? so load-after-store inside if is refused)
              (let [branch-opts (assoc opts :allow-return? false :allow-yield? true :allow-store? false
                                       :has-store? (boolean (or (:has-store? opts) (seq stores))))
                    cond-res (translate-ops (bodies 0) venv varenv active-sym idx-sym branch-opts)
                    _ (when-not (= :yield (:term cond-res))
                        (throw (ex-info "IfOp condition did not end in YieldOp" {:op (.toText o)})))
                    cond-mask (:yield-val cond-res)
                    _ (when-not (and (symbol? cond-mask) (= `VectorMask (:tag (meta cond-mask))))
                        (throw (ex-info "IfOp condition did not yield a VectorMask" {:cond cond-mask})))
                    ;; Then branch
                    then-res (translate-ops (bodies 1) venv (:var-env cond-res) active-sym idx-sym branch-opts)
                    _ (when-not (= :yield (:term then-res))
                        (throw (ex-info "IfOp then-branch must end in YieldOp (early return refused)" {:op (.toText o)})))
                    ;; Else branch (or identity when 2-body if)
                    else-res (if (= nb 3)
                               (let [er (translate-ops (bodies 2) venv (:var-env cond-res) active-sym idx-sym branch-opts)]
                                 (when-not (= :yield (:term er))
                                   (throw (ex-info "IfOp else-branch must end in YieldOp (early return refused)" {:op (.toText o)})))
                                 er)
                               {:binds [] :var-env (:var-env cond-res)})
                    ;; Merge every outer VarOp modified in either branch using (.blend else-v then-v cond-mask)
                    base-varenv (:var-env cond-res)
                    [merged-varenv merge-binds]
                    (reduce (fn [[mv mb] [slot base-sym]]
                              (let [tv (get (:var-env then-res) slot base-sym)
                                    ev (get (:var-env else-res) slot base-sym)]
                                (if (= tv ev)
                                  [(assoc mv slot tv) mb]
                                  (let [m (tag-vec (gensym "bl"))]
                                    [(assoc mv slot m) (conj mb m `(.blend ~ev ~tv ~cond-mask))]))))
                            [{} []]
                            base-varenv)]
                (recur (next ops)
                       venv
                       merged-varenv
                       (into (into (into (into binds (:binds cond-res)) (:binds then-res)) (:binds else-res)) merge-binds)
                       stores)))

            (= k "YieldOp")
            (do
              (when-not (:allow-yield? opts)
                (throw (ex-info "Unexpected YieldOp outside IfOp" {:op (.toText o)})))
              {:term :yield
               :yield-val (when (seq operands) (resolve-val (first operands)))
               :binds binds
               :var-env varenv})

            (= k "ReturnOp")
            (do
              (when-not (:allow-return? opts)
                (throw (ex-info "ReturnOp inside IfOp branch refused" {:op (.toText o)})))
              {:term :return
               :ret-val (when (seq operands) (resolve-val (first operands)))
               :binds binds
               :stores stores
               :var-env varenv})

            :else
            (throw (ex-info (str "Unknown operation refused: " k) {:op (.toText o)}))))))))

;; ---------------------------------------------------------------------------
;; Public compilers:
;; 1) compile-scalar-fn: for scalar double(double...) methods like Step.pull (masked tail!)
;; 2) compile-void-step: for void(double[]..., int i) methods like HorizonStep.stepOne

(defn- const-binds-from [const-atom]
  (vec (mapcat (fn [[_ {:keys [sym val]}]]
                 [sym `(DoubleVector/broadcast DoubleVector/SPECIES_PREFERRED ~val)])
               @const-atom)))

(defn compile-scalar-fn
  "Compile a @Reflect double(double...) method into (fn [in-arrs ^doubles out] ...)
  with an unmasked loopBound main loop + masked indexInRange tail for all n >= 0."
  ([f] (compile-scalar-fn f {}))
  ([^CoreOp$FuncOp f opts]
   (let [entry (.entryBlock (.body f))
         ps (vec (.parameters entry))
         in-syms (mapv #(with-meta (gensym (str "a" %)) {:tag 'doubles}) (range (count ps)))
         p-syms  (mapv #(tag-vec (gensym (str "p" %))) (range (count ps)))
         out-sym (with-meta (gensym "out") {:tag 'doubles})
         n-sym   (gensym "n")
         i-sym   (gensym "i")
         act-sym (tag-mask (gensym "act"))
         consts  (atom {})
         base-opts (assoc opts :allow-return? true :allow-yield? false :allow-store? false :consts consts)
         main-res (translate-ops (.body f) (zipmap ps p-syms) {} nil i-sym base-opts)
         tail-res (translate-ops (.body f) (zipmap ps p-syms) {} act-sym i-sym base-opts)]
     (when-not (:ret-val main-res)
       (throw (ex-info "Expected value-returning method" {})))
     `(fn [~in-syms ~out-sym]
        (let [~n-sym (int (alength ~out-sym))
              w# (long (.length DoubleVector/SPECIES_PREFERRED))
              bound# (long (.loopBound DoubleVector/SPECIES_PREFERRED ~n-sym))
              ~@(const-binds-from consts)]
          (when-not (and ~@(map (fn [a] `(<= ~n-sym (alength ~a))) in-syms))
            (throw (IllegalArgumentException. "Input array shorter than output array")))
          (loop [idx# 0]
            (when (< idx# bound#)
              (let [~i-sym (unchecked-int idx#)
                    ~@(mapcat (fn [p a]
                                [p `(DoubleVector/fromArray DoubleVector/SPECIES_PREFERRED ~a ~i-sym)])
                              p-syms in-syms)
                    ~@(:binds main-res)]
                (.intoArray ~(:ret-val main-res) ~out-sym ~i-sym))
              (recur (unchecked-add idx# w#))))
          (when (< bound# (long ~n-sym))
            (let [~i-sym (unchecked-int bound#)
                  ~act-sym (.indexInRange DoubleVector/SPECIES_PREFERRED ~i-sym ~n-sym)
                  ~@(mapcat (fn [p a]
                              [p `(DoubleVector/fromArray DoubleVector/SPECIES_PREFERRED ~a ~i-sym ~act-sym)])
                            p-syms in-syms)
                  ~@(:binds tail-res)]
              (.intoArray ~(:ret-val tail-res) ~out-sym ~i-sym ~act-sym))))))))

(defn compile-void-step
  "Compile a @Reflect void(double[]..., int i) method into (fn [arrs] ...)
  with an unmasked loopBound main loop + masked indexInRange tail and IfOp -> mask+blend."
  ([f] (compile-void-step f {}))
  ([^CoreOp$FuncOp f opts]
   (let [entry (.entryBlock (.body f))
         ps (vec (.parameters entry))
         k (dec (count ps))
         arr-syms (mapv #(with-meta (gensym (str "a" %)) {:tag 'doubles}) (range k))
         n-sym (gensym "n")
         i-sym (gensym "i")
         act-sym (tag-mask (gensym "act"))
         consts (atom {})
         init-venv (assoc (zipmap (subvec ps 0 k) (map (fn [s] {:arr s}) arr-syms))
                          (peek ps) :idx)
         base-opts (assoc opts :allow-return? true :allow-yield? false :allow-store? true :consts consts)
         main-res (translate-ops (.body f) init-venv {} nil i-sym base-opts)
         tail-res (translate-ops (.body f) init-venv {} act-sym i-sym base-opts)]
     (when (:ret-val main-res)
       (throw (ex-info "Expected void method for compile-void-step" {})))
     (let [alias-checks (for [^long i (range k) ^long j (range (inc i) k)]
                          `(identical? ~(arr-syms i) ~(arr-syms j)))]
       `(fn [~arr-syms]
          (let [~n-sym (int (alength ~(first arr-syms)))
                w# (long (.length DoubleVector/SPECIES_PREFERRED))
                bound# (long (.loopBound DoubleVector/SPECIES_PREFERRED ~n-sym))
                ~@(const-binds-from consts)]
            (when-not (and ~@(map (fn [a] `(= ~n-sym (alength ~a))) (rest arr-syms)))
              (throw (IllegalArgumentException. "All state arrays must have equal length")))
            ~@(when (seq alias-checks)
                [`(when (or ~@alias-checks)
                    (throw (IllegalArgumentException. "Aliased array parameters refused")))])
            (loop [idx# 0]
              (when (< idx# bound#)
                (let [~i-sym (unchecked-int idx#)
                      ~@(:binds main-res)]
                  ~@(map (fn [[arr v]] `(.intoArray ~v ~arr ~i-sym)) (:stores main-res)))
                (recur (unchecked-add idx# w#))))
            (when (< bound# (long ~n-sym))
              (let [~i-sym (unchecked-int bound#)
                    ~act-sym (.indexInRange DoubleVector/SPECIES_PREFERRED ~i-sym ~n-sym)
                    ~@(:binds tail-res)]
                ~@(map (fn [[arr v]] `(.intoArray ~v ~arr ~i-sym ~act-sym)) (:stores tail-res))))))))))

;; ---------------------------------------------------------------------------
;; State generators, raw-bit checker, verification suite, and race runner

(defn- alloc-bytes ^long []
  (.getCurrentThreadAllocatedBytes
   ^com.sun.management.ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn clone-state [st] (mapv aclone st))

(defn raw-bit-mismatch
  "Returns nil if every double in all arrays matches raw IEEE-754 bits, else {:arr :i :want :got}."
  [want got]
  (loop [k 0]
    (when (< k (count want))
      (let [^doubles a (want k) ^doubles b (got k) n (alength a)]
        (if (not= n (alength b))
          {:arr k :len-want n :len-got (alength b)}
          (let [bad (loop [i 0]
                      (when (< i n)
                        (if (= (Double/doubleToRawLongBits (aget a i))
                               (Double/doubleToRawLongBits (aget b i)))
                          (recur (inc i))
                          i)))]
            (if bad
              {:arr k :i bad :want (aget a bad) :got (aget b bad)
               :want-hex (format "0x%016x" (Double/doubleToRawLongBits (aget a bad)))
               :got-hex  (format "0x%016x" (Double/doubleToRawLongBits (aget b bad)))}
              (recur (inc k)))))))))

(defn make-horizon-state
  "Build n-particle state for mix :few (~0.1% inside), :half (50% fallen), :many (95% fallen).
  Deterministic seed 7. Non-fallen particles sit on circular orbits at r in [0.15, 1.0]."
  [^long n mix]
  (let [r (Random. 7)
        px (double-array n) py (double-array n) pz (double-array n)
        vx (double-array n) vy (double-array n) vz (double-array n)
        hits (double-array n)
        p-fallen (case mix :few 0.001 :half 0.50 :many 0.95)]
    (dotimes [i n]
      (let [rad (+ 0.15 (* 0.85 (.nextDouble r)))
            th  (* 2.0 Math/PI (.nextDouble r))
            v   (/ 1.0 (Math/sqrt rad))
            roll (.nextDouble r)]
        (if (< roll p-fallen)
          (if (< (.nextDouble r) 0.5)
            ;; Inside softened horizon right now (triggers first `if`!)
            (do (aset px i 0.001) (aset py i 0.001) (aset pz i 0.001)
                (aset vx i 0.1)   (aset vy i -0.1)  (aset vz i 0.0)
                (aset hits i 0.0))
            ;; Already marked fallen (triggers second `if` false path!)
            (do (aset px i (* rad (Math/cos th))) (aset py i (* rad (Math/sin th)))
                (aset pz i (* 0.02 (.nextGaussian r)))
                (aset vx i (* -1.0 v (Math/sin th))) (aset vy i (* v (Math/cos th))) (aset vz i 0.0)
                (aset hits i 1.0)))
          (do (aset px i (* rad (Math/cos th))) (aset py i (* rad (Math/sin th)))
              (aset pz i (* 0.02 (.nextGaussian r)))
              (aset vx i (* -1.0 v (Math/sin th))) (aset vy i (* v (Math/cos th))) (aset vz i 0.0)
              (aset hits i 0.0)))))
    ;; Always include 0, n/2, n-1 inside horizon when n >= 3
    (when (>= n 1) (aset px 0 0.001) (aset py 0 0.001) (aset pz 0 0.001) (aset hits 0 0.0))
    (when (>= n 3)
      (let [m (quot n 2) l (dec n)]
        (aset px m 0.001) (aset py m 0.001) (aset pz m 0.001) (aset hits m 0.0)
        (aset px l 0.001) (aset py l 0.001) (aset pz l 0.001) (aset hits l 0.0)))
    [px py pz vx vy vz hits]))

(defn count-fallen ^long [st]
  (let [^doubles h (peek st) n (alength h)]
    (loop [i 0 c 0]
      (if (< i n) (recur (inc i) (if (> (aget h i) 0.5) (inc c) c)) c))))

(defn run-plain-java! [st]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz ^doubles hits] st]
    (HorizonStep/runPlain px py pz vx vy vz hits)))

(defn run-fiss1024! [st]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz ^doubles hits] st]
    (PlainFiss/run px py pz vx vy vz hits)))

(defn run-hand-vec! [st]
  (let [[^doubles px ^doubles py ^doubles pz ^doubles vx ^doubles vy ^doubles vz ^doubles hits] st]
    (HandVec/run px py pz vx vy vz hits)))

(defn verify-all! []
  (println "=== VERIFICATION SUITE (ALL CHECKS MUST PASS BEFORE TIMING) ===")
  (let [step-cls (Class/forName "Step")
        hor-cls  (Class/forName "HorizonStep")
        bad-cls  (Class/forName "BadIfs")
        pull-fn  (eval (compile-scalar-fn (model step-cls "pull" (repeat 4 Double/TYPE))))
        hor-m    (model hor-cls "stepOne" (conj (vec (repeat 7 (Class/forName "[D"))) Integer/TYPE))
        hor-src  (compile-void-step hor-m)
        hor-fn   (eval hor-src)
        hor-bad  (eval (compile-void-step hor-m {:flip-lt? true}))
        vec-calls (count (filter #(and (seq? %) (= \. (first (seq (str (first %)))))) (tree-seq coll? seq hor-src)))]
    (println (format "Generated HorizonStep vector fn: %d vector calls, width %d"
                     vec-calls (.length DoubleVector/SPECIES_PREFERRED)))

    ;; 1. Tail tests on Step.pull (n = 0, 1, 7, 8, 9, 200003)
    (doseq [n [0 1 7 8 9 200003]]
      (let [r (Random. 7)
            mk #(double-array (repeatedly n (fn [] (+ 0.1 (.nextDouble r)))))
            a [(mk) (mk) (mk) (mk)]
            [^doubles x ^doubles y ^doubles z ^doubles g] a
            w (double-array n) o (double-array n -999.0)]
        (dotimes [i n] (aset w i (Step/pull (aget x i) (aget y i) (aget z i) (aget g i))))
        (pull-fn a o)
        (when-let [mm (raw-bit-mismatch [w] [o])]
          (throw (ex-info "Step.pull tail mismatch!" {:n n :mm mm})))))
    (println "  [1] Step.pull tails (n = 0, 1, 7, 8, 9, 200003): PASS (0 raw-bit diffs)")

    ;; 2. Tail tests on HorizonStep (n = 0, 1, 7, 8, 9, 200003) for Clojure-gen, HandVec, and PlainFiss
    (doseq [n [0 1 7 8 9 200003]]
      (let [st0 (make-horizon-state n :half)
            a (clone-state st0) b (clone-state st0) c (clone-state st0) d (clone-state st0)]
        (run-plain-java! a) (hor-fn b) (run-hand-vec! c) (run-fiss1024! d)
        (when-let [mm (raw-bit-mismatch a b)]
          (throw (ex-info "HorizonStep Clojure-gen tail mismatch!" {:n n :mm mm})))
        (when-let [mm (raw-bit-mismatch a c)]
          (throw (ex-info "HorizonStep HandVec tail mismatch!" {:n n :mm mm})))
        (when-let [mm (raw-bit-mismatch a d)]
          (throw (ex-info "HorizonStep PlainFiss tail mismatch!" {:n n :mm mm})))))
    (println "  [2] HorizonStep tails (n = 0, 1, 7, 8, 9, 200003): PASS (0 raw-bit diffs across clojure-reflect, hand-vec, fiss1024)")

    ;; 3. Extreme IEEE-754 inputs: zero distance, NaN, +/-Inf, -0.0, subnormals, hits=0/1/NaN,
    ;;    plus just-inside, exact-boundary, and just-outside horizon placed in the FINAL partial vector (indices 16, 17, 18 of n=19)
    (let [r-edge (Math/sqrt (- 0.0004 1.0e-4))
          cases [[0.0 0.0 0.0 0.5 -0.3 0.1 0.0] ; 0: exact zero distance -> inside horizon
                 [-0.0 -0.0 -0.0 0.5 -0.3 0.1 0.0]
                 [0.0 0.0 0.0 0.5 -0.3 0.1 1.0] ; already fallen + zero distance
                 [Double/NaN 0.5 0.0 1.0 0.0 0.0 0.0]
                 [0.5 Double/NaN 0.0 1.0 0.0 0.0 1.0] ; NaN + already fallen (must stay untouched!)
                 [0.5 0.5 0.0 1.0 0.0 0.0 Double/NaN] ; hits=NaN -> NaN < 0.5 is false -> stays untouched!
                 [Double/POSITIVE_INFINITY 0.0 0.0 1.0 0.0 0.0 0.0]
                 [Double/NEGATIVE_INFINITY 0.0 0.0 1.0 0.0 0.0 0.0]
                 [1e-200 0.0 0.0 1.0 0.0 0.0 0.0] ; 8: tiny r -> inside horizon
                 [Double/MIN_VALUE 0.0 0.0 1.0 0.0 0.0 0.0]
                 [1e150 0.0 0.0 1.0 0.0 0.0 0.0] ; huge r -> d2=+Inf
                 [1e105 0.0 0.0 1.0 0.0 0.0 0.0] ; d2 finite, d2*sqrt(d2)=+Inf
                 [(Double/longBitsToDouble 0x7ff8000000001234) 0.0 0.0 0.0 0.0 0.0 0.0]
                 [0.5 0.3 0.1 -0.4 0.8 0.0 0.0]
                 [0.2 0.2 0.2 0.1 -0.2 0.3 1.0]
                 [0.8 -0.4 0.0 0.0 0.5 0.0 0.0] ; 15: end of 2nd full 8-wide vector
                 [(Math/nextDown r-edge) 0.0 0.0 0.2 0.3 0.0 0.0] ; 16 (tail): just inside softened horizon
                 [r-edge 0.0 0.0 0.2 0.3 0.0 0.0]                 ; 17 (tail): exact boundary
                 [(Math/nextUp r-edge) 0.0 0.0 0.2 0.3 0.0 0.0]]  ; 18 (tail): just outside softened horizon
          st0 (mapv (fn [col] (double-array (map #(double (nth % col)) cases))) (range 7))
          a (clone-state st0) b (clone-state st0) c (clone-state st0) d (clone-state st0)]
      (dotimes [_ 5]
        (run-plain-java! a) (hor-fn b) (run-hand-vec! c) (run-fiss1024! d)
        (when-let [mm (raw-bit-mismatch a b)]
          (throw (ex-info "Extreme IEEE-754 mismatch (Clojure-gen)!" mm)))
        (when-let [mm (raw-bit-mismatch a c)]
          (throw (ex-info "Extreme IEEE-754 mismatch (HandVec)!" mm)))
        (when-let [mm (raw-bit-mismatch a d)]
          (throw (ex-info "Extreme IEEE-754 mismatch (PlainFiss)!" mm)))))
    (println "  [3] Extreme IEEE-754 (zero, -0.0, NaN, payload, +/-Inf, subnormals, hits=NaN + horizon edge in final partial vector [16..18]/19, 5 steps): PASS")

    ;; 4. All 3 mixes at n = 200,000 before timing
    (doseq [mix [:few :half :many]]
      (let [st0 (make-horizon-state 200000 mix)
            a (clone-state st0) b (clone-state st0) c (clone-state st0) d (clone-state st0)]
        (run-plain-java! a) (hor-fn b) (run-hand-vec! c) (run-fiss1024! d)
        (when-let [mm (raw-bit-mismatch a b)]
          (throw (ex-info "200k mix mismatch (Clojure-gen)!" {:mix mix :mm mm})))
        (when-let [mm (raw-bit-mismatch a c)]
          (throw (ex-info "200k mix mismatch (HandVec)!" {:mix mix :mm mm})))
        (when-let [mm (raw-bit-mismatch a d)]
          (throw (ex-info "200k mix mismatch (PlainFiss)!" {:mix mix :mm mm})))
        (println (format "  [4] 200k mix=%-4s fallen=%6d (%.1f%%): PASS (0 raw-bit diffs across all variants)"
                         (name mix) (count-fallen a) (* 100.0 (/ (double (count-fallen a)) 200000.0))))))

    ;; 5. Unknown/unsupported IfOp & op refusals (never skipped!)
    (let [da (Class/forName "[D")
          da7 (conj (vec (repeat 7 da)) Integer/TYPE)]
      (doseq [[nm params mode]
              [["badCallInIf"           [da da Integer/TYPE] :void]
               ["badEarlyReturn"        [da da Integer/TYPE] :void]
               ["badStoreInIf"          [da da Integer/TYPE] :void]
               ["badIndexCompare"       [da Integer/TYPE]    :void]
               ["badCrossLane"          [da Integer/TYPE]    :void]
               ["badNonDoubleConst"     [Double/TYPE]        :scalar]
               ["badLoopInIf"           [da Integer/TYPE]    :void]
               ["badStoreThenLoadEarly" da7                  :void]
               ["badStoreThenLoadLate"  da7                  :void]]]
        (let [fm (model bad-cls nm params)
              refused? (try
                         (if (= mode :void) (compile-void-step fm) (compile-scalar-fn fm))
                         false
                         (catch Exception _ true))]
          (when-not refused?
            (throw (ex-info "BadIfs method was NOT refused!" {:method nm}))))))
    (println "  [5] Refusal checks (7 unsupported ops/ifs + 2 store-then-load): ALL 9 REFUSED")

    ;; 6. Planted faults: (6a) 1-bit fault, (6b) wrong side of `if` (flipped LtOp->GeOp)
    (let [st0 (make-horizon-state 257 :half)
          a (clone-state st0) b (clone-state st0) f-if (clone-state st0)]
      (run-plain-java! a) (hor-fn b) (hor-bad f-if)
      ;; 6a: 1-bit fault on one element
      (aset ^doubles (b 0) 123 (Math/nextUp (aget ^doubles (b 0) 123)))
      (let [mm1 (raw-bit-mismatch a b)
            mm2 (raw-bit-mismatch a f-if)]
        (when-not (and mm1 (= 0 (:arr mm1)) (= 123 (:i mm1)))
          (throw (ex-info "1-bit planted fault was NOT caught!" {:mm mm1})))
        (when-not mm2
          (throw (ex-info "Wrong-side-of-if planted fault was NOT caught!" {})))
        (println (format "  [6] Planted faults caught: 1-bit at arr=%d idx=%d | wrong-side-of-if at arr=%d idx=%d (fallen plain=%d vs bad=%d)"
                         (:arr mm1) (:i mm1) (:arr mm2) (:i mm2) (count-fallen a) (count-fallen f-if)))))

    ;; 7. Aliased array parameters: refused loudly at run time (never silently wrong),
    ;;    and Step.pull in-place output aliasing produces bit-identical output
    (let [[px py pz vx vy vz hits] (make-horizon-state 19 :half)]
      (doseq [aliased [[px px pz vx vy vz hits]
                       [px py pz px vy vz hits]
                       [px py pz vx vy vz px]]]
        (let [refused? (try (hor-fn aliased) false (catch IllegalArgumentException _ true))]
          (when-not refused?
            (throw (ex-info "Aliased array parameters were NOT refused!" {}))))))
    (let [r (Random. 7) n 19
          mk #(double-array (repeatedly n (fn [] (+ 0.1 (.nextDouble r)))))
          ^doubles x (mk) ^doubles y (mk) ^doubles z (mk) ^doubles g (mk)
          w (double-array n)
          x-copy (aclone x)]
      (dotimes [i n] (aset w i (Step/pull (aget x i) (aget y i) (aget z i) (aget g i))))
      (pull-fn [x-copy y z g] x-copy)
      (when-let [mm (raw-bit-mismatch [w] [x-copy])]
        (throw (ex-info "Step.pull aliased output mismatch!" {:mm mm}))))
    (println "  [7] Aliasing checks (void-step aliased params refused at runtime; Step.pull in-place bit-exact): PASS")
    (println "=== ALL VERIFICATION CHECKS PASSED ===")))

(defn run-one-race! [variant mix-str ^long n label]
  (let [mix (keyword mix-str)
        hor-cls (Class/forName "HorizonStep")
        hor-m (model hor-cls "stepOne" (conj (vec (repeat 7 (Class/forName "[D"))) Integer/TYPE))
        hor-fn (when (= variant "clojure-reflect") (eval (compile-void-step hor-m)))
        step! (case variant
                "plain-java"      run-plain-java!
                "fiss1024"        run-fiss1024!
                "clojure-reflect" hor-fn
                "hand-vec"        run-hand-vec!)
        show (or label variant)
        st0 (make-horizon-state n mix)
        ;; Check BEFORE timing (1 step from fresh state against plain Java)
        pre-ref (doto (clone-state st0) run-plain-java!)
        pre-cand (doto (clone-state st0) step!)]
    (when-let [mm (raw-bit-mismatch pre-ref pre-cand)]
      (throw (ex-info "Pre-timing bit mismatch!" {:variant show :mix mix :mm mm})))
    ;; Warm up 400 steps, then time 101 steps on st with zero timing-harness allocation
    (let [st (clone-state st0)
          warm 400 timed 101
          ts (double-array timed)]
      (dotimes [_ warm] (step! st))
      (let [a0 (alloc-bytes)
            _  (dotimes [k timed]
                 (let [t0 (System/nanoTime)]
                   (step! st)
                   (aset ts k (/ (double (- (System/nanoTime) t0)) 1e6))))
            b-per-step (/ (double (- (alloc-bytes) a0)) (double timed))
            _  (java.util.Arrays/sort ts)
            med (aget ts 50)]
        ;; Check AFTER timing on the exact 501-step trajectory against plain Java!
        (when-not (= variant "plain-java")
          (let [post-ref (clone-state st0)]
            (dotimes [_ (+ warm timed)] (run-plain-java! post-ref))
            (when-let [mm (raw-bit-mismatch post-ref st)]
              (throw (ex-info "Post-timing 501-step bit mismatch!" {:variant show :mix mix :mm mm})))))
        (println (format "RACE %-18s mix=%-4s n=%6d | median=%.4f ms (min=%.4f max=%.4f) | alloc=%8.1f B/step | fallen=%6d | bits=ok"
                         show (name mix) n med (aget ts 0) (aget ts (dec timed)) b-per-step (count-fallen st)))))))

(defn -main [& [mode arg1 arg2 arg3 arg4]]
  (case mode
    "verify" (verify-all!)
    "race"   (run-one-race! arg1 arg2 (parse-long (or arg3 "200000")) arg4))
  (flush)
  (shutdown-agents))
