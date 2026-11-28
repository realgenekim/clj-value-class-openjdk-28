# Should we use value classes and the JDK 28 EA? Guidance

*Written 2026-10-14 from this repo's measurements (E1–E9). Timeline items are estimates.*

## The verdict

1. **Production: not yet.** Value classes are a *preview* feature in a JDK that ships in March 2027.
2. **Learning, prototyping, and compatibility testing: yes, now.** That's what this repo does.
3. **When they're final: yes, for small immutable domain/numeric types**, but expect gains only
   in specific code shapes, not across the board.

## Why not in production yet

- **Preview class files are tied to one JDK release.** A class file marked 72.65535 runs only on
  JDK 28 with `--enable-preview`. JDK 29 will refuse it, so every library you ship would need
  recompiling for each release.
- **Early-access builds are not supported builds.** Expect crashes and performance changes from
  one build to the next. Simms himself calls these "a very far-fetched example".
- **The semantics may still change** between previews: syntax, the strict-field rules, how
  `==` behaves.
- **`defvalue` here is a teaching hack**: no AOT, no methods or interfaces, and the classes exist
  only in memory.
- **The final release date is a guess.** Previews usually run for one or more releases. My
  guess is JDK 29–30 (late 2027–2028) at the earliest; treat that as unverified.

## When value classes help (measured)

| Code shape | Example | Measured gain |
|---|---|---|
| A value crosses a **loop phi** (accumulator, iterative state) | E3 accumulator; E9 carry modes | **2.0–2.2×**, allocation → 0 |
| **Tiny values in big arrays**, payload ≤ 32 bits | `Pixel[]` with one `int` (E6) | +12% in Java (Simms: +40%) |
| A value crosses a **branch merge** or a **non-inlined call** | `(if c (v+ a b) (v* a k))` | expected, not measured here |

## When they don't (measured)

| Code shape | Why | Measured |
|---|---|---|
| Temporaries inside a single loop iteration | Escape analysis already removes identity temporaries | tie (E5, E8, E9 sweeps) |
| **Multi-field values stored in arrays or fields** | No inline storage above 64 bits (tear-free rule) → each store makes a heap copy | +25% allocation, no speedup (E2) |
| **Values inside Clojure collections** | Persistent vectors and maps hold `Object` references | no change expected |
| **Boxed-number Clojure code** (`Long`/`Double` as value classes) | `Object`-typed boundaries still buffer, and `==` gets dearer | no consistent effect, ±16% by workload and platform; the earlier "2.3× regression" was a hand-timing artifact (`06` §3) |

## Don't use them when the thing has identity

- It's mutable, or has a lifecycle: a connection, an entity, a cache entry.
- Code `locking`s on it, holds it in a `WeakReference`, or keys an identity map with it.
  These throw `IdentityException`.
- Code uses `identical?` (or `==` in Java) to mean *this exact instance*: sentinels, interning,
  "seen" sets. Under value semantics two equal values are `identical?`.

## How to decide, in order

1. **Measure allocation first** (`ThreadMXBean.getCurrentThreadAllocatedBytes`) as well as time.
   If the hot path doesn't allocate, value classes have nothing to remove.
2. **Fix the layout and loop order first.** Primitive arrays and sweeping independent elements
   gave this repo's biggest wins (~3× in E2/E8; ~2.5× in E9), with no Valhalla at all.
3. **Then use value classes where the remaining code needs objects that cross loops, branches or
   calls.** That's where they beat identity classes 2×.
4. **For arrays, keep the value small** (≤ 32-bit payload) until null-restricted and
   loosely-consistent values arrive (see `04-roadmap-and-ceiling.md`).
5. **Never decide from one run.** Sweep-mode results flipped order between runs here (E8/E9).
   Use fresh JVMs, alternating configurations, and preferably JMH.

## For Clojure specifically

**Do now:**
- **A compatibility CI job on the JDK 28 EA with `--enable-preview`.** This is the most useful
  thing to do today.
  - Under preview, `Long`, `Double`, `Integer`, `Optional` and `java.time.*` are value classes.
  - So `(locking some-boxed-number ...)`, `WeakHashMap` keyed by `LocalDate`s, and
    `identical?`-based caching can break in existing libraries.
  - Catch those before 2027.
