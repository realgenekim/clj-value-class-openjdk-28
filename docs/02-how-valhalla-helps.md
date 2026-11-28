# How Valhalla helps, and what actually made things faster

## Identity is a promise the JVM must keep

An ordinary object has **identity**: it is a specific place in memory.
- `new Vec3(1,2,3)` twice gives two *different* objects.
- `==` asks "same address?"
- You can `synchronized` on an object, weakly reference it, or put it in an `IdentityHashMap`.

Keeping those promises means the JVM must usually keep each object as a real heap allocation
(a header plus fields), reached through a pointer.

A **value class** (`value class`, or `defvalue` here) gives up identity. A `Vec3` is *only* its
three numbers, the way an `int` is only its bits.
- `==` compares fields.
- `synchronized` throws `IdentityException`.

The JVM may then represent a value object however is fastest. It has two tools.

## Tool 1: scalarization (values live in registers)

```
identity:  acc ──▶ [hdr|x|y|z]   (heap object, pointer in a register)
value:     acc = (x, y, z)       (three registers, no object)
```

C2 already does this for identity objects through **escape analysis (EA)**, but only when it
can *prove* the object never escapes. That proof breaks:
- at **control-flow merges**: a loop-carried variable (a loop "phi"), or `if/else` branches that
  produce different objects
- at **non-inlined calls**
- at **stores into memory**

Value objects need no proof. They can be scalarized through merges, and they can be passed and
returned in registers even across real calls (the value calling convention).

## Tool 2: flattening (values stored inline)

```
identity Pixel[]:  [ptr|ptr|ptr|...] ──▶ [hdr|argb] [hdr|argb] ...   4 B + 16 B, two places
value    Pixel[]:  [argb+null|argb+null|...]                          8 B, one contiguous run
```

Flattening means less memory traffic, no pointer chasing, and no per-element garbage. **The
catch is the tear-free rule.** JEP 401 value objects are *atomic*: a reader must never see
half of one write and half of another. So HotSpot (JDK 28 EA, measured here) flattens a
**mutable** slot (array element, non-final field) only when payload + null marker fits one
atomic 64-bit access:

| value class | payload | flattened in an array? (measured) |
|---|---|---|
| `Box1 [^int a]` | 32 bits + null marker | ✅ 8 B per element |
| `Pair [^int a ^int b]` | 64 bits + null marker | ❌ pointer |
| `V2f [^float x ^float y]` | 64 bits + null marker | ❌ pointer |
| `Vec3 [^double x ^double y ^double z]` | 192 bits + null marker | ❌ pointer, every store allocates a ~40 B buffered copy |

Not in JDK 28:
- **Null-restricted types** (`Vec3!`), which drop the null marker.
- **Loosely-consistent values**, which explicitly allow tearing in exchange for flat storage.

Until those arrive, arrays of multi-field numeric vectors stay arrays of pointers.

## Scorecard: what made each experiment faster

| Result | Cause | Valhalla? |
|---|---|---|
| Sim **~2× faster** (hybrid vs objects-in-arrays) | Storage moved to `double[]`: no per-step allocation, no pointer chasing. Identity and value **tie**, because the temporaries never cross a merge and EA already removes them. | **No.** It's a data-layout win. |
| Loop accumulator **2.2× faster, 32 → 0 B per iteration** | The vector crosses a loop phi. EA gives up on identity; the value is scalarized. | **Yes**, scalarization |
| Java PixelCsum **≈ +12%** (Simms' slide: +40%) | `Pixel[]` with one `int` is flattened. | **Yes**, flattening |
| Clojure PixelCsum **≈ 0%** | Unexplained. See open questions. | **?** |
| Value objects in `Object[]`: **+25% allocation** | 3 doubles can't flatten; every store buffers a copy slightly larger than the identity object. | Valhalla's limit |

## JMH update: much of the win is escape analysis (see `06-jmh-results.md` §2)

GraalVM's partial escape analysis scalarizes the *identity* versions of the loop-carried
benchmarks just as well as Valhalla does on C2:
- accumulator: 0.98 ns, 0 B on x86, the same as the JDK 28 value class
- sim carry loop: 60 B/frame vs C2's 119 MB

What Valhalla adds:
- a *guarantee* any JIT can rely on, including C2
- flattening, which no JIT can do for identity objects (Java PixelCsum 1.96× on x86)

## Rules of thumb for Clojure today

1. **Store data in primitive arrays** (`double[]` struct-of-arrays). This was the biggest
   speedup measured, and it needs no Valhalla.
2. **Do the math with small value objects.** Readable vector code at array speed. Identity
   objects often do equally well here, thanks to EA.
3. **Value classes beat identity classes where EA fails**: accumulators in `loop`/`reduce`,
   values chosen by `if`, values passed through calls that don't inline.
4. **Arrays of tiny values** (one `int`/`float`, or smaller) can flatten. Anything 64 bits or
   wider can't yet.
5. Measure allocation (`ThreadMXBean.getCurrentThreadAllocatedBytes`), not only time. It shows
   *which* tool kicked in.

## Open questions

- **Why doesn't Clojure's PixelCsum gain?** Same flattened `Pixel[]`, zero allocation in both
  loops, but −8%…+4% versus Java's +12%. Also, Clojure's identity loop (≈5.3 ms) beats Java's
  identity loop (≈7.1 ms), so the two harnesses compile differently. Hypotheses:
  (a) sequentially allocated identity objects sit contiguously, so pointer chasing is cheap;
  (b) Apple Silicon bandwidth/prefetch hides the gap Simms saw on a cloud x86 box;
  (c) Clojure's `long` arithmetic (`bit-and` on a widened int) changes vectorization.
  Next step: JMH, plus `-XX:+UnlockDiagnosticVMOptions -XX:+PrintAssembly` (needs hsdis).
- Does `--enable-preview` alone (boxed `Long`/`Double` becoming value classes) speed up ordinary
  Clojure code that boxes heavily?
