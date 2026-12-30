(ns valhalla.blackhole-test
  (:require [clojure.test :refer [deftest is testing]]
            [valhalla.blackhole :as bh])
  (:import (jdk.incubator.vector DoubleVector)))

(defn- same-bits? [^doubles a ^doubles b]
  (and (= (alength a) (alength b))
       (loop [i 0]
         (or (= i (alength a))
             (and (= (Double/doubleToRawLongBits (aget a i))
                     (Double/doubleToRawLongBits (aget b i)))
                  (recur (inc i)))))))

(defn- compare-steps [step n steps width]
  (let [a (bh/init-arr n) b (mapv aclone a)]
    (dotimes [s steps]
      ;; The normal benchmark seldom eats. Force simultaneous hits in
      ;; different lanes, subsequent blocks and the last partial block.
      (let [hits (when (zero? (mod s 17))
                   (filter #(< -1 % n) (distinct [0 (dec width) (+ width 2) (dec n)])))]
        (doseq [i hits state [a b] arr (take 3 state)]
          (aset ^doubles arr i 0.0))
        (let [expected (bh/step-arr! a 2e-4) actual (step b 2e-4)]
          (is (<= (count hits) expected))
          (is (= expected actual) [n s :eaten])
          (doseq [[axis x y] (map vector [:x :y :z :vx :vy :vz] a b)]
            (is (same-bits? x y) [n s axis])))))))

(deftest simd-matches-arrays
  (let [width (.length DoubleVector/SPECIES_PREFERRED)]
    (testing "empty, short, exact and every tail length"
      (doseq [n (range (inc (* 3 width)))]
        (compare-steps bh/step-simd! n 48 width)))
    (testing "long trajectory including repeated respawn"
      (compare-steps bh/step-simd! 259 2000 width))))

(deftest softened-horizon
  ;; All positions are within radius 0.02. Adding SOFT before comparing
  ;; keeps some alive. Exercise both full vectors and a partial vector.
  (let [r (Math/sqrt (- bh/HORIZON2 bh/SOFT))
        xs (double-array (take 19 (cycle [(Math/nextDown r) r (Math/nextUp r) 0.019 0.0])))
        a (into [xs] (repeatedly 5 #(double-array (alength xs))))
        b (mapv aclone a)
        eaten (bh/step-arr! a 0.0)]
    (is (< 0 eaten (alength xs)))
    (is (= eaten (bh/step-simd! b 0.0)))
    (is (every? true? (map same-bits? a b)))))
