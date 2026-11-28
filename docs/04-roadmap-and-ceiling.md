# What's still coming from Valhalla, and the ceiling

*Status as of 2026-10-14. JDK 28 (March 2027) previews JEP 401 value classes. Everything below
is future work, and the estimates are reasoning, not measurements. Mark them as measured when
they are.*

## The ceiling, first

**Valhalla doesn't make code faster than hand-written primitive arrays. It lets nice
abstractions run *as fast as* them.** "Codes like a class, works like an int."

In our sim the hand-written `double[]` loop (≈0.67 ms/step for 200k particles) *is* that ceiling,
and the hybrid design (arrays for storage, small vector objects for the math) already reaches it
today (see `03-experiments.md` E5). Anything beyond it comes from **other** projects that
Valhalla unblocks.

## The rest of Valhalla, in rough order

### 1. Null-restricted types: `Vec3!`
A slot declared non-nullable needs no null marker. Today a nullable value is stored inline
only when *payload + null marker* fits one atomic 64-bit access (measured: 1 int yes; 2 ints,
2 floats, 3 doubles no). Without the marker:
- 64-bit payloads (`Pair` of ints, `V2f` of floats) can be stored inline.
- 3 doubles still can't, because 192 bits is too big for one atomic access.

### 2. Loosely consistent values: opting into tearing
The class gives up JEP 401's tear-free guarantee (a reader may see fields from two different
writes). In exchange, values of **any size** can be stored inline: `Vec3[]` becomes 24 bytes of
doubles per element, back to back, the way C stores an array of structs.

**This is the one our sim needs.** Expected effect on E2 (value objects in arrays):

| | today (measured) | with tearable `Vec3!` (estimate) |
|---|---|---|
| ms/step | 1.34–1.57 | ≈ 0.67, the hand-written array speed |
| alloc/step | 16 MB | 0 |

That is idiomatic code (`(v+ p (v* v dt))` over a `Vec3[]`) at hand-written speed, with no
manual splitting into `double[]`s.

### 3. Generic specialization ("parametric JVM")
Today generics erase to `Object`, so `ArrayList<Vec3>` or `HashMap<K, Vec3>` hold references
and values in collections are always pointers. Specialization would let collections store
values inline. Furthest away and least certain.

### 4. Value-class boxes: already in JDK 28 with `--enable-preview`
`Integer`, `Long`, `Double`, `Optional` and `java.time.*` become value classes. I expected this
to be Clojure's broadest free win. **Measured (E7 in `03-experiments.md`): it isn't, today.**
- Boxing allocation was unchanged in 7 of 8 idiomatic workloads. Clojure moves numbers through
  `Object`-typed boundaries, and a value object in an `Object` slot is still a 16 B heap copy.
- Under JMH the results move ±16% in either direction by workload and platform, with no
  consistent win. The earlier "2.3× slower boxed loop" was a hand-timing artifact (`06` §3).
- Simms (≈12:23) relays ~20% on a Java tool heavy in `Integer`. Java code with concrete
  `Integer` types and inlined paths can benefit; Clojure's `Object`-typed runtime mostly can't.
- Getting this win for Clojure would mean runtime changes (more primitive-specialized paths, and
  avoiding `==` on boxed numbers in hot code), not just the flag.

## Unblocked by Valhalla: the real ceiling raise

### 5. The Vector API (SIMD)
It has been in incubation for many JDK releases, explicitly waiting for Valhalla so `Vector`
types can be value objects. It processes a whole register of numbers per instruction:

| hardware | doubles/instruction | floats/instruction |
|---|---|---|
| Apple Silicon NEON (128-bit) | 2 | 4 |
| x86 AVX2 (256-bit) | 4 | 8 |
| x86 AVX-512 | 8 | 16 |

Our sim is mostly compute-bound: a `sqrt` and a divide per particle. A rough check: 200k
particles × 48 B read+written ≈ 19 MB per 0.67 ms step ≈ 29 GB/s, well below this machine's
memory bandwidth. So expect roughly **2–4× beyond the hand-written arrays** on this Mac.

### 6. Multithreading (no Valhalla involved)
Particles are independent, so splitting the arrays across cores gives about ×cores.

## Speed ladder for this sim (rough, unmeasured past the first two rows)

| step | speed vs naive (objects in `Object[]`) |
|---|---|
| naive identity objects | 1× (measured) |
| JDK 28 value classes in the same layout | ≈1× (measured; more allocation) |
| hybrid / hand-written `double[]` (today, any JDK) | ≈2.2× (measured) |
| Valhalla complete: inline `Vec3![]`, idiomatic code | ≈2.2× (should equal hand-written) |
| + Vector API, float32 | ≈5–8× |
| + all cores | ≈30–60× |

## The Clojure catch

Clojure's persistent vectors and maps are trees of `Object[]`. They will hold references
forever, so inline storage never reaches them unless Clojure adds specialized collections.
Clojure's Valhalla payoff will come from:

1. **Value boxes** (item 4): measured as no win today (E7). It needs Clojure runtime changes, not just the flag.
2. **Scalarization in hot loops** (`loop`/`recur` accumulators): measured at 2.2× in E3.
3. **Value types over primitive arrays** in numeric libraries (like `defvalue` here). One day
   that could be `deftype ^:value` in the compiler, which needs Clojure to emit preview class
   files (72.65535), drop `ACC_IDENTITY`, mark fields strict, and assign them before
   `super()`.
4. **Vector API wrappers** once SIMD lands, for the numeric code that needs the real
   ceiling raise.
