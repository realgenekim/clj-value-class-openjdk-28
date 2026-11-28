(ns valhalla.boxed
  "Ordinary boxed-math Clojure, run on the same JDK 28 EA with and without
  --enable-preview. Under preview, Long/Double/Integer are value classes."
  (:import (java.lang.management ManagementFactory)))

(def ^:const N 1000000)
(def xs (vec (range N)))
(def ds (mapv #(* 1.5 %) (range N)))

(def workloads
  [["reduce + (map inc range)"   #(reduce + (map inc (range N)))]
   ["transduce map inc +"        #(transduce (map inc) + (range N))]
   ["reduce double acc (fn)"     #(reduce (fn [acc x] (+ acc (* 1.5 x))) 0.0 xs)]
   ["apply + (map * ds ds)"      #(apply + (map * ds ds))]
   ["frequencies mod 1000"       #(count (frequencies (map (fn [i] (mod i 1000)) xs)))]
   ["update map fnil + (100 keys)" #(count (reduce (fn [m i] (update m (mod i 100) (fnil + 0.0) 1.5)) {} xs))]
   ["sort-by - (boxed compare)"  #(first (sort-by - (take 200000 xs)))]
   ["boxed loop acc (Object)"    #(loop [i 0 acc (Long/valueOf 0)]
                                    (if (< i N) (recur (inc i) (+ ^Object acc i)) acc))]])

(defn- alloc ^long []
  (.getCurrentThreadAllocatedBytes
   ^com.sun.management.ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn- median [xs] (nth (sort xs) (quot (count xs) 2)))

(defn -main [& _]
  (let [preview? (boolean (some #{"--enable-preview"}
                                (.getInputArguments (ManagementFactory/getRuntimeMXBean))))]
    (println (str "java " (System/getProperty "java.version")
                  " | --enable-preview " preview? " | Long value class? " (.isValue Long)))
    (doseq [[label f] workloads]
      (dotimes [_ 15] (f))
      (let [runs (for [_ (range 15)]
                   (let [a (alloc) t (System/nanoTime) _ (f)]
                     [(/ (- (System/nanoTime) t) 1e6) (/ (- (alloc) a) 1e6)]))
            runs (doall runs)]
        (println (format "%-30s %8.2f ms  %8.1f MB"
                         label (median (map first runs)) (median (map second runs))))))
    (shutdown-agents)))