- **Use `defvalue`-style types only in isolated numeric kernels**, to learn and prototype, never
  in published libraries.

- **In hot loops over value arrays, use `(set! *unchecked-math* true)`** (or explicit
  `unchecked-add`/`unchecked-inc`). Measured: 1.50× faster on a flat array, which takes the
  flattening win from 1.17× to 1.67× (`06-jmh-results.md` §5). Overflow then wraps silently, so
  only do this where values are bounded.

**Later, when final:**
- Expect wins in numeric code with small vector, complex or interval types used in `loop`/`recur`
  and `reduce` accumulators.
- Expect little from idiomatic collection-heavy code unless Clojure's runtime gains
  primitive-specialized paths.
- First-class support would need the Clojure compiler to emit value classes, for example a
  `deftype ^:value`.

**Don't expect:**
- A free speedup from the flag alone (E7).
- Inline storage in persistent data structures.

## Which JIT / GraalVM distribution to use (measured)

Graal's partial escape analysis can give **identity** objects the scalarization benefit that value
classes give on C2, with no Valhalla and on today's LTS JDK. But in our runs only one distribution
did it *reliably* (`06-jmh-results.md` §2, per-fork data):

| JIT / distribution | sdkman id | accumulator (vector through `loop`) | black-hole carry loop (app mode 5) | verdict |
|---|---|---|---|---|
| HotSpot C2 (default JVM) | any `*-open`, `*-tem` | 40 B/iter, ~3.5 ns | 119 MB/frame | allocates; this is what value classes fix |
| **GraalVM CE 25.4.4.1** (JDK 25.0.4) | `25.4.4.1+1-graalce` | **0 B, ~1.0 ns, 10/10 forks** | **~0 B, 10/10 forks**: 17.2 ms x86 (= C2 value), 10.9 ms M2 (beats C2 value) | **recommended** |
| Oracle GraalVM 25.4.4 (JDK 25.0.4) | `25.4.4+1-graal` | 0 B, 5/5 forks (M2) | **0/5 forks** (M2: 108 MB) | unreliable on this kernel |
| Oracle GraalVM 25.0.4+7 (x86 Linux) | Oracle "latest 25" download | 0 B, 5/5 forks | **2/5 forks** (bimodal: 0 MB or 108 MB) | unreliable on this kernel |

**Recommendation for Clojure numeric code today:**
1. **Use GraalVM CE 25.4.x** (`sdk install java 25.4.4.1+1-graalce`, then answer "n" to "make
   default"; run with that `JAVA_HOME`). Graal is the JIT by default there; there's no flag to set.
2. **Verify, don't assume.** Check allocation with JMH `-prof gc` (`gc.alloc.rate.norm`) and look
   at *per-fork* results. Oracle GraalVM's average hid two different compiler outcomes.
3. **Compare against C2 on the same build** with `-XX:-UseJVMCICompiler`, so only the JIT differs.

**Caveats:**
- This is two kernels on two machines.
- Oracle GraalVM normally *adds* optimizations over CE. Its failure here looks like a compilation
  outcome that depends on profiles or timing (inlining, phase order, graph size), not a missing
  capability. Treat "CE is better" as specific to these shapes until it's reproduced more widely.
- Graal didn't change the sweep modes much (±1% x86; ~6–9% faster on the M2).
- **Graal can't run JDK 28 value classes yet**: there's no JVMCI build for the JDK 28 preview. So
  today the choice is either Graal + identity objects (on JDK 25 LTS) or C2 + value classes (JDK 28
  EA preview, not for production).
- **Flattening** (inline arrays of tiny values) is Valhalla-only. No JIT does it for identity
  objects.

## The JDK 28 EA itself

- **Fine** to install side by side for experiments. `run28` uses it only when asked, and the
  sdkman default stays at 27.
- **Not** as the default JDK, and **never** for anything deployed.
- Record the exact build (`28-ea+19-1485`) with every measurement. EA builds change often, and
  numbers from one build don't carry over to the next.
