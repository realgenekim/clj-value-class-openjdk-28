(ns ^{:clj-kondo/config '{:linters {:unresolved-symbol {:exclude [acc-val V3 x y z]}}}}
 valhalla.bench.value
  "Value-class benchmark helpers. Needs JDK 28 EA + --enable-preview.
    acc-val      E3 accumulator, same def-acc source as valhalla.bench.ident/acc-id
    make-pixels  E6 input arrays, built exactly as valhalla.pixel/-main does"
  (:require [valhalla.bench.ident :refer [def-acc]]
            [valhalla.defvalue :refer [defvalue]]
            [valhalla.pixel])
  (:import (valhalla.pixel IPixel Pixel)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defvalue V3 [^double x ^double y ^double z])

(def-acc acc-val V3)

(defn make-pixels
  "[identity-array value-array], n pixels each, same contents as valhalla.pixel."
  [n]
  (let [n  (long n)
        ip (make-array IPixel n)
        vp (make-array Pixel n)]
    (dotimes [i n]
      (let [v (unchecked-int (* i 2654435761))]
        (aset ^objects ip i (IPixel. v))
        (aset ^objects vp i (Pixel. v))))
    [ip vp]))
