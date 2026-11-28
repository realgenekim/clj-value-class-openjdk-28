# Captain's log — 2026-10-14 — Clojure makes a Valhalla value class

**Seat:** project-scoped worker in `~/src.local/valhalla-test` (not forge@skiff), Opus 5.5.
**Asked:** Gene watched David Simms' Devoxx 2026 talk ("Why it takes 3000 commits to bring
Valhalla's value objects to the JDK", https://www.youtube.com/watch?v=D_AmK8-UnZg&t=645s) and
remembered the Clojure Goes Fast article on a Steam Deck ray tracer
(https://clojure-goes-fast.com/blog/valhalla-vs-ray-tracer/). He wanted to replicate a gravity /
black-hole sim and see whether JDK 28 EA value classes can be had from Clojure. "teach me how we
create value classes in clojure."

## What happened

1. **JDK.** `sdk install java 28.0.0.0+ea.19-open` and answered `n` to "set as default". The
   default stays at 27. `./run28` runs `clojure` with `JAVA_HOME` pointed at the EA for that
   command only. JEP 401 is in mainline JDK 28 EA (integrated June 2026), so no separate
   Valhalla build is needed.
2. **What a value class is in bytecode.** I compiled `value record Vec3(double x,double y,double z)`
   with javac and read it with `javap -v`:
   - class file version **72.65535** (preview)
   - class flags `ACC_PUBLIC|ACC_FINAL`, with **no `ACC_IDENTITY` (0x20)**
   - fields `ACC_FINAL|ACC_STRICT_INIT` (**0x0812** for a private field)
   - the constructor does `putfield` on every field **before** `invokespecial Object.<init>`

   Clojure's `deftype`/`defrecord` emit Java 8 class files with `ACC_SUPER` (the same bit as
   `ACC_IDENTITY`), so they can never produce a value class.
3. **`defvalue` macro** (`src/valhalla/defvalue.clj`). At macroexpansion it emits exactly that
   class with `java.lang.classfile`, defines it into Clojure's `DynamicClassLoader`, imports it,
   and defines `->Vec3` plus a `print-method`. Proof in the REPL: `(.isValue Vec3)` → true; two
   separate `->Vec3` calls with equal fields are `identical?`; `(locking v ...)` throws
   `java.lang.IdentityException`. Clojure fns accept only long/double primitives, so `int` and
   `float` fields are passed as long/double and narrowed at `new`.
4. **Black-hole sim** (`src/valhalla/blackhole.clj`). 200k particles orbit a central mass. One
   macro writes the same Clojure vector math against `deftype IVec3` and `defvalue Vec3`, so the
   class is the only difference between variants.

## Evidence (warm nREPL on 28-ea, then 3 fresh JVMs)

| Check | identity | value | verdict |
|---|---|---|---|
| loop-carried temporaries (vector threaded through `loop`) | 32 B/iter, 2.6 ns | **~0 B/iter, 1.2 ns** | value class wins: scalarized through the loop phi, where escape analysis gives up |
| `Vec3[]` with 3 doubles | 4 B/el pointer + ~32 B object | 4 B/el pointer + ~40 B object | not flattened |
| 2 ints / 2 floats array | — | 4 B/el pointer | not flattened |
| 1 int array (`Box1`) | — | **8 B/el inline** | flattened |

Full sim, ms/step at 200k particles (3 fresh runs):

| variant | runs | alloc/step |
|---|---|---|
| identity objects in `Object[]` | 1.63 / 1.52 / 1.33 | 12.8 MB |
| value objects in `Object[]` | 1.50 / 1.57 / 1.34 | **16.0 MB** (more!) |
| hybrid: `double[]` storage + identity math | 0.70 / 0.91 / 0.67 | 0 |
| hybrid: `double[]` storage + value math | 0.68 / 0.77 / 0.70 | 0 |
| raw `double[]` (hand-written) | 0.89 / 0.67 / 0.69 | 0 |

Raw numbers: `results/2026-10-14-bench.txt`.

## What it means (the why)

