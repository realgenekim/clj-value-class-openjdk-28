# Code reflection with an `if`: the full result

**Yes: on a black-hole step with a horizon `if`, Clojure compiling a plain `@Reflect` Java method into `DoubleVector` masks and `.blend` runs 3.9x–6.5x faster than the simple plain Java loop and 2.3x–2.4x faster than the best hand-fissioned ordinary Java loop (`fiss1024`), while trailing hand-written Java vectors by 15%–17%, with bit-identical output on every particle.**

`src/HorizonStep.java` (`stepOne`, `@Reflect`, no vectors) marks particles inside the softened horizon (`d2 < 0.0004`) in `hits[]` and leaves them in place; unlike `valhalla.blackhole/step-arr!`, it does not respawn fallen particles. `reflect_vec.clj` reads constants structurally (`CoreOp$ConstantOp.value`), handles arbitrary tails (`indexInRange`), compiles `if` to `VectorMask` + `.blend`, and refuses unsupported ops/`if`s, array loads after stores, and aliased array parameters at run time.

## One Race (`n = 200,000`, 1 core, 8-wide `DoubleVector` AVX-512)

Median of 101 steps after 400 warm-up steps; 3 fresh JVMs per variant in rotated order (`babylon-jdk` 28-testing; host `loadavg` 2.78–4.20 1m / 2.85–3.30 5m; full log in `race-raw.txt`). Cells show 3-lap median in ms (`min–max` across the 3 laps).

| Variant | Few fallen (0.1%) | Half fallen (49.9%) | Many fallen (95.0%) | vs `clojure-reflect` |
| --- | ---: | ---: | ---: | ---: |
| Simple plain Java (`HorizonStep.runPlain`) | **0.829** (0.823–0.830) | **1.253** (1.239–1.323) | **1.374** (1.369–1.387) | 3.9x / 6.0x / 6.5x slower |
| Simple plain Java (`-XX:-UseSuperWord`) | **0.827** (0.815–0.830) | **1.238** (1.230–1.270) | **1.387** (1.378–1.393) | ~same as default |
| Best plain Java (`PlainFiss.run` / `fiss1024`) | **0.502** (0.474–0.517) | **0.484** (0.472–0.522) | **0.475** (0.472–0.489) | 2.4x / 2.3x / 2.3x slower |
| Best plain Java (`fiss1024`, `-XX:-UseSuperWord`) | **2.000** (1.995–2.023) | **1.975** (1.962–1.982) | **1.970** (1.969–1.972) | 4.0x–4.2x slower than `fiss1024` |
| Clojure code reflection (`reflect_vec.clj`) | **0.211** (0.209–0.213) | **0.209** (0.209–0.210) | **0.210** (0.206–0.211) | **baseline (1.0x)** |
| Hand-written Java vectors (`HandVec.run`) | **0.181** (0.180–0.183) | **0.182** (0.178–0.184) | **0.182** (0.181–0.183) | 15%–17% faster |

**Did Java auto-vectorize plain Java?** Not the simple `if` loop (`0.829/1.253/1.374 ms` vs `0.827/1.238/1.387 ms` with `-XX:-UseSuperWord`), **but yes** for the hand-rewritten branchless `fiss1024` loop: SuperWord cuts `fiss1024` from **1.97–2.00 ms** down to **0.47–0.50 ms** (4.0x–4.2x; timing check, assembly not inspected). `fiss1024` still trails `clojure-reflect` by 2.3x–2.4x and allocates 24.6 KB/step for tile buffers vs 88 B/step (`clojure-reflect`) and 8 B/step (`hand-vec`).

**Verification:** 0 raw-bit differences (`Double/doubleToRawLongBits`) against `HorizonStep.runPlain` before timing and after 501 steps in every race JVM; tested tails `n = 0, 1, 7, 8, 9, 200,003` (`Step.pull` and `HorizonStep`), extreme IEEE-754 inputs (`0.0`, `-0.0`, `NaN`, NaN payload, `±Inf`, subnormals, `hits=NaN`, and horizon-edge particles in the final partial vector `[16..18]` of `n = 19`), 9 compile-time refusals (`BadIfs.java`, including both array-load-after-store shapes), runtime refusal on aliased array parameters, and both 1-bit and wrong-side-of-`if` planted faults caught.

## What This Does Not Show

- **Single core on one x86-64 AVX-512 host only:** ARM/Apple Silicon, multicore scaling, GPU, and rendering are unmeasured.
- **No respawns:** `valhalla.blackhole/step-arr!` respawns fallen particles; this step marks and freezes them.
- **Branch mix sensitivity in `many`:** half of fallen particles sit at `d2 < 0.0004` at random indices, causing heavy branch misprediction on the first `if` in `HorizonStep.runPlain`; sorted or already-marked-only data would let the simple loop skip `sqrt` faster.
- **Shared host, not JMH:** run under light background load (`loadavg` 2.8–4.2) with `System.nanoTime`; `fiss1024` also showed wider lap spread (`0.472–0.522 ms`) and occasional GC pauses (`max ~9–10 ms`).

## How to Run

```bash
# Both environment variables are required (no default machine paths)
BABYLON_JDK=/path/to/babylon-jdk BLACKHOLE_REPO=/path/to/valhalla-blackhole bash run_race.sh verify
BABYLON_JDK=/path/to/babylon-jdk BLACKHOLE_REPO=/path/to/valhalla-blackhole bash run_race.sh race
```
