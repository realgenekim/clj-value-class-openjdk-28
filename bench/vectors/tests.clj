  (require (quote valhalla.blackhole-test) (quote valhalla.viz-simd-test))
  (let [r (clojure.test/run-tests (quote valhalla.blackhole-test) (quote valhalla.viz-simd-test))]
    (System/exit (if (clojure.test/successful? r) 0 1)))