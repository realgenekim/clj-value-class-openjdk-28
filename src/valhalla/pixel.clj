(ns valhalla.pixel
  "David Simms' Devoxx 2026 PixelCsum slide (~10:45), in Clojure.
  Same structure as java/PixelCsum.java so the two are comparable."
  (:require [valhalla.defvalue :refer [defvalue]]))

(set! *warn-on-reflection* true)

(defvalue Pixel [^int argb])
(deftype IPixel [^int argb])

(defn csum-val ^long [^"[Lvalhalla.pixel.Pixel;" px]
  (let [n (alength px)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^Pixel (aget px i)) 0xff))) s))))

(defn csum-id ^long [^"[Lvalhalla.pixel.IPixel;" px]
  (let [n (alength px)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^IPixel (aget px i)) 0xff))) s))))

(defn- ms-per [f arr]
  (let [t (System/nanoTime)] (dotimes [_ 50] (f arr)) (/ (- (System/nanoTime) t) 50 1e6)))

(defn -main [& _]
  (let [n  10000000
        ip (make-array IPixel n)
        vp (make-array Pixel n)]
    (dotimes [i n]
      (let [v (unchecked-int (* i 2654435761))]
        (aset ^"[Lvalhalla.pixel.IPixel;" ip i (IPixel. v))
        (aset ^"[Lvalhalla.pixel.Pixel;" vp i (Pixel. v))))
    (assert (= (csum-id ip) (csum-val vp)))
    (dotimes [_ 3]
      (dotimes [_ 20] (csum-id ip) (csum-val vp))
      (let [mi (ms-per csum-id ip) mv (ms-per csum-val vp)]
        (println (format "clj   identity %.3f ms  value %.3f ms  gain %+.0f%%" mi mv (* 100 (- (/ mi mv) 1)))))))
  (shutdown-agents))