- **Clojure can create real JEP 401 value classes today**, with about 100 lines of macro and
  no compiler patch.
- **Valhalla does not promise flat memory.** For a nullable value, the JVM flattens a mutable
  location (array element or non-final field) only when payload plus null marker fits one atomic
  64-bit access. That is the tear-free guarantee: a reader must never see half of one write and
  half of another. One int fits. Two ints or three doubles don't, so `Vec3[]` stays an array of
  pointers, and every store allocates a "buffered" copy (40 B, slightly heavier than the
  identity object's 32 B).
- **The real win is scalarization in computation**, specifically the cases escape analysis
  can't handle (values merged through loops or branches). In straight-line code like the
  hybrid's inner loop, C2 already scalarizes identity temporaries, so value and identity tie.
  The hybrid matches hand-written arrays either way: **idiomatic vector code at array speed.**
- **For Clojure today:** put storage in primitive arrays and do the math with small value
  objects. Values that thread through `loop`/`reduce` accumulators are where value classes beat
  identity classes. Big flat arrays of 3-D vectors probably need null-restricted /
  loosely-consistent values, which are not in JDK 28.
- The 2023 article's 1.9× Steam Deck win came from "primitive classes", which are flat and
  non-nullable. They no longer exist in that form. Its "value objects were 2× slower" result is
  the same story as our `Object[]` row.

## Side quests

- the-gene-ledger: the video is committed locally as `7833399` (single-video shape copied from
  `runs/2026-06-07-buster-cdp-singleton.json`). **Not pushed**: this seat has no push
  authority. The watch date is marked unknown, not guessed. The subagent noted the daily YouTube
  capture looks stale since 2026-07-10 (kc-akaf.3).
- `maven ingest D_AmK8-UnZg` failed on Postgres auth. yt-dlp got a YouTube 429. A subagent is
  retrying the transcript and frames at ~10:45 to find the actual gravity demo.

## Next

- Confirm the talk's demo at 10:45 and match its shape.
- Make the black hole actually eat. At 0.97 orbital speed nothing reaches the horizon in 1000
  steps.
- A live renderer, so the sim is something to watch, not just a table.
- Try `-XX:+PrintInlining` to confirm `v+`/`v*` inline through Clojure's direct-linked
  `invokeStatic`.

## Later the same session: the demo found, the PixelCsum replication, docs

- **The 10:45 "demo" is a slide, not a gravity sim.** The transcript agent got past the
  YouTube 429 with `yt-dlp --remote-components ejs:github --cookies-from-browser chrome` (after
  updating yt-dlp and installing deno). At ~10:45 Simms shows **PixelCsum**: `value class Pixel { final int argb; }`,
  summing `argb & 0xff` over an array, +40% (7.335 → 4.381 ms/op) "on my cloud instance". The
  talk has no gravity, black-hole or Steam Deck demo. Gene's memory likely blended the talk
  with the 2023 Clojure Goes Fast ray tracer (Steam Deck). Transcript and frames are in `docs/`.
- **Replication:** Java control (`java/PixelCsum.java`) gives value **≈ +12%** on this Mac.
  Clojure (`src/valhalla/pixel.clj`) gives **≈ 0%** (−8…+4%), with zero allocation in both
  loops and a flattened `Pixel[]`. Open question, written up in `docs/02`. Also: Clojure's
  identity loop beats Java's (5.3 vs 7.1 ms), so the two harnesses compile differently.
- Macro fix: `->Name` narrows with `unchecked-int`/`unchecked-float`. A checked `int` threw on
  hash-style inputs.
- Gene asked for docs "so we can learn from all these experiments": `README.md` +
  `docs/01-value-classes-in-clojure.md`, `docs/02-how-valhalla-helps.md`, `docs/03-experiments.md`.

**The one-sentence lesson:** Valhalla removes the cost of identity only where identity was the
thing in the way: objects crossing loop/branch merges (scalarization), and values ≤ 64 bits
stored in arrays (flattening). The biggest speedup today was a plain data-layout rewrite to
`double[]`, which needs no Valhalla.

## Evening: renderer, carry modes, guidance, and the move to publishable numbers

**The renderer (E8).**
- A subagent built `src/valhalla/viz.clj`, a Swing `JFrame` on top of AWT. The sim writes
  straight into a `BufferedImage`'s `int[]`.
- The black hole now eats: spawn speeds are 55–100% of circular, so orbits are eccentric, and
  accretion drag pulls particles in. Eaten particles respawn at the rim.
- On Gene's request the photon ring got a white-hot core with a gold glow, and the HUD shows
  **sim-only fps** for every mode visited.
- Gene's screenshot is now `docs/blackhole.png`, at the top of the README. It is the earlier
  build (old HUD, thin ring).
- All modes eat the identical count (437 at 150k particles), which cross-checks that every mode
  runs the same physics.

**Gene's observation: "identity performance is surprisingly good!"**
- Yes, because C2 inlines the direct-linked `v+`/`v*` and escape analysis deletes non-escaping
  `deftype` objects (0 B/step in the sweeps).
- Identity only loses where escape analysis gives up: loop phis, calls that don't inline, and
  stores.

**Carry modes 5/6 (E9): Valhalla's win made visible.**
- Each particle's `p`/`v` is carried as `loop` locals across all 8 substeps.
- value-carry runs at 62 fps vs identity-carry at 30–32: 2.0×, consistent across runs.
- The twist: carrying is ~2.5× slower than sweeping even for value. The 8 dependent substeps form
  a sqrt/divide latency chain, while sweeping lets out-of-order execution overlap independent
  particles.
- Lesson: pick the fastest code shape first, then use value classes where objects still cross
  loops.

**Boxed math under `--enable-preview` (E7).**
- `Long`/`Double`/`Integer` really are value classes under preview: two separately boxed
  `123456789`s are `identical?`.
- Allocation was unchanged in 7 of 8 idiomatic workloads. Clojure's `Object`-typed boundaries
  (`IFn.invoke`, seq cells, map entries) still store heap copies.
- Hand-timed runs suggested a 2.3× regression on a boxed `loop` accumulator, but the **JMH smoke
  did not reproduce it** (2.87 vs 2.94 ms). Pending the full run; docs 03/04 will be corrected
  if JMH holds.

**Docs written** (Gene: "write helpful docs so we can learn from all these experiments"):
- `docs/01-value-classes-in-clojure.md` (how-to)
- `02-how-valhalla-helps.md` (scalarization vs flattening, the 64-bit tear-free limit)
- `03-experiments.md` (E0–E9 with commands)
- `04-roadmap-and-ceiling.md` (null-restricted and tearable values, specialization, the Vector
  API; Valhalla's ceiling = hand-written arrays, beyond that SIMD + cores)
- `05-when-to-use-value-classes.md`:
  - not in production yet
  - yes for learning
  - **the most useful act now is a compatibility CI job on the EA with `--enable-preview`**,
    because boxes and `java.time` become value classes, and `locking`/`WeakHashMap`/`identical?`
    code can break
- The README gained an attribution section (Simms' talk + 10:45 deep link, the daily.dev post,
  Clojure Goes Fast / Jeaye Wilkerson, JEP 401).

**Going publishable** (Gene: "since I want to share with clojure and java community, give
reliable timings -- how long of a run should we run?  3m?").
- Answer: JMH, about 3 min *per benchmark*, not per run.
  - Settings: 5 forks, warmup 5×2 s, measurement 10×2 s, `-prof gc` (bytes/op is the number
    that explains these results).
  - The full suite is ~70 min per box.
- A subagent built `bench/` as plain Java JMH calling Clojure through `clojure.java.api`.
  - That choice allows a Java `value class` control and preview/no-preview forks in one JSON.
  - Each benchmark refuses to run if its preview flag doesn't match.
  - An identity-only copy of the sim, bit-identical after 200 frames, lets Graal run it.
- I added `--jvm-append` (JMH `-jvmArgsAppend`) and `--tag`. So
  `-XX:-UseJVMCICompiler` gives **C2 on the exact same GraalVM build**, where only the JIT
  differs. Verified: C2 40 B/op vs Graal ~0 B/op on the identity accumulator.
- `bench/run-all.sh` runs smoke → full → Graal Oracle → Graal CE → C2-on-CE-build, logging
  load/steal (Linux) or thermal state (macOS) every 30 s.

**Smoke-run headline** (1 fork, laptop, not yet publishable): **Graal's partial escape
analysis matches Valhalla on the accumulator using plain identity objects**.
- Graal: 1.2 ns, ~0 B/iter. C2: 7.5 ns, 40 B. Value class on JDK 28 C2: 1.5 ns.
- So part of "value classes are 2–3× faster" is really "C2's escape analysis is weaker than
  Graal's."
- On the sim's carry loop Graal removes ~80% of the allocation but isn't faster (latency chain).

**Hosts** (Gene: "run on dev mba"; "check ../kiloclaw -- I think anvil is dedicated instance?";
"on anvil and dev mba, dont' change default jvm").
- **Anvil:**
  - Hardware: AMD EPYC Genoa, 16 vCPU at 1 thread/core, KVM, Hetzner hel1-dc2 instance
    161923293.
  - kiloclaw docs never name the plan, but **steal measured 0%**, so it behaves as dedicated.
  - Its noise is the other seats (~17% CPU, 29 sessions, 13 GB swapped).
  - No sdkman. JDKs unpacked in `~/jdks/`:
    - `jdk-28` (28-ea+19-1485, same build everywhere)
    - `graal-ce-25` (CE 25.4.4.1.1, matches the dev MBA)
    - `graal-oracle-25`, which is **Oracle GraalVM 25.0.4+7, not the dev MBA's 25.4.4**. The
      sdkman broker 404s on Linux, and Oracle's 25.4 Linux link is a signed GDS URL.
  - System java is still 21.
- **dev MBA:**
  - Hardware: M2, 16 GB, fanless, so treat drift as thermal.
  - sdkman default still 27.0.0+35-open. Added non-default: `28.0.0.0+ea.19-open`,
    `25.4.4+1-graal`, `25.4.4.1+1-graalce`, `25.0.2-graalce`.
  - Also an accidental `25.0.4.1+1-tem`: an empty version string in my `sdk install` loop
    pulled sdkman's default candidate. The default was verified unchanged.
- **kiloclaw:** `docs/provisioning-new-machines.md` gained a "Benchmark hosts" section.
  Committed locally as `e75df0d` (author `valhalla-test`), **not pushed**.
- GraalVM versions (Gene: "what graal version are we running? what graal version would you
  recomend?"): recommend Oracle GraalVM 25.4.4 (the former Enterprise compiler) as the headline
  Graal, with CE alongside and C2 on the same build. There's no Graal for JDK 28 yet, so Graal
  runs identity code only.
- How the configurations coexist (Gene: "how does graal run on newer code? ... do we just exclude
  namespaces?"): yes.
  - Graal compiles bytecode, never source. Class files decide what loads.
  - Ordinary Clojure (Java 8 bytecode) runs everywhere. `defvalue`/`value class` files
    (72.65535) fail at load on JDK 25, loudly.
  - So the benchmarks separate identity-only namespaces and `bench/java` vs
    `bench/java-preview`.

**Launch** (Gene: "go — run full on dev mba and anvil").
- Anvil: full run started 03:34 Anvil time (pid 2455603).
- dev MBA: the first launch silently never started (ssh launch didn't detach). Relaunched with
  `nohup bash -c ... & disown`, verified running at 20:37 (pid 77630, under `caffeinate`).
- About 2.2 h per box. A local background watcher polls both every 5 min for "ALL DONE".

**Field lessons this session:**
- **A launch isn't done until a process is seen running.** The first dev MBA launch printed
  nothing and failed silently. The check that caught it was `pgrep` plus the step log.
- **zsh traps in one-liners:** `$EX` isn't word-split, and `$h:src` is read as a history
  modifier ("bad substitution"). Write `${h}` and inline the flags.
- **The airplane wifi** got 0 bytes in 10 s from java.net. Every download happened on the remote
  boxes' own networks, which is the right default whenever Gene travels.

**Next:** pull the JSON and noise logs → `docs/06-jmh-results.md` (Anvil x86 and M2 side by
side, mean ± 99.9% CI, B/op, C2 vs CE vs Oracle Graal) → correct docs 03/04 where JMH overturns
hand-timed numbers.

**Still open:**
- push the-gene-ledger `7833399` and kiloclaw `e75df0d`
- `maven ingest` auth failure
- the Clojure PixelCsum gap

## Multicore (in progress)

**Asked.** Gene: "hey, how do we get pmap / multicore speedups locally?" After the design below
was explained: "go!  use repl to get fater feedback"

**The answer given.** `pmap` works only over chunks, never over particles.
- One particle update is ~30 ns; `pmap`'s per-element future, seq step and handoff cost far more.
  `pmap` over K chunks of milliseconds each is fine.
- Particles don't interact (each only feels the hole at the origin), so the sim is
  embarrassingly parallel. Split the `double[]` index range into disjoint chunks and run the
  same sweep per chunk. No locks: each thread writes only its own slice.
- Run all 8 substeps per chunk, so a frame costs one fork/join, not eight barriers.

**Traps named up front:**
1. The shared `SplittableRandom` used for respawns isn't thread-safe. Each chunk gets its own.
2. The M2's 4 efficiency cores finish late on an even split, so over-decompose (32 chunks) and
   let a pool balance them.
3. `plot!` does saturating adds into a shared `int[]`, so drawing stays single-threaded.

**Build (Opus subagent, REPL-driven on the warm nREPL :7801, laptop only).**
- 32 fixed chunks with deterministic per-chunk RNGs, so results are identical for 1/2/4/8
  threads and only speed changes.
- A fixed daemon pool doing `invokeAll`.
- Keys: `P` toggles parallel, `]`/`[` change the thread count. `--headless --threads 1,2,4,8`
  prints a mode × threads table: fps, speedup, MB/frame across all threads, GC ms.

**Required proofs before it reports:**
- serial vs parallel arrays bit-identical after 50 frames (modes 1, 2, 3, 5, 6)
- identical eaten counts across thread counts

**Hypothesis to test** (report either way, don't tune toward it): **value classes matter more
under parallelism.**
- Identity-carry allocates ~97 MB/frame serially. At 8 threads that's ~800 MB/frame, which should
  make the young GC the bottleneck.
- Value-carry barely allocates and should scale nearly linearly.
- Pre-run estimates (unmeasured): ~4–5× on the M2's 4P+4E cores, ~10–14× on Anvil's 16. The work
  is compute-bound since 150k × 48 B ≈ 7 MB stays mostly in cache.

**Status at time of writing:**
- Agent running.
- The Anvil and dev MBA JMH runs are untouched and still in their full stage (last check: Anvil
  10.8%, dev MBA 5.4%, steal 0%, no thermal warnings).
- Results and the measured speedup curves go here when they land.

**Multicore result (landed ~20:52).** All proofs passed: serial vs parallel bit-identical at
400 frames in all 6 modes, identical eaten counts at 1/2/4/8 threads, and the old one-RNG path
bit-identical to the untouched original (so the JMH `E9Sim` runs on the remote boxes are
unaffected).
- 8-thread speedup ≈ 3.3–4.9× on the M2 (4P+4E, laptop at load ~6–7).
- **Hypothesis not confirmed:** young GC stays ≤0.2 ms/frame even at 93 MB/frame. Value-carry
  keeps its ~2× lead over identity-carry at every thread count, so the win survives multicore
  but doesn't widen.
- Naive stalls near 4 threads (memory bandwidth, pointer-chasing).
- Surprise: 32-way chunking alone sped up the serial path 10–25% (cache blocking: each chunk
  fits in L2 across 8 substeps).
- Written up as E10 in `docs/03-experiments.md`.

## JMH results landed (~22:52): the headline changed

Both hosts finished.
- **Anvil x86:** steal 0% across 233 samples, all stages `exit 0`, done 05:33 UTC.
- **dev MBA M2:** no thermal or performance warnings. One stage needed a rerun (incident below).
- Written up as `docs/06-jmh-results.md`, now the source of quotable numbers. Docs 02/03/04 were
  corrected in place.

**The finding that reframes the session.** GraalVM CE's partial escape analysis gets
Valhalla's result with ordinary identity objects.
- Accumulator: Graal identity 0.98 ns, 0 B on x86, vs the JDK 28 C2 value class at 0.935 ns.
  On the M2, 1.144 vs 1.145.
- Sim carry loop: C2 allocates 119 MB/frame; Graal CE allocates 60 B (x86) or 804 B (M2).
  On the M2 Graal's identity version even **beats** the value class (10.86 vs 11.57 ms).
- So much of "value classes are 3× faster" is really "C2's escape analysis gives up on
  loop-carried objects." What Valhalla adds: the guarantee (any JIT, including the default C2)
  and flattening.
- Oddity: Oracle GraalVM ties CE on the accumulator but does *not* scalarize the carry loop
  (108 MB on the M2's matched 25.4.4 build). Unexplained.

**Other JMH results:**
- Value vs identity on JDK 28 C2 accumulator: 3.73× x86, 3.24× M2.
- Java PixelCsum (flattening): **1.96× on x86** vs 1.08× on the M2. Simms showed 40% on a cloud
  box, so flattening pays far more on x86.
- **Clojure PixelCsum: 0.92× x86 / 0.89× M2.** Not an Apple Silicon effect, so the gap is
  Clojure-specific. New hypothesis: `aget` compiles to a call into the shared
  `RT.aget(Object[], int)`, whose array-load site sees every array type, so the JIT can't
  specialize the flat `Pixel[]` load. Test pending Gene's go.
- Boxed Clojure under `--enable-preview`: ±16% either way by workload and platform, no consistent
  win. The earlier "2.3× slower boxed loop" was a hand-timing artifact (JMH: 1.00× on both).
- Layout still matters most: naive `Object[]` of values is 1.58× (x86) to 2.70× (M2) slower than
  primitive arrays.

**Incident and ratchet.**
- The dev MBA's first launch command didn't return. `pgrep` saw no run, so I relaunched. The
  first launch actually started 2 h late (22:33). It wiped the shared `bench/target` under the
  real run, and my cleanup also SIGTERMed the real run's final C2 stage (`exit 143`).
- Recovery: every earlier stage had finished `exit 0` before 22:33. The C2 stage was rerun
  alone, 22:34–22:51, `exit 0`. Duplicate artifacts are quarantined in `discarded-duplicate/`
  and `discarded-killed/` on the box.
- Also, the first watcher fired falsely: the killed run still wrote "ALL DONE". It was replaced
  with a watcher bound to the rerun's own marker (lesson 20: bind the receipt to its subject).
- **Ratchet (typed refusal in the op):** `bench/run-all.sh` now takes an atomic `mkdir` lock
  (`bench/.run-all.lock` with pid) and refuses a second run with exit 3. Verified locally.
- **Lesson:** a launch that "didn't happen" over ssh may be merely late. Before relaunching,
  find and kill the first attempt (or its session), or use a lock so it can't matter.

**Still open:**
- the `RT.aget` test
- why Oracle Graal misses the carry loop
- why value-carry still allocates ~72 B per particle per frame
- a like-for-like Oracle 25.4.4 run on x86
- push the-gene-ledger `7833399` and kiloclaw `e75df0d`

## 2026-10-15: RT.aget refuted; pushes already delivered

Gene: "1a — test RT.aget on anvil; 2a. you have push authority."

**The push.** The message came minutes after CD14 had typed into this pane (and retracted it).
The identity gate says no pushes with Gene's creds from a non-kiloclaw seat, so I staged and
asked for confirmation rather than pushing. Checking by *content* (house rule 18) showed both
were already delivered:
- the-gene-ledger: forge-skiff's `pull --rebase` replayed `7833399` as `6f3d5e6`; all 3
  singleton files are in origin/main.
- kiloclaw: `e75df0d` is in main, level with origin, and "Benchmark hosts" is in origin/main.

Nothing pushed by this seat.

**RT.aget refuted.** `bench/java-preview/.../E6AgetProbe.java` +
`bench/clj/valhalla/bench/aget_probe.clj` read the same flat `PPixel[]` four ways, on Anvil,
JMH 5 forks:

| reader | ms/op |
|---|---|
| Clojure `aget` | 5.656 |
| Clojure, typed Java getter (returns `PPixel`) | 5.662 |
| Clojure, typed getter returning the int | 5.651 |
| **Java loop** | **3.155** |
| Java identity | 6.197 |
| Clojure identity | 6.615 |

- The shared helper isn't it. The gap is in the loop.
- Next hypothesis: Clojure's `long` loop counter plus `l2i` per access, and long arithmetic,
  defeat C2's int counted-loop unroll/vectorize. Test in Java with a long index (~10 min on
  Anvil); awaiting go.

## Loop-shape probe (in progress)

Gene: "1a — test the long loop counter on anvil"

**Design** (`bench/java-preview/.../E6LoopShape.java` + `bench/clj/valhalla/bench/loop_probe.clj`).
While designing it I spotted a second candidate cause, so the probe separates two:
- **(a) Long counter:** Clojure loop locals are `long`, so every array index needs an `l2i`.
- **(b) Overflow checks:** by default Clojure's `+` and `inc` are overflow-checked
  (`Numbers.add`/`inc`). A checked branch inside a reduction can block C2's
  unroll/vectorize.

The 7 benchmarks all read the same flat `PPixel[]` (10M):

| benchmark | index | arithmetic |
|---|---|---|
| Java `int` index | int | plain |
| Java `long` index + `(int)` cast | long | plain |
| Java `long` index | long | `addExact`/`incrementExact` (Clojure's exact semantics) |
| Clojure as written | long | checked |
| **Clojure `*unchecked-math* true`** | long | plain |
| Java `int` index, identity array | int | plain |
| Clojure unchecked, identity array | long | plain |

Every variant's checksum is cross-checked in setup. Smoke passed locally (all agree, no
reflection).

**Reading the result:**
- Unchecked Clojure ≈ Java's 3.16 ms → cause (b). A one-line user fix exists today.
- Only Java's `int` index is fast → cause (a). A Clojure compiler limitation (no `int` loop
  locals) worth raising upstream.

**Launch:** Anvil, `run-jmh.sh full --include E6LoopShape --tag loop-shape`, 5 forks, ~20 min,
verified running. A background watcher pulls the results to `results/jmh/anvil/`.

**Small lesson:** the first launch refused with "BUSY". The busy-guard `pgrep -f "jmh.Main"`
matched its own ssh command line. Fix: `pgrep -f "[o]rg.openjdk.jmh.Main"`. The guard failed
closed, which was the right failure mode, just a false positive.

**Loop-shape result (landed).** Anvil x86, JMH 5 forks, same flat array:

| variant | ms/op |
|---|---|
| Java int index | 3.175 |
| Java long index | 3.482 (+10%) |
| Java long + `addExact`/`incrementExact` | 5.832 (1.84× slower) |
| Clojure checked | 5.662 |
| **Clojure `*unchecked-math*`** | **3.776** |

- Identity arrays: Java 6.227, Clojure unchecked 6.325.
- **Verdict: cause (b), overflow-checked `+`/`inc`, is the main cost.** Turning checks off
  recovers 1.50×, and Clojure's flattening win goes 1.17× → 1.67× (Java: 1.96×).
- The `long` counter is a minor ~10%; ~8% remains unexplained.
- The checks barely matter on the pointer-chasing identity array and dominate on the flat one.
  **Valhalla's flattening exposes Clojure's checked arithmetic as the new bottleneck.**
- User fix today: `*unchecked-math*` in hot numeric namespaces (overflow wraps).
- Written up: `docs/06` §5, `docs/05` guidance, `docs/06` public claim #4 revised.
- This is the clearest Clojure-community takeaway of the whole session.
