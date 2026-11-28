(ns valhalla.probe
  (:require [valhalla.defvalue :refer [defvalue]]))

(defvalue Vec3 [^double x ^double y ^double z])

(defn -main [& _]
  (let [a (->Vec3 1.0 2.0 3.0)
        b (->Vec3 1.0 2.0 3.0)]
    (println "value?         " (.isValue (class a)))
    (println "printed        " (pr-str a))
    (println "identical? a b " (identical? a b) " <- two separate `new`s, same fields")
    (println "(= a b)        " (= a b))
    (println "x via field    " (.-x ^Vec3 a))
    (println "locking a ->   "
             (try (locking a :locked) (catch Throwable t (.getName (class t)))))))
