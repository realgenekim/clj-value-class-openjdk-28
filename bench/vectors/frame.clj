(require '[valhalla.viz :as viz])
(import 'java.util.SplittableRandom)
(let [size (long viz/SIZE) n 200000
      cam (double-array [(/ size 2.0 1.15) (/ size 2.0) (/ size 2.0) (Math/cos viz/TILT) (Math/sin viz/TILT)])
      dt (var-get #'viz/draw-hole!)]
  (doseq [[mode thr] [[(parse-long (System/getenv "MODE")) (parse-long (System/getenv "THREADS"))]]]
    (let [a (viz/init-arrs! (viz/make-arrs n) (SplittableRandom. 42)) r (viz/chunk-rngs (SplittableRandom. 42))
          pool (when (> thr 1) (viz/pool thr)) pix (int-array (* size size))
          run (fn [k] (loop [i 0 s 0 d 0] (if (< i k)
                 (let [t0 (System/nanoTime) _ (viz/step! mode a nil 0.15 8 r pool) t1 (System/nanoTime)]
                   (viz/fade! pix) (viz/plot! pix a cam) (dt pix cam)
                   (recur (inc i) (+ s (- t1 t0)) (+ d (- (System/nanoTime) t1)))) [(/ s 1e6 k) (/ d 1e6 k)])))]
      (run 150)
      (let [[s d] (run 300)]
        (println (format "mode %d threads %2d  math %.2f ms  drawing %.2f ms  whole %.0f fps" mode thr s d (/ 1000.0 (+ s d))))))))
(shutdown-agents)
