(ns valhalla.gpu-steps
  "Times many black hole steps in one GPU call, driven from Clojure through OpenCL.
  Args: particles calls steps-per-call [fault]. Same start, physics and comparison as babylon/BlackHoleGpu.java."
  (:require [clojure.java.io :as io]
            [valhalla.opencl :as cl])
  (:import (java.util Random) StepsPlain))

(defn start-state
  "Seven float arrays: x y z vx vy vz hits. Particles 0, n/2 and n-1 start inside on purpose."
  [^long n]
  (let [r (Random. 7)
        [px py pz vx vy _ :as state] (vec (repeatedly 7 #(float-array n)))]
    (dotimes [i n]
      (let [rad (+ 0.15 (* 0.85 (.nextDouble r)))
            t (* 2 Math/PI (.nextDouble r))
            v (/ 1.0 (Math/sqrt rad))]
        (aset ^floats px i (float (* rad (Math/cos t))))
        (aset ^floats py i (float (* rad (Math/sin t))))
        (aset ^floats pz i (float (* 0.02 (.nextGaussian r))))
        (aset ^floats vx i (float (- (* v (Math/sin t)))))
        (aset ^floats vy i (float (* v (Math/cos t))))))
    (doseq [i [0 (quot n 2) (dec n)] a [px py pz]] (aset ^floats a (int i) (float 0.001)))
    state))

(defn- difference [cpu gpu]
  (reduce max 0.0 (map (fn [^floats a ^floats b]
                         (loop [i 0 worst 0.0]
                           (if (< i (alength a))
                             (let [d (Math/abs (- (double (aget a i)) (double (aget b i))))]
                               (recur (inc i) (if (<= d 1e9) (max worst d) 1e9))) ; NaN counts as wrong
                             worst)))
                       cpu gpu)))

(defn- median [xs] (nth (sort xs) (quot (count xs) 2)))

(defn -main [& [n calls sub fault]]
  (let [n (parse-long n) calls (parse-long calls) sub (parse-long sub)
        gpu (start-state n) cpu (start-state n)
        r (cl/time-steps! (slurp (io/resource "valhalla/orbit_steps.cl")) "orbit_steps" gpu calls sub)
        ms #(/ (double %) 1e6)
        cpu-ns (mapv (fn [_] (let [t (System/nanoTime)]
                               (StepsPlain/run (into-array (subvec cpu 0 6)) ^floats (peek cpu) (long sub))
                               (- (System/nanoTime) t)))
                     (range calls))
        _ (when fault (let [^floats y (gpu 1) i (quot n 3)] (aset y i (float (+ (aget y i) 0.001)))))
        place (difference (subvec cpu 0 3) (subvec gpu 0 3))
        speed (difference (subvec cpu 3 6) (subvec gpu 3 6))
        hits-differ (- n (count (filter true? (map == (peek cpu) (peek gpu)))))
        fallen (count (filter pos? (peek cpu)))
        ok (and (< place 1e-4) (zero? hits-differ) (>= fallen 3))]
    (printf "%s | %d particles, %d calls of %d steps | GPU from Clojure by OpenCL: median %.3f ms a call = %.4f ms a step%s, first call %.1f ms, copy back %.2f ms | plain Java, one core: %.4f ms a step | largest difference place %.1e speed %.1e | fallen in %d, wrong %d | %s%n"
            (:gpu r) n calls sub (ms (median (:calls-ns r))) (/ (ms (median (:calls-ns r))) sub)
            ;; Apple's event clock does not count nanoseconds, so its figure is left out there.
            (if (= "Apple" (:platform r)) "" (format ", of it kernel %.4f" (/ (ms (median (:kernel-ns r))) sub)))
            (ms (first (:calls-ns r))) (ms (:copy-back-ns r))
            (/ (ms (median cpu-ns)) sub) place speed fallen hits-differ (if ok "ok" "WRONG"))
    (flush)
    (shutdown-agents)
    (System/exit (if ok 0 2))))
