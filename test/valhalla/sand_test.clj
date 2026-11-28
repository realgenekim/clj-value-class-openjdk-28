(ns valhalla.sand-test
  "Falling sand invariants. Run (JDK 28 EA, preview):
     ./run28 -M:valhalla:test -e \"(require 'valhalla.sand-test) (clojure.test/run-tests 'valhalla.sand-test)\""
  (:require [clojure.test :refer [deftest is testing]]
            [valhalla.sand :as sand]))

(deftest four-representations-bit-identical
  (testing "identity / value / packed / mutable give the same grid after 250 frames (emitters on)"
    (let [init (sand/initial-state 160 120)
          snaps (for [m [1 2 3 4]]
                  (vec (sand/snapshot (sand/run-frames (sand/make-world m 160 120 init 0) 250 sand/EMIT))))]
      (is (apply = snaps)))))

(deftest representation-switch-preserves-state
  (let [init (sand/initial-state 96 80)
        a (sand/run-frames (sand/make-world 1 96 80 init 0) 120 sand/EMIT)
        b (-> (sand/make-world 1 96 80 init 0) (sand/run-frames 40 sand/EMIT)
              (sand/switch-rep 2) (sand/run-frames 40 sand/EMIT)
              (sand/switch-rep 3) (sand/run-frames 20 sand/EMIT)
              (sand/switch-rep 4) (sand/run-frames 20 sand/EMIT))]
    (is (= (vec (sand/snapshot a)) (vec (sand/snapshot b))))))

(deftest sand-and-water-conserved
  (testing "with emitters/drains off, every frame keeps the sand and water counts"
    (let [init (sand/initial-state 160 120)
          c0 (sand/counts init)]
      (is (pos? (:sand c0)))
      (is (pos? (:water c0)))
      (doseq [m [1 2 3 4]]
        (loop [w (sand/make-world m 160 120 init 0) k 0]
          (when (< k 300)
            (let [c (sand/counts (sand/snapshot w))]
              (is (= (:sand c0) (:sand c)) (str "mode " m " frame " k " sand"))
              (is (= (:water c0) (:water c)) (str "mode " m " frame " k " water"))
              (recur (sand/step-world! w 0) (inc k)))))))))

(deftest things-actually-move-and-burn
  (let [init (sand/initial-state 160 120)
        w (sand/run-frames (sand/make-world 3 160 120 init 0) 400 sand/EMIT)
        c (sand/counts (sand/snapshot w))]
    (is (not= (vec init) (vec (sand/snapshot w))))
    (is (pos? (:fire c)))
    (is (pos? (:smoke c)))
    (is (< (:wood c) (:wood (sand/counts init))))))
