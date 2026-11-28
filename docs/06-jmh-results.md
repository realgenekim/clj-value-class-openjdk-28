# JMH results: x86 (AMD EPYC Genoa) and Apple M2

*Run 2026-10-14/15. These are the numbers to quote. Hand-timed numbers in `03-experiments.md` are
exploratory and are superseded where the two disagree.*

## Method

- **Harness:** JMH 1.37 (`bench/`, plain Java JMH calling Clojure through
  `clojure.java.api.Clojure`).
- **Settings:** 5 forks, warmup 5×2 s, measurement 10×2 s, `avgt`, `-prof gc`. The error is the
  99.9% CI half-width.
- **Compiler comparisons** (identity code only): warmup 15×2 s for every JIT alike, because
  Graal needs ~9 s to reach steady state.
- **Fork flags:** `-Xms2g -Xmx2g -Dclojure.compiler.direct-linking=true`, plus
  `--enable-preview` where needed. Each benchmark refuses to run if its preview flag doesn't match.
- **JDK 28:** `28-ea+19-1485`, the same build on both machines.
- **Graal:** GraalVM CE 25.4.4.1.1 on both machines. Oracle GraalVM 25.4.4.1.1 on the M2; Oracle
  GraalVM **25.0.4+7** on x86 (the matching Linux build wasn't downloadable, so the Oracle columns
  are not like-for-like across machines).
- **C2 baseline for the compiler comparison:** the *same* GraalVM CE build with
  `-XX:-UseJVMCICompiler`, so only the JIT differs.
- **Hosts:**

| | x86 | M2 |
|---|---|---|
| machine | Hetzner VM (Anvil), 16 vCPU | 2022 MacBook Air, 16 GB, fanless |
| OS | Ubuntu 26.04, Linux 7.0 | macOS, on AC power |
| noise during run | CPU steal 0% in all 233 samples, load median 3.4 / 16 | no thermal or performance warnings recorded |

- **Raw files:** `results/jmh/anvil/` and `results/jmh/devmba/`, each with JSON, log, `.md`
  summary, `.meta.txt`, and a noise log.
- **Reproduce:** `bench/run-all.sh`, or `bench/run-jmh.sh full` (see `bench/README.md`).
- **Incident:** on the M2, a duplicate launch killed the original C2-baseline stage. That stage
  was rerun alone. All other stages finished `exit 0` before the duplicate started.

## Key: the app's modes ↔ the benchmarks

The black-hole app (`./run28 -M:valhalla -m valhalla.viz`) has six modes, keys **1–6**. The JMH
benchmark `E9Sim` runs exactly one app frame per operation (150k particles, 8 substeps, drag
0.15, **1 thread**), so its time maps straight onto the app's "sim-only fps" readout at 1 thread:
**fps = 1000 / ms**.

| key | app mode | what it is | x86 ms/frame | x86 **sim fps** | x86 **× vs 1** | M2 ms/frame | M2 **sim fps** | M2 **× vs 1** | allocation per frame |
|---|---|---|---|---|---|---|---|---|---|
| **1** | identity | sweep; `deftype` vector objects for the math | 6.785 | **147** | 1.00× | 4.820 | **207** | 1.00× | ~0 (escape analysis removes them) |
| **2** | value | sweep; same code with `defvalue` vectors | 6.850 | **146** | 0.99× | 4.820 | **207** | 1.00× | ~0 |
| **3** | arrays | sweep; hand-written `double[]` math, no objects | 6.290 | **159** | 1.08× | 4.769 | **210** | 1.01× | ~0 |
| **4** | naive | particles stored as value objects in `Object[]` | 9.943 | **101** | 0.68× | 12.891 | **78** | 0.37× | 96 MB |
| **5** | id-carry | each particle's vectors carried through all 8 substeps, `deftype` | 19.895 | **50** | 0.34× | 22.728 | **44** | 0.21× | 97 MB |
| **6** | val-carry | same as 5 with `defvalue` | 17.315 | **58** | 0.39× | 11.565 | **86** | 0.42× | 11 MB |

**× vs 1** = speed relative to mode 1 identity (above 1 is faster). Key pairs: **6 vs 5** (value vs identity, carried) = **1.15× x86, 1.97× M2**; **2 vs 1** = 0.99× / 1.00×; **3 vs 4** (layout) = 1.58× / 2.70×.

Same identity modes on a different JIT (GraalVM CE, JDK 25):

