(ns valhalla.gpu-test
  "CPU-only tests for the one-step OpenCL verifier."
  (:require [clojure.test :refer [deftest is]]
            [valhalla.blackhole :as bh]
            [valhalla.gpu :as gpu]))

(deftest reject-bad-results
  (let [compare-axis #'gpu/compare-axis
        a (float-array [1.0 -0.0])]
    (is (zero? (:different-bits (compare-axis a (aclone a)))))
    (is (= 1 (:different-bits (compare-axis a (float-array [1.0 0.0])))))
    (doseq [x [0.01 Float/NaN Float/POSITIVE_INFINITY]]
      (is (thrown? clojure.lang.ExceptionInfo (compare-axis a (float-array [1.0 x])))))))

(deftest ordered-respawn
  (let [state (mapv float-array (bh/init-arr 17))
        expected #{0 7 16}
        hits (float-array 17)]
    (doseq [i expected]
      (aset hits i (float 1))
      (doseq [arr (take 3 state)] (aset ^floats arr i (float 0))))
    (let [cpu (mapv aclone state)]
      (is (= 3 (bh/step-simd32! cpu 2.0e-4) (#'gpu/restore-hits! state hits expected)))
      (doseq [i expected [a b] (map vector cpu state)]
        (is (== (aget ^floats a i) (aget ^floats b i)))))
    (doseq [[i x] [[0 0.0] [4 1.0] [16 Float/NaN]]]
      (let [bad (aclone hits)]
        (aset bad i (float x))
        (is (thrown? clojure.lang.ExceptionInfo (#'gpu/restore-hits! state bad expected)))))))
