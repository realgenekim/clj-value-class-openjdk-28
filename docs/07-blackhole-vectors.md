# CPU vectors in the black hole

## Before changing the math

The fastest of the five original loops took 0.802 ms to move 200,000 particles one step. The two hybrids also kept memory use low. Storing each position and velocity as an object cost 12.8–16 MB every step.

| Clojure mode | Median ms/step | Range across three runs | Bytes allocated/step |
|---|---:|---:|---:|
| identity | 1.416 | 1.398–1.451 | 12,800,402 |
| value | 1.476 | 1.451–1.543 | 16,000,013 |
| hybrid-identity | 0.868 | 0.868–0.878 | 13 |
| hybrid-value | 0.877 | 0.871–0.881 | 13 |
| arrays | 0.802 | 0.802–0.810 | 13 |

Neon ran the original `blackhole/bench` at `8a25800` on a Ryzen 9 7950X3D, Linux, OpenJDK 28 EA+29, Clojure 1.12.1. Each of three fresh JVMs ran the modes in table order, with 300 warmup steps and 500 measured steps per mode at dt = 0.0002. Bytes are medians from the current thread. The counter includes the harness sampling GC time, so 13 bytes per step is effectively the measurement floor. No particle crossed the horizon in the timed steps. These are local timings. Use JMH for a publishable result.

## How we checked the answer

Eight lanes update eight particles at once here. A mask excludes positions past the end. When several particles fall in together, each new orbit depends on how many particles have already fallen in. We visit the set bits in increasing order and replace all six coordinates of each hit.

The test compares every raw bit in all six arrays and the count eaten after each step. It covers empty arrays, every tail length, a 2,000-step run with 259 particles, and forced simultaneous hits every 17 steps. Changing 31 to 30 in the vector respawn seed in a separate copy failed at two particles, step zero, x coordinate. The real code passed with the default vector width and with AVX limited to versions 2 and 1.

[Raw baseline rows](../results/blackhole/before.edn) are in execution order, five modes per JVM. To reproduce the comparison, set `J28` to the root of your Java 28 installation if it differs from the SDKMAN default. Run the following in a fresh process for each repetition.

```sh
./run28 -M:valhalla -e '
  (require (quote [valhalla.blackhole :as bh]))
  (doseq [kind [:identity :value :hybrid-identity :hybrid-value :arrays :simd]]
    (let [r (bh/bench kind 200000 500)]
      (prn (assoc r :alloc-bytes-per-step (* 1e6 (:alloc-MB-per-step r))))))'
```

Run the correctness checks with the same JDK.

```sh
./run28 -M:valhalla:test -e '
  (require (quote valhalla.blackhole-test))
  (let [r (clojure.test/run-tests (quote valhalla.blackhole-test))]
    (System/exit (if (clojure.test/successful? r) 0 1)))'
```
