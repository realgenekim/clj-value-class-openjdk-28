(ns valhalla.bench.aget-probe
  "Clojure halves of E6AgetProbe. Loads only in a preview fork (references a value class)."
  (:import (valhalla.jmh E6AgetProbe E6AgetProbe$PPixel E6AgetProbe$IPPixel)))

(set! *warn-on-reflection* true)

;; (aget a i) => (. clojure.lang.RT (aget a (int i))) => RT.aget(Object[], int)
(defn csum-aget-id ^long [^"[Lvalhalla.jmh.E6AgetProbe$IPPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^E6AgetProbe$IPPixel (aget a i)) 0xff))) s))))

(defn csum-aget-val ^long [^"[Lvalhalla.jmh.E6AgetProbe$PPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb ^E6AgetProbe$PPixel (aget a i)) 0xff))) s))))

;; same loop, but the array load happens in a typed Java helper (its own profile)
(defn csum-typed-at ^long [^"[Lvalhalla.jmh.E6AgetProbe$PPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (.-argb (E6AgetProbe/at a (int i))) 0xff))) s))))

(defn csum-typed-argb ^long [^"[Lvalhalla.jmh.E6AgetProbe$PPixel;" a]
  (let [n (alength a)]
    (loop [i 0 s 0]
      (if (< i n) (recur (inc i) (+ s (bit-and (E6AgetProbe/argbAt a (int i)) 0xff))) s))))