| key | app mode | x86 sim fps | x86 **× vs C2** | M2 sim fps | M2 **× vs C2** |
|---|---|---|---|---|---|
| **1** | identity | 149 | 1.01× | 226 | 1.09× |
| **3** | arrays | 159 | 1.00× | 242 | 1.15× |
| **5** | id-carry | 58 | 1.16× | 92 | 2.09× |

**× vs C2** = Graal CE speed relative to the same mode on JDK 28 C2. Graal's **5 id-carry** matches or beats C2's **6 val-carry** (58 fps x86, 86 fps M2) using plain identity objects.

**Not in the app:** the rest of this doc also uses three micro-benchmarks.
- **E3 accumulator:** one Vec3 summed through a `loop`.
- **E6 PixelCsum:** David Simms' slide, a sum over 10M one-int pixels.
- **E7 boxed:** ordinary Clojure seq and map code, with and without `--enable-preview`.

## 1. Value classes vs identity classes (JDK 28 EA, C2)

| benchmark | x86 identity | x86 value | x86 ratio | M2 identity | M2 value | M2 ratio |
|---|---|---|---|---|---|---|
| E3 Vec3 accumulator (ns/iter) | 3.490 ± 0.007 | **0.935 ± 0.001** | **3.73×** | 3.711 ± 0.003 | **1.145 ± 0.001** | **3.24×** |
| ↳ allocation (B/iter) | 32 | 0 | | 32 | 0 | |
| E6 PixelCsum, **Java** (ms) | 6.163 ± 0.066 | **3.140 ± 0.028** | **1.96×** | 6.467 ± 0.004 | 5.965 ± 0.003 | 1.08× |
| E6 PixelCsum, **Clojure** (ms) | 5.223 ± 0.054 | 5.665 ± 0.038 | 0.92× | 4.582 ± 0.013 | 5.150 ± 0.002 | 0.89× |
| **app 1 identity vs 2 value** (ms/frame) | 6.785 ± 0.036 | 6.850 ± 0.045 | 0.99× | 4.820 ± 0.005 | 4.820 ± 0.004 | 1.00× |
| **app 5 id-carry vs 6 val-carry** (ms/frame) | 19.895 ± 0.164 | 17.315 ± 0.028 | 1.15× | 22.728 ± 0.016 | **11.565 ± 0.056** | **1.97×** |
| ↳ allocation (MB/frame) | 97.2 | 10.8 | | 97.2 | 10.8 | |
| **app 4 naive vs 3 arrays** (ms/frame) | 9.943 / 6.290 | | 1.58× slower | 12.891 / 4.769 | | 2.70× slower |

What this table says:
- **Loop-carried values are Valhalla's clear win:** 3.2–3.7× on the accumulator, with allocation
  gone.
- **Flattening pays off much more on x86.** Java PixelCsum is 1.96× faster there vs 1.08× on the
  M2. Simms reported +40% on his cloud box.
- **Clojure doesn't get the flattening win on either platform by default** (0.89–0.92×), so it
  isn't an Apple Silicon effect. **Solved in §5:** the cause is Clojure's overflow-checked `+`/`inc`,
  not `aget`. With `*unchecked-math*` Clojure gets 1.67×.
- **Sweeps tie exactly.** Escape analysis already removes the non-escaping identity temporaries.
- The carry-loop gap depends on the platform: 1.97× on the M2, 1.15× on x86.

## 2. Is it Valhalla, or just a weak escape analysis? C2 vs Graal on identity code

Identity-only benchmarks (no value classes) on JDK 25.0.4-based GraalVM builds, with the JDK 28
value class shown for reference:

| benchmark | C2 (same CE build) | **Graal CE** | Oracle Graal | JDK 28 C2 **value class** |
|---|---|---|---|---|
| **x86** E3 accumulator (ns) | 3.513 ± 0.014, 40 B | **0.980 ± 0.001, 0 B** | 0.932 ± 0.001, 0 B | 0.935, 0 B |
| **x86** app **5 id-carry** (ms) | 20.776 ± 0.168, 119 MB | **17.171 ± 0.012, 60 B** | 19.575 ± 0.872, 65 MB | 17.315, 10.8 MB |
| x86 app **1 identity** (ms) | 6.806 | 6.729 | 6.730 | 6.850 |
| **M2** E3 accumulator (ns) | 3.895 ± 0.003, 40 B | **1.144 ± 0.001, 0 B** | 1.144 ± 0.001, 0 B | 1.145, 0 B |
| **M2** app **5 id-carry** (ms) | 23.905 ± 0.015, 119 MB | **10.864 ± 0.013, 804 B** | 22.091 ± 0.028, 108 MB | 11.565, 10.8 MB |
| M2 app **1 identity** (ms) | 4.710 | 4.416 | 4.367 | 4.820 |

