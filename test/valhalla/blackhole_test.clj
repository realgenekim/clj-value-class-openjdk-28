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

;; Round after each operation, even intermediate products. Clojure would
;; otherwise promote operands to double. This is a correctness reference.
(defn- step-scalar32! [[^floats px ^floats py ^floats pz ^floats vx ^floats vy ^floats vz] dt]
  (let [dt (float dt)]
    (loop [i 0 eaten 0]
      (if (< i (alength px))
        (let [x (aget px i) y (aget py i) z (aget pz i)
              xy (float (+ (float (* x x)) (float (* y y))))
              d2 (float (+ (float (+ xy (float (* z z)))) (float bh/SOFT)))]
          (if (< d2 (float bh/HORIZON2))
            (let [[^valhalla.blackhole.IVec3 p ^valhalla.blackhole.IVec3 v]
                  (bh/spawn-id (+ i (* 31 eaten)))]
              (aset px i (float (.-x p))) (aset py i (float (.-y p))) (aset pz i (float (.-z p)))
              (aset vx i (float (.-x v))) (aset vy i (float (.-y v))) (aset vz i (float (.-z v)))
              (recur (inc i) (inc eaten)))
            (let [den (float (* d2 (float (Math/sqrt d2))))
                  k (float (* dt (float (/ (- bh/GM) den))))]
              (doseq [[^floats p ^floats v] [[px vx] [py vy] [pz vz]]]
                (let [vel (float (+ (aget v i) (float (* (aget p i) k))))]
                  (aset v i vel)
                  (aset p i (float (+ (aget p i) (float (* vel dt)))))))
              (recur (inc i) eaten))))
        eaten))))

(deftest simd32-matches-rounded-scalar
  (let [width (.length jdk.incubator.vector.FloatVector/SPECIES_PREFERRED)]
    (doseq [n [0 1 (dec width) width (inc width) 259]]
      (let [a (mapv float-array (bh/init-arr n))
            b (mapv aclone a)]
        (dotimes [s (if (= n 259) 2000 48)]
          (when (zero? (mod s 17))
            (doseq [idx [0 (dec width) (inc width) (dec n)] :when (< -1 idx n)
                    state [a b] arr (take 3 state)]
              (aset ^floats arr idx (float 0))))
          (is (= (step-scalar32! a 2e-4) (bh/step-simd32! b 2e-4)) [n s :eaten])
          (doseq [[^floats x ^floats y] (map vector a b)]
            (is (java.util.Arrays/equals x y) [n s])))))))

(deftest natural-plunge
  ;; Start outside the horizon. Unlike the forced hits above, particles
  ;; cross it through integration on different steps (Neon's plunge case).
  (let [a (bh/init-arr 67)
        indices [0 1 7 8 15 16 23 31 40 63 64 66]]
    (doseq [[k i] (map-indexed vector indices)
            [^doubles axis v] (map vector a [(+ 0.025 (* 0.0025 k)) 0.0 0.0 -0.4 0.2 0.0])]
      (aset axis i (double v)))
    (let [b (mapv aclone a)]
      (loop [s 0 total 0]
        (if (< s 600)
          (let [hits (bh/step-arr! a 2e-4)]
            (is (= hits (bh/step-simd! b 2e-4)) [s :eaten])
            (is (every? true? (map same-bits? a b)) [s :state])
            (recur (inc s) (+ total hits)))
          (is (= (count indices) total)))))))
