(ns valhalla.defvalue
  "Emit JEP 401 value classes from Clojure.

  deftype/defrecord can't do this: Clojure's compiler emits Java 8 class files
  with ACC_SUPER (= ACC_IDENTITY), so every class it makes is an identity class.
  A value class, in bytecode, is:
    1. class file version 72.65535 (JDK 28 + preview)
    2. class flags WITHOUT ACC_IDENTITY (0x0020)
    3. every instance field ACC_FINAL | ACC_STRICT_INIT (0x0800)
    4. constructor writes all fields BEFORE invoking super.<init>
  We build exactly that with the java.lang.classfile API."
  (:import (java.lang.classfile ClassFile ClassBuilder CodeBuilder TypeKind)
           (java.lang.constant ClassDesc ConstantDescs MethodTypeDesc)
           (java.util.function Consumer)))

(def ^:private ACC_PUBLIC 0x0001)
(def ^:private ACC_FINAL 0x0010)
(def ^:private ACC_STRICT_INIT 0x0800)

(def ^:private prim-descs
  {'double ConstantDescs/CD_double
   'long   ConstantDescs/CD_long
   'int    ConstantDescs/CD_int
   'float  ConstantDescs/CD_float
   'short  ConstantDescs/CD_short
   'byte   ConstantDescs/CD_byte
   'Object ConstantDescs/CD_Object})

(defn- field-desc ^ClassDesc [tag]
  (or (prim-descs tag)
      (throw (IllegalArgumentException.
              (str "defvalue: unsupported field tag ^" tag
                   " (supported: " (pr-str (sort (map name (keys prim-descs))))
                   "; leave a field untagged for Object)")))))

(defn- consumer ^Consumer [f]
  (reify Consumer (accept [_ x] (f x))))

(defn value-class-bytes
  "Bytes for a public final value class `cname` with fields [[name tag] ...]."
  ^bytes [^String cname fields]
  (let [this-cd (ClassDesc/of cname)
        descs   (mapv (comp field-desc second) fields)
        ctor-mt (MethodTypeDesc/of ConstantDescs/CD_void
                                   ^"[Ljava.lang.constant.ClassDesc;" (into-array ClassDesc descs))]
    (.build (ClassFile/of) this-cd
            (consumer
             (fn [^ClassBuilder cb]
               (.withVersion cb 72 65535)
               (.withFlags cb (int (bit-or ACC_PUBLIC ACC_FINAL)))   ; no ACC_IDENTITY
               (.withSuperclass cb ConstantDescs/CD_Object)
               (doseq [[[fname _] ^ClassDesc d] (map vector fields descs)]
                 (.withField cb ^String (name fname) d
                             (int (bit-or ACC_PUBLIC ACC_FINAL ACC_STRICT_INIT))))
               (.withMethodBody
                cb ConstantDescs/INIT_NAME ctor-mt (int ACC_PUBLIC)
                (consumer
                 (fn [^CodeBuilder code]
                   ;; strict fields: assign everything first ("early larval" state)...
                   (loop [[[fname _] & more] fields, [^ClassDesc d & ds] descs, slot 1]
                     (when fname
                       (let [tk (TypeKind/from d)]
                         (.aload code 0)
                         (.loadLocal code tk (int slot))
                         (.putfield code this-cd ^String (name fname) d)
                         (recur more ds (+ slot (.slotSize tk))))))
                   ;; ...then call super()
                   (.aload code 0)
                   (.invokespecial code ConstantDescs/CD_Object ConstantDescs/INIT_NAME
                                   ConstantDescs/MTD_void)
                   (.return_ code)))))))))

(defn- tag-of [sym] (or (:tag (meta sym)) 'Object))

(defmacro defvalue
  "(defvalue Vec3 [^double x ^double y ^double z])
  Defines value class <current-ns>.Vec3, imports it, and defines ->Vec3.
  Fields are read with (.-x ^Vec3 v). Requires --enable-preview at runtime."
  [cname fields]
  (let [fqn   (str (namespace-munge *ns*) "." cname)
        specs (mapv (fn [f] [f (tag-of f)]) fields)
        bytes (value-class-bytes fqn specs)]
    (.defineClass ^clojure.lang.DynamicClassLoader @clojure.lang.Compiler/LOADER
                  fqn bytes nil)
    (let [csym (symbol fqn)
          ;; Clojure fns only take long/double primitives, so byte/short/int/float
          ;; fields arrive as long/double and get narrowed (unchecked) at `new`.
          arg-tag {'byte 'long 'short 'long 'int 'long 'float 'double 'long 'long 'double 'double}
          narrow  {'byte 'unchecked-byte 'short 'unchecked-short
                   'int 'unchecked-int 'float 'unchecked-float}
          args (mapv #(let [t (tag-of %)]
                        (cond-> (symbol (name %))
                          (arg-tag t) (with-meta {:tag (arg-tag t)})))
                     fields)
          v    (gensym "v")]
      `(do
         (import '~csym)
         (defn ~(symbol (str "->" cname)) ~(with-meta args {:tag csym})
           (new ~csym ~@(map (fn [a f] (if-let [n (narrow (tag-of f))] (list n a) a))
                             args fields)))
         (defmethod print-method ~csym [~(with-meta v {:tag csym}) ^java.io.Writer w#]
           (.write w# (str "#" ~(str cname) ~(mapv #(list '. v (symbol (str "-" (name %)))) fields))))
         ~csym))))