What this table says:
- **Graal's partial escape analysis gets Valhalla's result with ordinary identity objects.** On
  the accumulator it ties the value class on both platforms.
- On the sim's carry loop, **Graal CE removes essentially all allocation (60 B and 804 B per
  frame, vs 119 MB on C2)** and matches or beats the JDK 28 value class. On the M2 it beats it:
  10.86 vs 11.57 ms, and the value version still allocates 10.8 MB.
- **Oracle GraalVM is inconsistent on the carry loop, not incapable.** Per-fork raw data
  (spotted by Astra, verified):
  - **x86: 2 of 5 forks removed *all* allocation** (0 MB, 17.44 ms); the other 3 removed none
    (108 MB, ~21 ms). The reported 65 MB average describes no actual fork.
  - **M2: 0 of 5 forks succeeded** (108 MB each).
  - CE succeeded in every fork on both machines.

  This points to a compilation outcome that depends on profiles or timing (inlining, phase
  order, graph size), not a missing capability. **Lesson: report per-fork results whenever the
  CI is wide.**
- **Which distribution to use:** GraalVM CE 25.4.x was the only one that scalarized reliably
  (all forks, both machines). See the guidance table in
  [`05-when-to-use-value-classes.md`](05-when-to-use-value-classes.md#which-jit--graalvm-distribution-to-use-measured).
- So, for these shapes, **much of "value classes are 2–4× faster" is "HotSpot C2's escape analysis
  gives up on loop-carried objects."**
- Valhalla's distinct contributions are elsewhere:
  1. a semantic guarantee, so every JIT may scalarize without a heroic analysis;
  2. flattening, which Graal can't do for identity objects (Java PixelCsum, 1.96× on x86);
  3. C2 being the default JIT almost everyone runs.

## 3. `--enable-preview` on boxed-math Clojure (`Long`/`Double` become value classes)

| workload | x86 no-preview → preview (ms) | ratio | M2 no-preview → preview (ms) | ratio | allocation change |
|---|---|---|---|---|---|
| boxed `loop` accumulator | 1.013 → 1.019 | 1.01× | 4.002 → 3.975 | 0.99× | none |
| `reduce` with double accumulator | 2.944 → 2.926 | 0.99× | 2.703 → 2.695 | 1.00× | **−22% / −24%** |
| `reduce + (map inc range)` | 9.266 → 10.233 | 1.10× slower | 9.129 → 10.058 | 1.10× slower | none |
| `frequencies` | 54.87 → 63.57 | **1.16× slower** | 52.81 → 49.15 | 0.93× (faster) | none |
| `transduce` | 2.608 → 2.673 (±0.6) | ~1.0× | 4.420 → 5.122 | 1.16× slower | ~none |

What this table says:
- **There's no consistent win from the flag alone.** Results move ±16% in either direction
  depending on workload and platform.
- **Allocation drops only for the double accumulator** (−22% x86, −24% M2), and even there time
  doesn't improve.
- **Correction:** the hand-timed "2.3× regression on the boxed loop" (E7 in `03`) was a
  measurement artifact. Under JMH it's 1.00×.

## 4. Platform notes

- **Both:** a value class in a pointer array (naive) is clearly worse than primitive arrays: 1.58×
  slower on x86, 2.70× on the M2. Layout still matters most.
- **Graal sweeps are ~6–9% faster than C2 on the M2**, and equal on x86.
- Identity code runs identically with and without `--enable-preview` on JDK 28 (E3: 3.490 vs
  3.489 ns), so the preview flag itself costs nothing.

## Claims we can make publicly, with these numbers

1. Clojure can emit real JEP 401 value classes today (`defvalue`, ~100 lines, `java.lang.classfile`).
2. On JDK 28 EA with C2, value classes remove loop-carried allocation: **3.2–3.7×** on a vector
   accumulator, on both x86 and Apple Silicon.
3. **A better JIT gets the same result without Valhalla:** Graal CE scalarizes the identity
   version just as well. Valhalla makes it a guarantee, and makes it available on C2.
4. Flattening helps tiny values in arrays (**1.96× on x86** from Java). **Clojure gets 1.67× with
   `*unchecked-math*`**, but only 1.17× by default: overflow-checked `+`/`inc` become the
   bottleneck once memory is flat (§5).
5. `--enable-preview` alone gives idiomatic boxed Clojure no consistent speedup.

## 5. Why Clojure missed the flattening win: overflow-checked arithmetic (mostly explained)

Probes on Anvil x86, JMH 5 forks, all over the same flat value array (`E6AgetProbe`,
`E6LoopShape`).

**Step 1: `RT.aget` is not the cause.** Reading the array via `aget` (the shared
`RT.aget(Object[], int)`) or via typed Java getters made no difference: 5.651–5.662 ms.

**Step 2: the loop shape is the cause:**

| variant | value array (ms) | identity array (ms) | flattening win |
|---|---|---|---|
| Java, `int` index | **3.175 ± 0.028** | 6.227 ± 0.063 | **1.96×** |
| Java, `long` index + `(int)` cast | 3.482 ± 0.023 | | |
| Java, `long` index + `addExact`/`incrementExact` (Clojure's semantics) | 5.832 ± 0.024 | | |
| Clojure, default (checked `+`/`inc`) | 5.662 ± 0.025 | 6.615 ± 0.084 | 1.17× |
| **Clojure, `(set! *unchecked-math* true)`** | **3.776 ± 0.039** | 6.325 ± 0.082 | **1.67×** |

- **Overflow checks are the main cost.** Adding them to Java (1.84× slower) reproduces Clojure's
  default almost exactly.
  - Clojure's `+` and `inc` on longs check for overflow by default. The check is a branch inside
    the reduction, and it stops C2 from optimizing the loop as aggressively.
  - Turning them off recovers 1.50×.
- **The `long` loop counter is minor:** about 10% (Java int vs long index). Clojure loop locals
  can't be `int`, so this part is unavoidable today. The remaining ~8% gap is unexplained.
- **The checks only matter once memory stops being the bottleneck.** On the identity array (a
  pointer chase) checked vs unchecked barely differ (6.62 vs 6.33). On the flattened array they
  dominate. So **Valhalla's flattening exposes Clojure's checked arithmetic as the new
  bottleneck.**
- **Caveats (from Astra's review):**
  - The probes use Java-defined pixel classes, while the original `E6PixelCsumClj` uses Clojure
    `deftype`/`defvalue` classes. The original Clojure identity loop (5.223 ms) was **27% faster**
    than the probe's identity loop (6.615 ms), which is still unexplained.
  - The "1.17× checked" ratio compares across two probes (`E6LoopShape` has no checked identity
    benchmark).
  - Java int vs long index also changes the mask expression (int vs long `&`), so the "~10% long
    counter" figure mixes two changes.
- **User-level fix today:** `(set! *unchecked-math* true)` (or `unchecked-add`/`unchecked-inc`)
  in hot numeric namespaces over value arrays. Caveat: overflow then wraps silently.

## Open

- ~~Test the `RT.aget` hypothesis.~~ **Refuted** (Anvil x86, JMH 5 forks, `E6AgetProbe`, same
  flat `PPixel[]` array). The array-read method makes no difference:
  - Clojure via `aget`: 5.656 ± 0.024 ms
  - Clojure via typed Java getter returning `PPixel`: 5.662 ± 0.030 ms
  - Clojure via typed getter returning the `int`: 5.651 ± 0.028 ms

  The gap is in the loop itself: **Java's loop runs 3.155 ± 0.034 ms over the same array**. Here
  Clojure's value loop *is* 1.17× faster than its identity loop (6.615 ms). Next hypothesis:
  Clojure's `long` loop counter (with an `l2i` on every array index) and long arithmetic keep
  C2 from treating it as an int counted loop, so no unroll or vectorize. Test it in Java with a
  `long` index.
- Why does Oracle GraalVM miss the carry loop that CE scalarizes?
- Why does value-carry still allocate ~72 B per particle per frame? **Astra's accounting
  identity fits all four cases** (150k particles, 8 substeps): identity = 150k × (18 × object + 72 B)
  with 18 = 2 initial + 2 carried vectors per substep, which gives 97.2 MB (32 B objects, JDK 28)
  and 118.8 MB (40 B, JDK 25). Value = 150k × 72 B = 10.8 MB. So the 72 B is likely **per-particle
  Clojure overhead (e.g. the nested loop's result path), not unscalarized vectors.** Test: sweep
  substeps 1/2/4/8/16. Value allocation should stay flat at 72 B.
- Rerun Oracle GraalVM 25.4.4 on x86 for a like-for-like comparison.
