# Experiment log: how to reproduce every number

> **For quotable numbers, see [`06-jmh-results.md`](06-jmh-results.md)** (JMH, 5 forks, 99.9% CI,
> x86 and M2). The timings below are exploratory, hand-rolled measurements.

Machine: Apple Silicon MacBook, JDK `28-ea+19-1485` (sdkman `28.0.0.0+ea.19-open`),
Clojure 1.12.1. JVM flags (alias `:valhalla`): `--enable-preview
-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`. Raw output: `results/2026-10-14-bench.txt`.

All timings are hand-rolled loops after warm-up, not JMH. Treat differences under ~10% as noise.

## E0. What a value class looks like in bytecode
```sh
cd probe && $J28/bin/javac --release 28 --enable-preview Vec3.java Plain.java
$J28/bin/javap -v -p Vec3.class | grep -E 'version|flags'
```
Result: version 72.65535, class flags 0x0011 (no `ACC_IDENTITY`), fields 0x0812 (`ACC_STRICT_INIT`),
fields assigned before `super()`. See `01-value-classes-in-clojure.md`.

## E1. `defvalue` produces a real value class
`./run28 -M:valhalla -m valhalla.probe`

```
value?          true
printed         #Vec3[1.0 2.0 3.0]
identical? a b  true  <- two separate `new`s, same fields
(= a b)         true
locking a ->    java.lang.IdentityException
```

## E2. Black-hole sim, objects in `Object[]` (first attempt)
`./run28 -M:valhalla -m valhalla.blackhole 200000 1000`

200k particles orbit a point mass at the origin (semi-implicit Euler; respawn inside the
horizon). The `def-sim` macro writes the same Clojure vector math against `deftype IVec3` and
`defvalue Vec3`.

| variant | ms/step (3 fresh JVMs) | alloc/step |
|---|---|---|
| identity `IVec3` in `Object[]` | 1.63 / 1.52 / 1.33 | 12.8 MB (2 × 200k × 32 B) |
| value `Vec3` in `Object[]` | 1.50 / 1.57 / 1.34 | **16.0 MB** (2 × 200k × 40 B) |

**Lesson:** a value class in a pointer array is not faster. Each `aset` stores a heap-buffered
copy.

## E3. Temporaries only (REPL)
A `Vec3` accumulator threaded through `loop`, 10M iterations:

| | bytes/iter | ns/iter |
|---|---|---|
| identity | 32.0 | 2.62 |
| value | **0.00008** | **1.17** |

**Lesson:** this is Valhalla's scalarization win. EA can't scalarize an identity object across
a loop phi, but it can scalarize a value object.

## E4. Do arrays flatten? (REPL, 1M elements, bytes per element)

| array | array B/el | fill B/el |
|---|---|---|
| `Object[]` of identity `IVec3` | 4 | 35 |
| `Object[]` of value `Vec3` | 4 | 44 |
| `Vec3[]` (3 doubles) | 4 | 56 |
| `Box1[]` (1 int) | **8** (inline) | 32* |
| `Pair[]` (2 ints) | 4 | 40 |
| `V2f[]` (2 floats) | 4 | 40 |

\* Filling through an un-inlined lambda (`#(->Box1 %)`) buffers each element before copying it
in. Filling in a plain loop doesn't.

**Lesson:** a value is stored inline only when payload + null marker ≤ 64 bits (the atomic,
tear-free rule).

## E5. Hybrid sim: `double[]` storage, vector-object math
Same command as E2. The `def-hybrid` macro loads each particle into two vector objects, does
the math, and writes the fields back.

| variant | ms/step (3 fresh JVMs) | alloc/step |
|---|---|---|
| hybrid, identity math | 0.70 / 0.91 / 0.67 | 0 |
| hybrid, value math | 0.68 / 0.77 / 0.70 | 0 |
| hand-written `double[]` | 0.89 / 0.67 / 0.69 | 0 |

**Lesson:** ~2× over E2 for both. That's the layout change, not Valhalla. Idiomatic vector code
matches the hand-written arrays.

## E6. David Simms' PixelCsum (Devoxx 2026, ~10:45)
`Pixel` has one `final int argb`; sum `argb & 0xff` over 10M pixels. The slide showed
7.335 → 4.381 ms/op (**+40%**) "on my cloud instance".

