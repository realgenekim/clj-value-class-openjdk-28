(ns valhalla.bench.loop-probe
  "E6LoopShape: the same PixelCsum loop as aget-probe/csum-aget-val, but with
  *unchecked-math* on, so + and inc compile to plain (non-overflow-checked) ops."
  (:import (valhalla.jmh E6AgetProbe$PPixel E6AgetProbe$IPPixel)))

(set! *warn-on-reflection* true)
(set! *unchecked-math* true)

(defn csum-unchecked-val ^long [^"[Lvalhalla.jmh.E6AgetProbe$PPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^E6AgetProbe$PPixel (aget a i)) 0xff))) s))))

(defn csum-unchecked-id ^long [^"[Lvalhalla.jmh.E6AgetProbe$IPPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^E6AgetProbe$IPPixel (aget a i)) 0xff))) s))))
