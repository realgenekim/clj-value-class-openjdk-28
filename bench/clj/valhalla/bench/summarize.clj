(ns valhalla.bench.summarize
  "Turn a JMH JSON result file into a markdown report.
    clojure -M:jmh -m valhalla.bench.summarize results/jmh/<file>.json
  Reads the sidecar <file>.meta.txt (written by bench/run-jmh.sh) for host,
  CPU and OS, prints the report, and writes it next to the JSON as <file>.md."
  (:require [clojure.data.json :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- num* [x]
  (cond (number? x) (double x)
        (string? x) (try (Double/parseDouble x) (catch Exception _ Double/NaN))
        :else Double/NaN))

(defn- fmt [^double x]
  (cond (Double/isNaN x) "n/a"
        (zero? x) "0"
        (>= (Math/abs x) 100) (format "%.1f" x)
        (>= (Math/abs x) 1) (format "%.3f" x)
        (>= (Math/abs x) 0.001) (format "%.4f" x)
        :else (format "%.2e" x)))

(defn- short-name [b] (str/replace b #"^valhalla\.jmh\." ""))

(defn- params-str [ps]
  (str/join " " (for [[k v] (sort-by key ps) :when (not= (name k) "particles")] (str (name k) "=" v))))

(defn- row [r]
  (let [pm    (get r "primaryMetric")
        alloc (get-in r ["secondaryMetrics" "gc.alloc.rate.norm"])
        args  (get r "jvmArgs")]
    {:bench  (short-name (get r "benchmark"))
     :params (params-str (get r "params"))
     :mode   (get r "mode")
     :fork   (if (some #{"--enable-preview"} args) "preview" "no-preview")
     :forks  (get r "forks")
     :score  (num* (get pm "score"))
     :err    (num* (get pm "scoreError"))
     :unit   (get pm "scoreUnit")
     :alloc  (if alloc (num* (get alloc "score")) Double/NaN)
     :jvm    (select-keys r ["jdkVersion" "vmName" "vmVersion" "jvm"])
     :args   args
     :cfg    (select-keys r ["forks" "warmupIterations" "warmupTime"
                             "measurementIterations" "measurementTime" "jmhVersion"])}))

(defn- key-of [{:keys [bench params]}] (str/trim (str bench " " params)))

;; [label numerator denominator]: ratio = numerator time / denominator time,
;; so > 1 means the denominator is faster.
(def ^:private pairs
  [["E3 accumulator: identity / value"        "E3Accumulator.identity" "E3Accumulator.value"]
   ["E6 PixelCsum Clojure: identity / value"  "E6PixelCsumClj.identity" "E6PixelCsumClj.value"]
   ["E6 PixelCsum Java: identity / value"     "E6PixelCsumJava.identity" "E6PixelCsumJava.value"]
   ["E9 sweep: mode 1 identity / mode 2 value" "E9Sim.frame mode=1" "E9Sim.frame mode=2"]
   ["E9 carry: mode 5 id-carry / mode 6 val-carry" "E9Sim.frame mode=5" "E9Sim.frame mode=6"]
   ["E9: mode 4 naive / mode 3 arrays"         "E9Sim.frame mode=4" "E9Sim.frame mode=3"]
   ["E9: mode 6 val-carry / mode 1 sweep"      "E9Sim.frame mode=6" "E9Sim.frame mode=1"]
   ["Identity: mode 5 carry / mode 1 sweep"    "IdentitySim.frame mode=5" "IdentitySim.frame mode=1"]])

(defn- e7-pairs [rows]
  (for [w (sort (distinct (keep #(second (re-find #"workload=(\S+)" (:params %))) rows)))]
    [(str "E7 " w ": preview / no-preview")
     (str "E7BoxedPreview.run workload=" w) (str "E7BoxedNoPreview.run workload=" w)]))

(defn- read-meta [json-path]
  (let [f (io/file (str/replace json-path #"\.json$" ".meta.txt"))]
    (when (.exists f) (str/trim (slurp f)))))

(defn report [json-path]
  (let [rows  (mapv row (json/read-str (slurp json-path)))
        by    (into {} (map (juxt key-of identity)) rows)
        meta* (read-meta json-path)
        jvms  (distinct (map :jvm rows))
        argss (distinct (map (juxt :fork :args) rows))
        cfgs  (distinct (map :cfg rows))
        lines (concat
               [(str "# JMH results: " (.getName (io/file json-path))) ""]
               (when meta* ["## Host" "" "```" meta* "```" ""])
               ["## JVM" ""]
               (for [j jvms] (str "- " (get j "vmName") " " (get j "vmVersion")
                                  " (jdk " (get j "jdkVersion") ") `" (get j "jvm") "`"))
               ["" "## Fork flags" ""]
               (for [[fk a] argss] (str "- " fk ": `" (str/join " " a) "`"))
               ["" "## JMH settings" ""]
               (for [c cfgs] (str "- JMH " (get c "jmhVersion") ": forks " (get c "forks")
                                  ", warmup " (get c "warmupIterations") "x" (get c "warmupTime")
                                  ", measurement " (get c "measurementIterations") "x" (get c "measurementTime")
                                  ", mode avgt, error = 99.9% CI half-width"))
               [""
                "## Results" ""
                "| benchmark | params | fork | mode | score ± 99.9% CI | units | gc.alloc.rate.norm (B/op) |"
                "|---|---|---|---|---|---|---|"]
               (for [r rows]
                 (format "| %s | %s | %s | %s | %s ± %s | %s | %s |"
                         (:bench r) (:params r) (:fork r) (:mode r)
                         (fmt (:score r)) (fmt (:err r)) (:unit r) (fmt (:alloc r))))
               (let [ps (for [[label a b] (concat pairs (e7-pairs rows))
                              :let [ra (by a) rb (by b)]
                              :when (and ra rb)]
                          (format "| %s | %.2fx | %s / %s %s |" label
                                  (/ (:score ra) (:score rb))
                                  (fmt (:score ra)) (fmt (:score rb)) (:unit ra)))]
                 (when (seq ps)
                   (concat ["" "## Ratios (time A / time B; > 1 means B is faster)" ""
                            "| comparison | ratio | A / B |" "|---|---|---|"]
                           ps))))
        md    (str (str/join "\n" lines) "\n")]
    (spit (str/replace json-path #"\.json$" ".md") md)
    md))

(defn -main [& args]
  (when-not (first args)
    (binding [*out* *err*] (println "usage: -m valhalla.bench.summarize <jmh.json>"))
    (System/exit 2))
  (print (report (first args)))
  (flush))