Java control: `javac --release 28 --enable-preview -d java/out java/PixelCsum.java && java --enable-preview -Xms2g -Xmx2g -cp java/out PixelCsum`
```
java  identity 7.128 ms  value 6.362 ms  gain +12%
java  identity 7.158 ms  value 6.454 ms  gain +11%
java  identity 6.932 ms  value 6.194 ms  gain +12%   (one outlier round: -12%)
```
Clojure: `./run28 -M:valhalla -m valhalla.pixel`
```
clj   identity 5.743 ms  value 5.810 ms  gain -1%
clj   identity 5.231 ms  value 5.685 ms  gain -8%
clj   identity 5.564 ms  value 5.350 ms  gain +4%
```
**Lesson:** the flattening win shows up in Java (smaller than Simms', on this machine). In
Clojure it doesn't yet, for reasons not yet understood. See the open questions in `02`.

## E7. `--enable-preview` alone on boxed-math Clojure
Under preview, `Long`/`Double`/`Integer` are value classes (`(.isValue Long)` → true, and two
separately boxed `123456789`s are `identical?`). Same JDK 28 EA, same flags except the preview
flag, alternating fresh JVMs:
`./run28 -M:nopreview -m valhalla.boxed` vs `./run28 -M:valhalla -m valhalla.boxed`
(raw: `results/2026-10-14-boxed.txt`; median of 15 after 15 warm-up runs; 1M elements)

| workload | MB alloc, no preview → preview | ms (2 runs): no preview / preview |
|---|---|---|
| `reduce + (map inc range)` | 60 → 60 | 16.9, 13.2 / 12.9, 10.3 |
| `transduce (map inc) +` | 32 → 32 | 5.2, 9.8 / 9.1, 5.0 |
| `reduce` with double accumulator | 16 → 16 | 5.8, 10.8 / 11.0, 3.9 |
| `apply + (map * ds ds)` | 240 → 240 | 50.7, 50.6 / 56.0, 45.9 |
| `frequencies` | 40 → 40 | 58.6, 57.0 / 58.3, 93.4 |
| `update` map with `fnil +` | 319 → 319 | 59.3, 51.9 / 73.6, 62.4 |
| `sort-by -` | 44 → 37.6 | 7.7, 7.1 / 11.5, 6.9 |
| boxed `loop` accumulator | 16 → 16 | **1.4, 1.5 / 3.8, 3.1** |

**Lessons:**
- **No boxing allocation disappears.** Clojure moves numbers through `Object`-typed boundaries
  (`IFn.invoke`, lazy-seq cells, map entries, `Numbers.add(Object, …)`), and a value object
  stored in an `Object` slot is a heap copy costing the same 16 B as the old box. The
  exception is `sort-by`, at −15%.
- Timings swing up to 2× between runs of the same configuration, so most differences are JIT
  noise.
- ~~**One consistent regression:** the boxed `loop` accumulator is ≈2.3× slower with preview.~~
  **Corrected by JMH (`06-jmh-results.md` §3): 1.00× on both x86 and M2. The hand-timed result
  was an artifact.**
  Hypothesis (unverified): `==` on `Object`s is now a field comparison instead of a pointer
  compare, and Clojure's `Util.equiv`/`Numbers` fast paths use `==`. Next: profile it, e.g.
  with async-profiler.

## E8. Live renderer: the black hole eats
`./run28 -M:valhalla -m valhalla.viz [n]` opens the window (default 150k particles).
`./run28 -M:valhalla -m valhalla.viz --headless 150000` prints the same comparison without a
window.

**What it shows:**
- Particles spawn on a tilted disk (r 0.25–1.0) at 55–100% of circular speed, so orbits are
  eccentric, and accretion drag (`v *= 1 - drag·dt`) pulls them in.
- Anything that crosses the horizon (r = 0.04) is eaten and respawns at the rim.
- Trails fade 14% per frame. Particles are coloured by speed (deep red → yellow-white), and a
  bright photon ring sits at 1.5× the horizon.

**Window:**
- Swing `JFrame`/`JPanel` on top of AWT.
- The sim writes straight into the `BufferedImage`'s `int[]`, with no per-pixel AWT calls.
- The HUD shows **sim-only fps** for the current mode (1000 / step ms), the window fps, and a
  "sim fps by mode" row that remembers every mode you've visited.

**Keys:**
- `1` identity, `2` value, `3` arrays, `4` naive (`Object[]` of value `V3`)
- `D`/`d` drag ±0.05; at the default 0.15 it eats slowly (~90/s), so press `D` to feed it
- `S`/`s` double or halve substeps
- `space` pause, `R` reset, `Esc` quit

Headless result (150k particles, 300 frames per mode, 8 substeps per frame):

| mode | ms/frame | sim fps | eaten |
|---|---|---|---|
| identity (hybrid, `deftype` math) | 5.6 | 180 | 437 |
| value (hybrid, `defvalue` math) | 6.7 | 149 | 437 |
| arrays (hand-written) | 4.9 | 205 | 437 |
| naive (`Object[]` of value objects) | 15.5 | 65 | 437 |

**Lessons:**
- Every mode eats exactly 437, which cross-checks that all four compute the same physics.
- The layout story from E2/E5 holds live: keeping vector objects in arrays is ~3× slower, while
  hybrid identity, hybrid value and hand-written arrays are within ~25% of each other.
- Value is not faster than identity here: the temporaries never cross a merge, so escape
  analysis already removes the identity objects.

## E9. Carry `p`/`v` across substeps: Valhalla's win, live (viz modes 5 and 6)
Modes 1–3 sweep all particles once per substep (8 sweeps per frame), so the vector temporaries
live inside a single iteration. Modes 5/6 (`carry!` in the same `def-hybrid` macro, so the source
is identical) instead take each particle and run all 8 substeps with `p` and `v` as **`loop`
locals**, writing back once per frame. The vectors now cross a loop phi.

`./run28 -M:valhalla -m valhalla.viz --headless 150000`, two fresh JVMs
(raw: `results/2026-10-14-viz-modes.txt`):

| mode | sim fps (run 1 / run 2) |
|---|---|
| 1 identity (sweep) | 171 / 154 |
| 2 value (sweep) | 170 / 145 |
| 3 arrays (sweep) | 155 / 150 |
| 4 naive `Object[]` | 56 / 49 |
| **5 identity-carry** | **32 / 30** |
| **6 value-carry** | **62 / 62** |

**Lessons:**
1. **Value is 2.0× faster than identity once vectors cross a loop**, consistently, matching E3's
   2.2×. Escape analysis can't scalarize an identity object through a loop phi, so `IV3` is
   allocated every substep. `V3` is scalarized into registers.
2. **But carrying is ~2.5× slower than sweeping, even for value.** Each particle's 8 substeps form
   one *dependency chain* (sqrt → divide → multiply-add → next substep), so the CPU waits on
   latency. Sweeping interleaves independent particles, and out-of-order execution overlaps them.
   This has nothing to do with Valhalla: it's instruction-level parallelism.
3. The honest summary: **Valhalla wins where a code shape forces values through merges. The
   fastest code shape still wins overall.** Choose the layout and loop order first, then use
   value classes where the remaining code needs objects to cross loops or calls.
4. Sweep modes 1–3 again tie (±10%, order flips between runs), as in E5/E8.

## E10. Multicore: 32 chunks, 1–8 threads (laptop, Apple M2 4P+4E)
`./run28 -M:valhalla -m valhalla.viz --headless 150000 --threads 1,2,4,8`. In the window, `P`
toggles parallel and `]`/`[` set the thread count.

**Design:**
- Particles don't interact, so the index range is split into **32 fixed chunks**. Each chunk runs
  all 8 substeps of the frame on its own slice, with one fork/join per frame and no locks.
- Each chunk has its own RNG split from seed 42, so **the result is bit-identical for any thread
  count**. Proved in the REPL: `Arrays/equals` on all 6 arrays plus equal eaten counts, 400
  frames, all 6 modes.
- A fixed daemon pool runs `invokeAll`. Rendering stays single-threaded.

**Why not `pmap` per particle:** an update is ~30 ns, and `pmap`'s per-element overhead is far
larger. `pmap` over 32 coarse chunks would be fine.

Speedup at 8 threads, two runs (sim fps at 1 → 8 threads in run 2):

| mode | run 1 | run 2 | fps 1 → 8 threads | MB/frame | young GC ms/frame |
|---|---|---|---|---|---|
| identity sweep | 4.04× | 3.63× | 212 → 771 | 0 | 0 |
| value sweep | 4.28× | 4.18× | 203 → 847 | 0 | 0 |
| arrays | 3.21× | 3.71× | 227 → 844 | 0 | 0 |
| naive `Object[]` | 2.44× | 3.30× | 84 → 277 | 92 | 0.16–0.40 |
| identity-carry | 4.93× | 3.71× | 42 → 154 | 93 | 0.07–0.18 |
| value-carry | 4.48× | 4.45× | 77 → 344 | 10 | 0.01 |

**Lessons:**
1. **About 3.3–4.9× on 8 cores.** The 4 efficiency cores add little, and the laptop was at load
   ~6–7 from other apps, so 4→8 threads gives only 1.0–1.3×. Rerun quiet before publishing.
2. **The "value matters more under parallelism" hypothesis is not confirmed.** Young GC stays
   cheap even at ~93 MB/frame (≤0.2 ms). Value-carry keeps its ~2× lead over identity-carry at
   every thread count (1.9–2.2× at 8), and its scaling is the steadiest. So Valhalla's win
   survives multicore, but it doesn't grow.
3. **Naive scales worst** (stalls near 4 threads) despite similar allocation to identity-carry.
   That points to memory bandwidth from pointer-chasing an `Object[]`, not GC.
4. **Chunking alone sped up the serial path ~10–25%.** A 4.7k-particle chunk (~225 KB) stays in
   L2 across all 8 substeps, a cache-blocking win independent of threads.
5. Value-carry still allocates ~72 B per particle per frame. The value objects aren't fully
   scalarized; open question.

## Not done yet
- E2/E5's benchmark sim still uses 0.97 orbital speed with no drag, so nothing is eaten
  there. That's deliberate: it keeps those numbers comparable. Eating happens in E8.
- No `PrintInlining`/`PrintAssembly` confirmation. JMH results are in [doc 06](06-jmh-results.md).
