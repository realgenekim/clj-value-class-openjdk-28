(ns valhalla.gpu
  (:require [clojure.java.io :as io]
            [valhalla.opencl :as cl]
            [valhalla.blackhole :as bh]))

(defn- addition! []
  (let [n 257
        a (float-array (range n))
        b (float-array (map #(- (* 3 %) 7) (range n)))
        cpu (float-array (map + a b))
        out (float-array n Float/NaN)
        receipt (cl/execute! (slurp (io/resource "valhalla/add.cl")) "add" [a b out] [2])
        mismatch (fn [^floats actual] (java.util.Arrays/mismatch cpu actual))
        bad (aclone out)]
    (prn receipt)
    (when-not (= -1 (mismatch out))
      (throw (ex-info "Wrong GPU sum" {:index (mismatch out)})))
    (aset bad 256 (float (inc (aget bad 256))))
    (when-not (= 256 (mismatch bad))
      (throw (ex-info "Undetected planted fault" {})))
    (prn {:addition :pass :exact n :first (aget out 0) :last (aget out 256)
          :planted-error-detected-at (mismatch bad)})))

(defn- compare-axis [^floats expected ^floats actual]
  ;; Require finite results and bound the absolute error for this one step.
  (loop [i 0 differing 0 largest 0.0]
    (if (< i (alength expected))
      (let [x (aget expected i) y (aget actual i)
            error (Math/abs (- (double x) (double y)))]
        (when-not (<= error 2e-6)
          (throw (ex-info "Wrong GPU component" {:index i :cpu x :gpu y :error error})))
        (recur (inc i) (if (= (Float/floatToRawIntBits x) (Float/floatToRawIntBits y))
                         differing (inc differing)) (max largest error)))
      {:different-bits differing :max-abs largest})))

(defn- restore-hits! [state ^floats hits expected]
  (loop [i 0 eaten 0]
    (if (< i (alength hits))
      (let [hit? (contains? expected i)]
        (when-not (== (aget hits i) (if hit? 1.0 0.0))
          (throw (ex-info "Wrong GPU hit flag" {:index i :flag (aget hits i)})))
        (when hit? (#'bh/respawn-float! state i eaten nil))
        (recur (inc i) (if hit? (inc eaten) eaten)))
      eaten)))

(defn- orbit! []
  (let [n 200000 expected #{0 7 199999}
        state (mapv float-array (bh/init-arr n))
        _ (doseq [i expected arr (take 3 state)] (aset ^floats arr i (float 0)))
        cpu (mapv aclone state)
        eaten (bh/step-simd32! cpu 2.0e-4)
        hits (float-array n Float/NaN)
        receipt (cl/execute! (slurp (io/resource "valhalla/orbit.cl"))
                             "orbit" (conj state hits) (range 7))
        start (System/nanoTime)
        actual (restore-hits! state hits expected)
        finish-ns (- (System/nanoTime) start)]
    (prn receipt)
    (when-not (= eaten actual)
      (throw (ex-info "Respawn count mismatch" {:cpu eaten :gpu actual})))
    (let [axes (mapv compare-axis cpu state)]
      (prn {:orbit :pass :components (* 6 n) :eaten actual :flags n
            :different-bits (reduce + (map :different-bits axes))
            :max-abs (reduce max (map :max-abs axes))
            :including-transfers-and-hit-check-ns (+ (:transfer-and-run-ns receipt) finish-ns)
            :axes (zipmap [:x :y :z :vx :vy :vz] axes)}))))

(defn -main [mode]
  (case mode "add" (addition!) "orbit" (orbit!)))
