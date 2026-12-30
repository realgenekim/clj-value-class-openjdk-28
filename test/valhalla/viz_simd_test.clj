(ns valhalla.viz-simd-test
  (:require [clojure.test :refer [deftest is]]
            [valhalla.viz :as viz])
  (:import (java.util Arrays SplittableRandom)))

(deftest same-chunks-and-random-streams
  (doseq [n [7 1031] threads [1 2 (.availableProcessors (Runtime/getRuntime))]]
    (let [a (viz/init-arrs! (viz/make-arrs n) (SplittableRandom. 43))
          b (mapv aclone a)
          ra (viz/chunk-rngs (SplittableRandom. 42))
          rb (viz/chunk-rngs (SplittableRandom. 42))
          pool (viz/pool threads)]
      (dotimes [frame 16]
        (when (zero? (mod frame 4))
          (doseq [state [a b] arr (take 3 state) i (range 0 n 3)]
            (aset ^doubles arr i 0.0)))
        (is (= (viz/step! 3 a nil 0.4 8 ra)
               (viz/step! 7 b nil 0.4 8 rb pool)) [n threads frame])
        (doseq [[^doubles x ^doubles y] (map vector a b)]
          (is (Arrays/equals x y) [n threads frame (Arrays/mismatch x y)])))
      (is (= (mapv #(.nextLong ^SplittableRandom %) ra)
             (mapv #(.nextLong ^SplittableRandom %) rb))))))
