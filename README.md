# clj-value-class-openjdk-28: JEP 401 value classes from Clojure

Can Clojure use Project Valhalla's value classes (JDK 28 preview)? **Yes.** `deftype` can't
make them, but a ~100-line macro that emits the class with `java.lang.classfile` can. This repo
holds the macro, a black-hole particle sim, a replication of David Simms' Devoxx 2026 benchmark,
and notes on what Valhalla does and doesn't speed up.

![Black hole sim: 150k particles in an accretion disk, rendered live from Clojure on JDK 28 EA](docs/blackhole.png)

*`./run28 -M:valhalla -m valhalla.viz`: 150k particles, keys 1–7 switch identity / value / arrays / naive / identity-carry / value-carry / SIMD.*

**CPU vectors on JDK 28** · Press **7** for SIMD and **3** for scalar arrays. **P** toggles the worker pool. Both modes use double precision. See [measurements and correctness checks](docs/07-blackhole-vectors.md).

## Vectors and GPU: the timings

One simulation step, 200,000 particles, Ryzen 9 7950X3D, 31 December 2026:

| How | Numbers | Time |
|---|---|---:|
| Value classes, one core | 64-bit | 1.53 ms |
| Plain arrays, one core | 64-bit | 0.81 ms |
| Vectors from Clojure, one core | 64-bit | 0.17 ms |
| Vectors from Clojure, one core | 32-bit | 0.075 ms |
| Java vectors, one core, 100 steps a call | 32-bit | 0.14 ms |
| Java vectors, parallel, all cores offered, 100 steps a call | 32-bit | 0.031 ms |
| Small integrated GPU, Java through [Project Babylon](https://openjdk.org/projects/babylon/), 1 step a call | 32-bit | 1.56 ms |
| The same GPU and program, 100 steps a call | 32-bit | 0.039 ms |
| The same GPU, Clojure + OpenCL, 100 steps a call | 32-bit | 0.029 ms |

The first four rows are the Clojure simulator. The others are separate programs: a particle that falls in is marked and stays, while the simulator replaces it. GPU times leave out copying the result back.

**What it says:** arrays that vectors can read are the big gain. A GPU pays off only when each call carries much work. At 100 steps a call the small GPU is far ahead of one core and about level with the whole processor: from Clojure slightly faster, through Babylon 28% slower here and equal at 2 million particles. The processor code is not tuned, which flatters the GPU.

**How we measured:** the first four rows are averages of 500 steps after a warm-up, over two laps. The other rows are medians. Each CPU figure has its own JVM. Results are compared with plain Java: the Clojure modes by tests beforehand, the other programs in each run, on the state after the last step. A planted error must be caught. The computer was shared, so differences of a few percent mean nothing. The 32-bit rows drift slightly from the 64-bit simulation. Method, mistakes, commands and raw output: [docs/09](docs/09-babylon-gpu.md). To repeat: `bench/vectors/run.sh` for the CPU, `bench/opencl/run.sh` for a GPU from Clojure, `babylon/gcp-gpu-run.sh` for a rented Nvidia GPU that is deleted afterwards.

### The same step on an Nvidia L4 and an Apple M2

**How we got here.** It started with Clojure and value classes, after watching [David Simms' talk on Valhalla](https://www.youtube.com/watch?v=D_AmK8-UnZg). Then came [Juan Fumero's talk on Babylon](https://www.youtube.com/watch?v=_1fi5GaWXxY), and we went all out on GPUs. The chart follows that order.

![Bar chart in three parts, log scale: time for one black hole step. 1: in Clojure on one core, 200,000 particles, value classes take 1.53 ms on both an Apple M2 and a Ryzen 9, plain arrays 0.69 and 0.81 ms, 32-bit vectors 0.21 and 0.075 ms. 2: at 100 steps a call, an Nvidia L4 driven from Clojure takes 0.0017 ms and the M2 GPU 0.030 ms. 3: with 2 million particles, the L4 takes 0.0082 ms from Clojure and 0.12 ms through Babylon, the M2 GPU 0.13 ms, the small Ryzen GPU 0.27 ms from Clojure, all cores of the Ryzen 9 0.31 ms and all cores of the M2 2.00 ms.](docs/gpu-timings.svg)

**The code that ran on the GPUs from Clojure:** the GPU program [`orbit_steps.cl`](src/valhalla/orbit_steps.cl), the Clojure that starts and checks it [`gpu_steps.clj`](src/valhalla/gpu_steps.clj), and the OpenCL calls [`opencl.clj`](src/valhalla/opencl.clj). Run it with `bench/opencl/run.sh`.

Milliseconds for **one step**, 32-bit numbers, 30 December 2026. Lower is better.

| Where it runs | 200,000 particles, 1 step a call | 200,000, 100 steps | 2 million, 1 step | 2 million, 100 steps |
|---|---:|---:|---:|---:|
| **Nvidia L4 GPU**, Clojure + OpenCL | 0.082 | 0.0017 | 0.55 | 0.0082 |
| Nvidia L4 GPU, Java + Babylon | 1.76 | 0.026 | 11.0 | 0.12 |
| **Apple M2 GPU**, Clojure + OpenCL | 0.37 | 0.030 | 1.75 | 0.13 |
| Ryzen 9 small GPU, Clojure + OpenCL | 0.41 | 0.029 | 3.47 | 0.27 |
| Ryzen 9 small GPU, Java + Babylon | 1.56 | 0.039 | 15.6 | 0.31 |
| **Apple M2 CPU**, all cores, Java vectors | 0.26 to 8.19 | 0.19 | 3.28 | 2.00 |
| **Apple M2 CPU**, one core, Java vectors | 0.55 | 1.34 | 9.57 | 13.9 |
| Ryzen 9 CPU, all cores, Java vectors | 0.16 | 0.031 | 1.27 | 0.31 |
| Ryzen 9 CPU, one core, Java vectors | 0.20 | 0.14 | 2.93 | 5.14 |

**Clojure can drive the GPU itself.** On the L4 the same step ran about 16 times faster when Clojure called OpenCL directly than through Babylon (200,000 particles, 100 steps a call). On the small Ryzen GPU the gain was about 4 times at 1 step a call, but only 1.1 to 1.35 times at 100, because there the calculation itself takes most of the time. The physics is the same. We have not found out why Babylon costs more; one suspect is that Babylon's toolkit moves all the data on every call. Babylon is unfinished, and it writes the GPU code for you from Java. Here we wrote that code by hand.

**A laptop GPU is a real one.** With 2 million particles and 100 steps a call, the M2's GPU was about 16 times faster than our vector code on all of the M2's processor cores. That code is not tuned, so a better one would narrow the gap.

**Bringing the results back costs extra** and is not in the table: for 2 million particles about 24 ms from the L4 and 7 ms on the M2. On the L4 that is far more than the 0.8 ms that 100 steps take. The GPU pays off when the particles stay there for many steps.

The simulator's own modes (the first part of the chart) use value classes, plain arrays or vectors on those arrays, all in Clojure, one step a call. They are a different test from the table. On one M2 core, 200,000 particles: value classes 1.53 ms, plain arrays 0.69 ms, vectors 0.42 ms (64-bit), vectors 0.21 ms (32-bit).

GPU rows are the middle of three laps. "All cores" means that the work was offered to all of them; we did not record how many took part. The M2 was a laptop in normal use, on battery. Where its laps differed by half or more, the table gives the lowest and the highest. Raw output: [`results/babylon`](results/babylon).

## Half the bits: do 16-bit numbers make it faster?

**Going from 64-bit to 32-bit numbers made our vector code on one core of the Ryzen more than twice as fast. So we tried it again, with 16. Then the black hole froze.**

![Four pictures of the same black hole after 2,000 steps. With 32-bit numbers: a smooth glowing disk. With everything in 16 bits, and with 16-bit storage at every step: the disk is torn into rectangles and tangled lines. With 16-bit storage only every 100 steps: a smooth disk again.](docs/float16-freeze.png)

*The same 150,000 particles after 2,000 steps. Nothing here is a drawing error: it is what 16-bit physics does.*

**Why it freezes.** A step moves a particle by about 0.0002. Between 0.5 and 1, neighbouring 16-bit numbers are 0.0005 apart. The move is less than half of that, so it is rounded away. The particle is told to move, and stays. The lines in the picture lie where the gaps between numbers change size: at 0.25 and 0.5. After 2,000 steps, a quarter of the particles we checked were in exactly the same place 100 steps later. After 20,000 steps it was half.

**What we measured**, 2 million particles, small integrated GPU of the Ryzen 9, driven from Clojure, middle of three laps:

| Physics | 1 step a call | 100 steps a call | The picture |
|---|---:|---:|---|
| 32-bit | 3.35 ms a step | 0.275 ms a step | our yardstick |
| Stored in 16 bits, calculated in 32 | 1.53 | 0.276 | torn at 1 step a call; at 100 it looks right but drifts |
| Everything in 16 bits | 1.50 | 0.219 | torn |

So 16-bit storage is twice as fast exactly where it ruins the picture, and saves nothing where the picture survives. Even there it drifts away from the 32-bit run: half of the particles are more than 0.2 pixels off after 2,000 steps, and more than 8.7 pixels after 20,000.

**What worked instead: keep the physics, shrink the picture.** To draw a frame we used to bring back every number of every particle. The screen needs only a point and a colour, and both fit in one 32-bit word.

| What comes back for 2 million particles | Size | GPU + copy + draw on one core |
|---|---:|---:|
| Everything, as before | 56 MB | 26.4 ms |
| Place and speed, 32-bit | 32 MB | 26.1 ms |
| Place and speed, 16-bit | 16 MB | 21.2 ms |
| **Screen point and colour in one word** | **8 MB** | **12.7 ms** |
| The finished picture, drawn on this GPU | 3.2 MB | 27.0 ms |

The times leave out the physics. With one word per particle, bringing back and drawing takes half the time, and the picture is the same but for at most 2 pixels, each off by 1 in 255. In 16 bits, particles land up to one pixel away. The best use of fewer bits was not a smaller kind of number. It was asking what the screen needs.

**Limits.** One small GPU, tried on 31 December 2026; an Nvidia card or a Mac may differ, above all for the last row. This is a test program, not yet the live window. A smarter 16-bit layout, such as small offsets from a 32-bit position, is not tried. The script checks that a planted error in the picture is caught, that the 32-bit ways draw the same picture (each colour within 1 of 255), and that the first 20,000 particles end up in the same place as in plain Java on the processor. To repeat: `bench/float16/run.sh laps`; raw output in [`results/float16`](results/float16).

## Can Clojure write the vector code for us?

**Yes. You write one simple Java method for one particle, with an `if` in it. Clojure reads it and writes code that handles eight particles at once. On one core that was about 4 to 6.5 times faster than the simple Java loop, with exactly the same result for every particle.**

One step, 200,000 particles, one core of the Ryzen 9, 64-bit numbers, 31 December 2026. "Swallowed" particles are marked and stay where they are.

| How | Few swallowed | Half | 95% |
|---|---:|---:|---:|
| Simple Java loop | 0.83 ms | 1.25 ms | 1.37 ms |
| The best plain Java loop we found, rebuilt by hand into many small loops | 0.50 | 0.48 | 0.48 |
| **Written by Clojure from the simple method** | **0.21** | **0.21** | **0.21** |
| Vectors written by hand in Java | 0.18 | 0.18 | 0.18 |

**The fair comparison is the second row.** Java can make vectors by itself, but for this method it only did so after we had rebuilt it by hand into something hard to read. Clojure's version is still about 2.3 times faster than that, and you keep the simple method. Vectors written by hand remain about 15% faster.

**How it works**

1. **The numbers already lie side by side**, in plain arrays: all x, all y, all z. That part is handwork, and Clojure does not do it for you.
2. **The Java method is marked `@Reflect`.** Project Babylon then hands it over as data: load x, multiply, compare, and so on. Babylon is experimental and not part of normal Java.
3. **Clojure walks through that data and writes a function.** Each step becomes the same step for eight numbers, with Java's Vector API. An `if` becomes: calculate both sides, then pick the right one for each particle.
4. **Clojure compiles the function**, and Java turns it into the processor's vector instructions.

**When it gains nothing:** without an `if`, Java makes the vectors by itself. In a first try with the pull of gravity alone, both ways took the same time.

**What went wrong on the way:** our first version silently gave a wrong result for a method that writes a number into an array and then reads it back. An independent check with 19 changed versions of the method found it. Such methods are now refused. So is every kind of step the translator does not know, and it knows only a few: `&&`, `else if` and `? :` are among those it refuses.

**Limits.** One core of one processor with 512-bit vectors; not tried on a Mac. Medians of 101 steps, and the middle of three fresh starts. This is a test program, not yet a mode of the live simulator. To repeat: `bench/reflect/run_race.sh`; details and raw output in [`results/reflect`](results/reflect).

## Grand Tour of the JVM

One small black hole, taken through the new parts of Java, always from Clojure where we can.

| Stop | What we do with it | State |
|---|---|---|
| Valhalla | value classes for the particles' vectors | done |
| Vector API | many particles per instruction, 64 and 32 bits | done |
| Panama (foreign functions) | Clojure drives the GPU itself | done |
| Babylon and its toolkit HAT | the GPU program written in Java | done, not on the Mac |
| Float16 | the frozen black hole above; the 16-bit numbers there are the GPU's own, not yet Java's `Float16` class | first results |
| Float16Vector | 16-bit vectors on the processor | not started. In JDK 28; it runs anywhere, but only a processor with 16-bit arithmetic can make it fast. This Ryzen has none; on a Mac it needs build 27 or later |
| Babylon's code reflection | Clojure reads plain Java and writes vector code: [the section above](#can-clojure-write-the-vector-code-for-us) | done, on one processor |

**The talks behind it**
- [Why it takes 3000 commits to bring Valhalla's value objects to the JDK](https://www.youtube.com/watch?v=D_AmK8-UnZg), David Simms, Devoxx 2026: where this started
- [Reflect, Transform, Accelerate](https://www.youtube.com/watch?v=_1fi5GaWXxY), Juan Fumero, Devoxx Belgium 2026: Babylon and the GPU
- [Paths to New Numeric Types on the Java Platform](https://www.youtube.com/watch?v=LN0XKkjugIk), Joe Darcy, JavaOne 2026: Float16 starts at 33:04
- [Paths to Support Additional Numeric Types on the Java Platform](https://www.youtube.com/watch?v=xCdJb_zI5us), Joe Darcy, JVM Language Summit 2025: Float16 starts at 31:20
- [Java for AI](https://www.youtube.com/watch?v=hBffN0xW784), Paul Sandoz, Devoxx Belgium 2025: Float16 is on slides 48 to 50, skipped in the talk

## What we found

The numbers in this part are JMH: 5 forks, 99.9% CI, on two machines, x86 (AMD EPYC Genoa) and Apple M2.
The details, error bars, and the app-mode key are in [`docs/06-jmh-results.md`](docs/06-jmh-results.md).

**1. Clojure can emit real JEP 401 value classes today, with no compiler patch.**
- `deftype` can't, because Clojure always emits Java-8 identity classes.
- A value class in bytecode is a class file at version 72.65535, with no `ACC_IDENTITY` flag,
  strict fields, and fields assigned before `super()`.
- `defvalue` builds exactly that with `java.lang.classfile` in about 100 lines.
- The JVM agrees: `isValue` is true, equal instances are `identical?`, and `locking` throws
  `IdentityException`.

**2. Valhalla removes the cost of identity only where identity was in the way.** There are two
mechanisms:

| mechanism | where it pays | measured |
|---|---|---|
| **Scalarization**: a value lives in registers, never on the heap | a vector carried through a `loop` (a loop phi) | **3.73× x86, 3.24× M2**; allocation 32 B → 0 per iteration |
| **Flattening**: values stored inline in arrays | tiny values only: payload + null marker must fit one atomic 64-bit access | Java PixelCsum **1.96× x86**, 1.08× M2 |

**3. A better JIT gets most of the scalarization win without Valhalla.**
- GraalVM CE's partial escape analysis makes plain `deftype` objects as fast as value classes:
  - accumulator: 0.98 vs 0.935 ns
  - black-hole carry loop: 60 B/frame vs C2's 119 MB
  - on the M2, Graal's identity version even beats the value version (92 vs 86 sim fps)
- Oracle GraalVM was *inconsistent*: on x86, 2 of 5 forks scalarized and 3 didn't. **Use
  GraalVM CE 25.4.x** (`25.4.4.1+1-graalce`): it scalarized in every fork on both machines (see
  [`docs/05`](docs/05-when-to-use-value-classes.md#which-jit--graalvm-distribution-to-use-measured)).
- So much of "value classes are 3× faster" is really "HotSpot C2's escape analysis gives up on
  loop-carried objects."
- What Valhalla uniquely adds: a **guarantee** on the default JIT, and **flattening**, which no JIT
  can do for identity objects.

**4. Data layout beats everything.**
- Primitive `double[]` arrays were the fastest.
- Value objects in an `Object[]` were 1.6–2.7× slower, and allocated *more* than identity objects,
  because 3 doubles are too wide to flatten.
- Chunking work to fit L2 gave +10–25%.
- 8 threads gave ~4× on an M2.
- In the sim, value classes tie identity classes wherever the temporaries stay inside one
  iteration (modes 1/2/3): the JIT already removes them.

**5. Valhalla's flattening exposes Clojure's checked arithmetic as the new bottleneck.**
- Clojure's `+` and `inc` are overflow-checked by default.
- On a flattened array that branch dominates: Clojure got only 1.17× from flattening, against
  Java's 1.96×.
- `(set! *unchecked-math* true)` brings Clojure to **1.67×**. A `long` loop counter costs ~10%
  more, which is unavoidable today.

**6. `--enable-preview` alone does nothing reliable for ordinary Clojure.**
- `Long`/`Double` become value classes, but Clojure moves numbers through `Object`-typed
  boundaries.
- Results moved ±16% either way across five idiomatic workloads, with no consistent win.

**7. Measure right, or you'll believe wrong things.** Every wrong turn here was corrected by a
better meter:
- A hand-timed "2.3× regression" was an artifact; JMH says 1.00×.
- The `RT.aget` hypothesis was refuted by a controlled probe.
- An average hid two different compiler outcomes; per-fork data showed them.
- Measure **bytes allocated per operation**, not just time: it shows *which* mechanism fired.
- Log noise (CPU steal, thermal state) alongside every run.

**What this means for Clojure today:**
- Value classes are worth prototyping in isolated numeric kernels: small vector, complex or
  interval types carried through `loop`/`reduce`, and arrays of ≤32-bit values.
- Turn on `*unchecked-math*` in those kernels.
- Expect nothing from collection-heavy code: persistent collections hold `Object` references, and
  will keep doing so.
- Not for production: it's a JDK 28 *preview*, and preview class files run only on JDK 28.
- The most useful thing to do now is a CI job on the EA with `--enable-preview`. Boxes and
  `java.time` become value classes there, so `locking` on them, `WeakHashMap`, and
  `identical?`-based code can break. See
  [`docs/05`](docs/05-when-to-use-value-classes.md).

**Next:** a falling-sand demo with a 32-bit `Cell` value class (in progress). It's the case a JIT
can't fix: per-cell state that survives in arrays between frames, stored inline.

## Attribution
This project started from, and replicates parts of:
- **David Simms (Oracle Java Platform Group), *Why it takes 3000 commits to bring Valhalla's
  value objects to the JDK*, Devoxx 2026.** Video: https://www.youtube.com/watch?v=D_AmK8-UnZg
  (the PixelCsum benchmark is at [10:45](https://www.youtube.com/watch?v=D_AmK8-UnZg&t=645s)).
  The daily.dev post that surfaced the talk:
  https://daily.dev/posts/why-it-takes-3000-commits-to-bring-valhalla-s-value-objects-to-the-jdk-by-david-simms-e7yziuw2v
  The talk transcript and slide frames used while working are not included here: they are the
  speaker's own material. Watch the talk at the link above (the PixelCsum slide is at about 10:45).
- **Clojure Goes Fast, *Valhalla vs ray tracer* (2023)**: Valhalla value and primitive classes
  benchmarked on an M1 and a Steam Deck, starting from Jeaye Wilkerson's Clojure ray tracer.
  https://clojure-goes-fast.com/blog/valhalla-vs-ray-tracer/
- **JEP 401: Value Classes and Objects (Preview)**, Project Valhalla, OpenJDK.
  https://openjdk.org/jeps/401

## Start here
1. [`docs/01-value-classes-in-clojure.md`](docs/01-value-classes-in-clojure.md): how to make a value class from Clojure, and why `deftype` can't
2. [`docs/02-how-valhalla-helps.md`](docs/02-how-valhalla-helps.md): scalarization vs flattening, the tear-free 64-bit limit, what made things faster
3. [`docs/03-experiments.md`](docs/03-experiments.md): every experiment, the command to rerun it, and its numbers
4. [`docs/06-jmh-results.md`](docs/06-jmh-results.md): **the quotable numbers**: JMH on x86 and Apple M2, value vs identity, C2 vs Graal, with app-mode key
5. [`docs/04-roadmap-and-ceiling.md`](docs/04-roadmap-and-ceiling.md): what future Valhalla work (null-restricted, tearable values, specialization) and the Vector API could add, and the ceiling
6. [`docs/05-when-to-use-value-classes.md`](docs/05-when-to-use-value-classes.md): guidance on whether and when to use value classes and the JDK 28 EA

## Setup

If Java 28 is already installed elsewhere, set `J28` to its home directory. The `:valhalla` alias enables preview and the incubating Vector API.

```sh
sdk install java 28.0.0.0+ea.19-open     # answer "n" to "set as default"
./run28 -M:valhalla -m valhalla.probe    # run28 = clojure on the JDK 28 EA, default JDK untouched
./run28 -M:valhalla:nrepl                # nREPL on :7801, preview enabled
```

## Layout
| path | what |
|---|---|
| `src/valhalla/defvalue.clj` | the `defvalue` macro |
| `src/valhalla/probe.clj` | proves the class is a value class (E1) |
| `src/valhalla/blackhole.clj` | black-hole sim: identity / value / hybrid / arrays / SIMD (E2, E5, docs/07) |
| `src/valhalla/simd.clj` | Vector API loop for the benchmark and live simulation |
| `src/valhalla/viz.clj` | live black-hole sim, 7 modes, multicore (`P`, `[ ]`), sim/screen fps per mode (E8–E10) |
| `bench/vectors/` | CPU timings for docs/09, checks first |
| `bench/float16/` | 16-bit physics and five ways to bring the picture back, with `src/valhalla/picture.clj` and `picture.cl` |
| `babylon/` | the step on a GPU in Java through Babylon, setup, rented-GPU script (docs/09) |
| `bench/` | JMH harness: `run-jmh.sh`, `run-all.sh` (with lock), C2 vs Graal configs (docs/06) |
| `reviews/` | Astra's (gpt-6-astra) independent review of the findings |
| `src/valhalla/boxed.clj` | `--enable-preview` on boxed-math Clojure (E7) |
| `src/valhalla/pixel.clj` | Simms' PixelCsum in Clojure (E6) |
| `java/PixelCsum.java` | the same benchmark in Java, as the control |
| `probe/` | javac'd `value record` for `javap` inspection (E0) |
| `results/` | raw benchmark output |

## Sources
- David Simms, *Why it takes 3000 commits to bring Valhalla's value objects to the JDK*, Devoxx 2026: https://www.youtube.com/watch?v=D_AmK8-UnZg&t=645s
- Clojure Goes Fast, *Valhalla vs ray tracer* (2023, Steam Deck): https://clojure-goes-fast.com/blog/valhalla-vs-ray-tracer/
- Inside Java, *Try JEP 401 value classes*: https://inside.java/2025/10/27/try-jep-401-value-classes/
- InfoQ, *JEP 401 value objects preview*: https://infoq.com/news/2026/08/jep401-value-objects-preview
