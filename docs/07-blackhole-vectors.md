# CPU vectors in the black hole

Run `./run28 -M:valhalla -m valhalla.viz`. Press **3** for scalar arrays and **7** for SIMD. **P** toggles the worker pool. Use **[** and **]** to adjust the worker count. Mode 7 stays in double precision so switching modes keeps the same particle state.

**On this Ryzen, SIMD moved 200,000 particles 4.8× faster in double precision.** The original array loop took 0.802 ms per step. In the new build the same loop took 0.793 ms and SIMD took 0.164 ms. On the live physics workload, 16 workers gave the shortest measured SIMD frame. All runs used the CPU.

**The Mac was not measured.** The 4.8× result belongs to this Ryzen 9 7950X3D. Its 512-bit AVX-512 vectors hold eight doubles. A 128-bit NEON vector on Apple Silicon holds two, and the CPU handles masks differently. Measure the same two loops on the Mac before predicting a speedup there.

[How Clojure could reach a GPU](08-clojure-gpu.md) covers a separate experiment.

## After adding vectors

| Clojure mode | Median ms/step | Range across three runs | Bytes allocated/step |
|---|---:|---:|---:|
| arrays | 0.793 | 0.790–0.801 | 317 |
| simd, 64-bit | 0.164 | 0.162–0.165 | 29 |
| simd32, 32-bit | 0.073 | 0.073–0.075 | 29 |

Neon ran these three modes in table order in each of three fresh JVMs at `dea7415`. The 4.8× ratio compares the first two medians in this table. The 32-bit version ran 10.9× faster than double arrays but changes the orbits. [Raw runs, alternate loops and thread sweep](../results/blackhole/after.txt)

Read small byte counts cautiously. The harness samples GC after starting its allocation counter. Arrays ran first here and last in the original run. A second probe without that GC sample measured 1.8 B/step for arrays and 17.5 B/step for either vector loop. The discrepancy means the 317 vs 29 figures cannot establish an allocation saving. No collections occurred in the three-mode comparison.

## Before changing the math

The fastest of the five original loops took 0.802 ms to move 200,000 particles one step. The two hybrids also kept memory use low. Storing each position and velocity as an object cost 12.8–16 MB every step.

| Clojure mode | Median ms/step | Range across three runs | Bytes allocated/step |
|---|---:|---:|---:|
| identity | 1.416 | 1.398–1.451 | 12,800,402 |
| value | 1.476 | 1.451–1.543 | 16,000,013 |
| hybrid-identity | 0.868 | 0.868–0.878 | 13 |
| hybrid-value | 0.877 | 0.871–0.881 | 13 |
| arrays | 0.802 | 0.802–0.810 | 13 |

Neon ran the original `blackhole/bench` at `8a25800` on a Ryzen 9 7950X3D, Linux, OpenJDK 28 EA+29, Clojure 1.12.1. Each of three fresh JVMs ran the modes in table order, with 300 warmup steps and 500 measured steps per mode at dt = 0.0002. Bytes are medians from the current thread. The counter includes the harness sampling GC time, and the first mode also pays for initial setup. No particle crossed the horizon in the timed steps. These are local timings. Use JMH for a publishable result.

## How we checked the answer

Eight lanes update eight particles at once here. A mask excludes positions past the end. When several particles fall in together, each new orbit depends on how many particles have already fallen in. We visit the set bits in increasing order and replace all six coordinates of each hit.

The test compares every raw bit in all six arrays and the count eaten after each step. It covers empty arrays, every tail length, a 2,000-step run with 259 particles, and forced simultaneous hits every 17 steps. Changing 31 to 30 in the vector respawn seed in a separate copy failed at two particles, step zero, x coordinate. A separate 600-step test sent twelve particles across the horizon from outside it, with identical states after every step. The real code passed with the default vector width and with AVX limited to versions 2 and 1.

[Raw baseline rows](../results/blackhole/before.edn) are in execution order, five modes per JVM. To reproduce the comparison, set `J28` to the root of your Java 28 installation if it differs from the SDKMAN default. For the after table, run the following in a fresh process for each repetition. For the before table use the original five modes in table order on the original revision.

```sh
./run28 -M:valhalla -e '
  (require (quote [valhalla.blackhole :as bh]))
  (doseq [kind [:arrays :simd :simd32]]
    (let [r (bh/bench kind 200000 500)]
      (prn (assoc r :alloc-bytes-per-step (* 1e6 (:alloc-MB-per-step r))))))'
```

## What can go wrong

- Counting hits alone missed a wrong orbit. In a separate fault probe, Neon reused the first hit’s seed count for a second particle. Both runs reported two hits, but a position component differed by 0.569.
- Ignoring the last partial vector passed the exact-width test. Counting inactive lanes produced five phantom hits in an eight-lane vector with three particles.
- Fusing a multiply and add changed a position by 5.55 × 10⁻¹⁷ within 200 steps in Neon's probe. Separate multiply and add preserve the scalar rounding order.
- In isolated probes, reflection and a species stored in a Clojure Var caused allocation. The shared macro emits direct calls using the JDK static field for each precision. These probes are separate from the benchmark.
- Separating full vectors from the tail gave no clear gain on AVX-512 in a single probe (0.169 vs 0.163 ms for masked doubles). With the JVM capped at AVX2, the separate loop was slightly faster (0.223 vs 0.239 ms). We kept one masked loop. This result says nothing about speed on a Mac.

## Precision and threads

`./run28 -M:valhalla -m valhalla.blackhole 200000 500 simd32` opts into 32-bit storage and arithmetic. Its separate scalar test rounds after every operation. Over 2,000 steps with 259 ordinary orbits and no hits, the largest absolute difference from double precision across the six components grew from 5.96 × 10⁻⁸ at initialization to 1.20 × 10⁻⁵. This example gives no bound on future drift or on which particles cross the horizon.

The live window uses drag, tests radius **before** softening and draws a new orbit from a per-chunk random stream. It runs eight substeps by default. Its frame times are a different workload from the one-step table. In headless checks, mode 7 matched mode 3 on 1, 2 and 32 threads, including the next random draw in every chunk. We checked switching, reset and the controls with offscreen rendering.

### Live physics, milliseconds per simulated frame

| Workers | 1 | 2 | 4 | 8 | 16 | 32 |
|---|---:|---:|---:|---:|---:|---:|
| 3 · arrays | 7.478 | 3.823 | 1.968 | 1.282 | 0.918 | 0.773 |
| 7 · SIMD | 2.445 | 1.267 | 0.668 | 0.499 | **0.425** | 0.450 |

One headless sweep with 200,000 particles, 32 chunks, seed 42, drag 0.15, 30 warmup and 100 measured frames per setting. It excludes drawing. For this 16-core machine, try 16 workers first. The small gap between 16 and 32 needs more runs to establish a consistent winner.

## Recheck

Run the correctness checks with the same JDK.

```sh
./run28 -M:valhalla:test -e '
  (require (quote valhalla.blackhole-test) (quote valhalla.viz-simd-test))
  (let [r (clojure.test/run-tests (quote valhalla.blackhole-test) (quote valhalla.viz-simd-test))]
    (System/exit (if (clojure.test/successful? r) 0 1)))'
```
