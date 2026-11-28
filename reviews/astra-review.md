Astra reviewed the research, and I cross-checked the harness and raw fork data. **This is share-worthy work, but two discoveries materially change the interpretation: Oracle Graal sometimes succeeds at scalarizing the carry loop, and the value version’s remaining allocation may contain no vector objects at all.** No files were modified.

## 1. Surprises

Ranked by how much they change the story:

1. **Oracle Graal’s x86 average hides two different compiler outcomes.**  
   The reported **65 MB/frame, 19.575 ms** is not a consistent intermediate result. In the [raw Oracle JSON](/Users/genekim/src.local/valhalla-test/results/jmh/anvil/anvil-server-graal-oracle-2026-10-15.json), three forks allocate approximately **108 MB/frame** and run near **21 ms**; two allocate approximately **62 bytes/frame** and run near **17.44 ms**. Oracle *can* eliminate the allocation here. The interesting problem is why compilation succeeds inconsistently.

2. **The unexplained 72 B/particle may be Clojure overhead, not failed value scalarization.**  
   Astra noticed this accounting identity for 150,000 particles and eight substeps:

   | Configuration | Allocation predicted by a simple model | Reported |
   |---|---:|---:|
   | JDK 28 identity | 150k × (18 × 32 B + 72 B) | ≈97.2 MB/frame |
   | JDK 25 C2 identity | 150k × (18 × 40 B + 72 B) | ≈118.8 MB/frame |
   | JDK 28 value | 150k × 72 B | ≈10.8 MB/frame |
   | Oracle’s unsuccessful x86 forks | 150k × 18 × 40 B | ≈108 MB/frame |

   Eighteen matches **two initial vectors plus two carried vectors per substep**. Small differences fit early exits when particles are eaten. This strongly suggests two independently removable allocation sources. It is an inference, but a remarkably specific one.

3. **Graal CE makes the apparent Valhalla scalarization advantage largely disappear.**  
   The accumulator drops from C2’s **32–40 B/iteration** to effectively zero with either values or Graal identity objects. On M2, Graal CE identity carry runs in **10.864 ms**, beating C2 value carry at **11.565 ms**. The distinction between language semantics and compiler capability becomes unusually tangible here. [docs/06 §2](/Users/genekim/src.local/valhalla-test/docs/06-jmh-results.md)

4. **Flattening exposes checked arithmetic as a substantial cost.**  
   On the x86 flat array, unchecked Clojure improves **5.662 → 3.776 ms**, approximately **1.50×**. Java with checked long arithmetic takes **5.832 ms**, supporting the explanation. A storage improvement has moved the bottleneck into language semantics.

5. **Far less allocation does not necessarily mean proportionately less time.**  
   On x86, carry allocation falls roughly **89%**, yet time improves only **1.15×**. Value carry still takes **17.315 ms**, versus **6.850 ms** for value sweep. Dependencies and loop organization can dominate allocation.

6. **The two platforms reverse which benefit looks dramatic.**  
   Carry benefits more on M2: **1.97× versus 1.15×**. Java flattening benefits more on x86: **1.96× versus 1.08×**. “Valhalla speedup” is clearly not one hardware-independent quantity.

## 2. Cool things

**For Clojure:** the [94-line macro](/Users/genekim/src.local/valhalla-test/src/valhalla/defvalue.clj) is an excellent demonstration of language extensibility. It reaches a new JVM representation through the ClassFile API without waiting for a Clojure compiler release. That is a useful prototype, even with its acknowledged AOT and interoperability limitations.

The same-source identity/value kernels are also valuable. They let readers separate:

- Representation and allocation.
- Storage layout.
- Loop organization.
- Arithmetic semantics.
- JIT capability.

**For Java:** the Graal comparison makes a particularly good companion to ordinary Valhalla demonstrations. It shows which improvements an existing optimizing compiler can reproduce and which require changing the representation of escaping data.

**For both communities:** the sequence of corrected hypotheses is worth publishing. Hand timing suggested a boxed-loop regression that JMH overturned; the `RT.aget` hypothesis failed its controlled probe; arithmetic checks explained much of the remaining gap. That investigative narrative is more educational than a collection of favorable speedup numbers.

I would describe the novelty as **a useful cross-language experiment and diagnosis**, without claiming discovery of scalar replacement or flattened arrays themselves.

## 3. Skepticism

### The five public claims

The list in [docs/06](/Users/genekim/src.local/valhalla-test/docs/06-jmh-results.md) needs these qualifications:

| Claim | Assessment |
|---|---|
| Clojure can emit real JEP 401 classes | Supported. Explicitly describe `defvalue` as a prototype for this EA build. |
| Values remove loop-carried allocation, yielding 3.2–3.7× | Supported **for this accumulator**. Avoid generalizing to all loops or whole applications. |
| A better JIT gets the same result; Valhalla makes it a guarantee | First part supported for these kernels. **Allocation elimination is not guaranteed.** The guarantee is the absence of identity semantics, which permits optimizations. |
| Flattening gives Java 1.96× and unchecked Clojure 1.67× | Supported **on the x86 probe**. The checked 1.17× ratio is not the original benchmark’s result and needs that distinction. |
| Preview alone gives no consistent boxed-Clojure speedup | Supported for the five JMH workloads tested. This does not establish that boxed Clojure cannot benefit. |

OpenJDK’s own documentation explicitly discusses warmup allocations, polymorphic limitations, and incomplete optimization of older class files. That is incompatible with an unconditional performance guarantee. [OpenJDK value-object guidance](https://github.com/openjdk/valhalla-docs/blob/main/site/value-objects.md)

### “Solved” is too strong for the original PixelCsum discrepancy

The original x86 Clojure identity measurement is **5.223 ms**; the later checked identity probe is **6.615 ms**—about **27% slower**. Meanwhile, the value measurements remain near **5.66 ms**.

The probes change more than an access method:

- Original: Clojure `deftype IPixel` and macro-generated `Pixel`.
- Probe: Java-defined `IPPixel` and `PPixel`.
- Construction, allocation history, namespace loading, and setup execution differ.

See [E6PixelCsumClj.java](/Users/genekim/src.local/valhalla-test/bench/java/valhalla/jmh/E6PixelCsumClj.java), [E6AgetProbe.java](/Users/genekim/src.local/valhalla-test/bench/java-preview/valhalla/jmh/E6AgetProbe.java), and [value.clj](/Users/genekim/src.local/valhalla-test/bench/clj/valhalla/bench/value.clj).

The arithmetic experiment convincingly explains a large cost on the flat path. It does **not yet explain why the original identity path was so much faster**.

Also, `E6LoopShape` does not measure checked identity itself: the displayed **1.17×** comparison imports that baseline from the preceding probe.

### JMH improves measurement; it does not eliminate experimental confounds

- **Profile pollution:** separate JMH forks prevent ordinary contamination between benchmark methods. However, setup calls several checksum implementations over ten million elements, enough to influence compilation before measurement. “Fresh fork” does not mean “unconditioned profile.”
- **Statistics:** narrow CIs describe repeatability under the chosen conditions. They do not capture systematic setup differences, temperature drift, or two distinct compilation outcomes. Oracle’s x86 result demonstrates why per-fork reporting matters.
- **Platforms:** these are two machines, with different CPUs, operating systems, memory systems, and environments—not a controlled experiment isolating ISA. Zero CPU steal does not prove absence of shared-cache or memory interference. No thermal warning does not prove constant clock frequency on a fanless M2.
- **Compiler comparisons:** C2 versus CE on the same CE runtime is a strong control. Oracle x86 uses a mismatched build. JDK 25 versus 28 also changes runtime behavior and object size: **40 versus 32 B** for the identity accumulator.
- **Evolving simulation state:** fixed-duration warmup advances faster configurations through more simulated frames. Establish stationarity or use identical fixed-frame batches before assigning every difference to compilation.

### Several documentation claims need correction

- [docs/05](/Users/genekim/src.local/valhalla-test/docs/05-when-to-use-value-classes.md) still reports the discredited **2.3× boxed-loop regression**.
- Its “allocation → 0” description improperly groups accumulator and carry results.
- “Value-carry is not fully scalarized” is unproven without allocation attribution.
- [docs/04](/Users/genekim/src.local/valhalla-test/docs/04-roadmap-and-ceiling.md) treats primitive-array performance as a universal ceiling and future array-of-structs performance as equivalent. Neither follows automatically.
- Its bandwidth arithmetic is inconsistent: **200k × 48 B = 9.6 MB**. Reading and writing six doubles is **96 B/particle**, giving 19.2 MB of logical traffic.
- Its SIMD and multicore forecasts are hypotheses, not measured consequences of Valhalla.
- Carry and sweep are not strictly the same simulation schedule: [viz.clj](/Users/genekim/src.local/valhalla-test/src/valhalla/viz.clj:115) explicitly says eaten carry particles sit out the remaining substeps. This does not invalidate identity-versus-value carry, but weakens an exact sweep-versus-carry causal comparison.
- The current identity-only copy has different function signatures from current `viz.clj`. Benchmark receipts should identify source commits, not assume the present checkout reproduces the historical compiled shape.

## 4. Unexplained results

### (a) The remaining approximately 8% Clojure–Java gap

**Observation:** unchecked Clojure takes **3.776 ms**, versus Java-long’s **3.482 ms**: approximately **8.4%**.

Plausible mechanisms include different bounds-check elimination, unrolling, casts, helper inlining, safepoint placement, or register allocation. One outer `IFn` call is an unlikely explanation for a roughly 0.294 ms difference across ten million elements.

**Cheapest discriminating experiment:** inspect bytecode and compiled loops, then change one difference at a time in Java to match Clojure. Look first for surviving range checks and different unroll factors.

A subtle confound: Java-int uses an **int mask expression**, while Java-long widens before a **long mask**. Thus the reported “10% long-counter penalty” changes both index and expression shape. Separate those dimensions before presenting it as the cost of missing `int` locals.

### (b) Oracle Graal versus CE scalarization

**Corrected observation:** Oracle fails consistently on the M2 run, but succeeds in **two of five x86 forks**.

That makes profile-sensitive inlining, compilation timing, phase ordering, or graph-size thresholds more plausible than a categorical missing capability.

**Cheapest next experiment:** capture compilation/inlining logs and per-fork allocation for Oracle’s x86 carry benchmark until there is one successful and one unsuccessful compilation. Compare the same hot method across those outcomes. Do not average them first.

Then simplify the kernel by removing respawn and its cold branch. If the outcomes become stable, restore features individually. Repeat on the matched M2 builds; resolve the x86 version mismatch before making an edition-wide claim.

### (c) The remaining 72 B/particle/frame

**Leading hypothesis:** value vector allocations are eliminated, leaving a separate allocation generated by the surrounding Clojure code. A compiler-generated closure associated with the nested loop is a candidate, not an established attribution.

**Cheapest experiment:** vary substeps over **1, 2, 4, 8, 16**, initially with respawning disabled, and measure bytes per particle.

Predictions:

- JDK 28 identity: approximately **72 + 32 × (2 + 2S)** bytes.
- JDK 25 C2 identity: approximately **72 + 40 × (2 + 2S)** bytes.
- Value: approximately **72 bytes**, independent of `S`.

A constant value allocation supports per-particle overhead; a rising value allocation implicates work inside the substep loop. An allocation profile identifying classes and stacks should accompany this small sweep.

### (d) Platform differences

**Carry:** the x86 value version and allocation-free Graal CE identity version both take approximately **17.2 ms**. This supports a substantial non-allocation floor, plausibly the dependent sqrt/divide chain. M2 reaches approximately **11 ms** once allocation is removed.

**Cheapest test:** add a primitive-local carry implementation with identical loop nesting and respawn behavior. Then interleave **2, 4, or 8 independent particles** inside the carry loop. Improvement without allocation changes would support latency hiding as the explanation.

**PixelCsum:** possible causes include generated-code differences, load throughput, null-marker handling, prefetching, and cache/memory behavior. The tiny M2 flattening benefit does not by itself establish that pointer chasing is cheap there.

**Cheapest test:** add `int[]` and `long[]` controls and sweep array sizes across cache boundaries on both machines. A simple primitive control reveals whether M2’s approximately 6 ms flat scan is near its practical scan limit or contains avoidable code-generation overhead. Counterbalance run order and record clocks/temperature.

## 5. Ideas

### Falling sand is promising—with tighter controls

Its central advantage is sound: **cell state survives in arrays between frames**, so local escape analysis cannot simply erase the whole world. Typed flattened storage addresses a problem Graal’s successful temporary scalarization does not solve.

But I would change the proposal:

- **Do not assume 24 B for identity cells.** Measure object size, reference-array storage, and retained heap under each runtime’s header configuration.
- **Verify the actual Cell layout.** Four payload bytes make flattening plausible under the stipulated 64-bit atomic-access limit; field padding and null encoding still need measurement.
- **The current macro lacks `byte` and `short` support.** Its `field-desc` falls back to `Object` for unsupported tags. The proposed declaration would not produce the intended four-byte primitive payload.
- **Packed `int[]` is an essential control.** At four bytes/cell it can be denser than nullable flat values at eight. Values need not beat packed integers to demonstrate a useful abstraction/performance tradeoff.
- **Avoid a weak identity baseline.** Include mutable identity cells as a separate practical alternative, and preserve unchanged immutable cells instead of gratuitously recreating them.
- **Use deterministic update rules and identical scheduling.** Sand movement conflicts, randomness, and branch-heavy material rules can obscure the representation effect.
- **Measure multiple sizes and active fractions.** One four-million-cell point may accidentally emphasize a particular cache boundary.

At four million cells, the projected storage is approximately **32 MB for flat values versus 16 MB for packed integers**, before double buffering. Those are hypotheses to verify, not implementation-independent guarantees.

### A cleaner first demonstration

I would build **a double-buffered heat/chemical lattice** before full falling sand: two 16-bit quantities in one 32-bit cell, updated from neighboring cells with bounded integer arithmetic.

Compare immutable identity, value, packed `int[]`, and primitive SoA; add a mutable identity alternative where semantics permit. Keep arithmetic cheap, maintain escaping arrays between timesteps, and validate identical outputs.

This produces a clearer test of durable storage than the sqrt/divide-heavy particle simulation.

A complementary experiment is a large immutable cell world with **shuffled or indirect access**. That tests locality and indirection beyond a friendly sequential scan.

The defensible promise is: **a representation advantage that ordinary local escape analysis cannot supply for escaping identity arrays**. Do not promise a wall-clock victory over every JIT and every alternative before measuring it.

## 6. Clojure-specific opportunities

1. **Develop `defvalue` as a constrained numeric library facility first.** Add unsupported-tag rejection, byte/short support, deliberate equality semantics, and a documented compilation/AOT story.

2. **Consider `deftype ^:value`, but treat it as a semantic feature.** It needs rules for mutable fields, interfaces, constructors, equality, hashing, and supported classfile versions—not merely different flags.

3. **Investigate primitive `int` induction variables and range-aware compilation.** The measured Java gap motivates exploration, though the current experiment does not isolate index width perfectly. Bounds-derived loops could potentially avoid unnecessary overflow checks without changing general Clojure arithmetic semantics.

4. **Provide explicit numeric-kernel policies.** Local unchecked operations or clearly scoped kernel compilation are preferable to broadly changing arithmetic defaults. This checksum has provable bounds; arbitrary application arithmetic does not.

5. **Explore specialized collections backed by typed arrays.** Existing `Object[]` persistent structures will not automatically gain inline storage. A specialized immutable collection could share unchanged typed leaf arrays while flattening their elements.

6. **Make old-JDK fallback an explicit compatibility contract.** Falling back to `deftype` preserves neither `identical?` nor automatically the same equality/hash behavior. Isolate the modern emitter so older JDKs do not load its ClassFile API dependencies, and expose which representation is active.

7. **Test preview-aware caller bytecode.** OpenJDK notes that older class files referencing migrated values may optimize less fully. Clojure’s older emitted classfile format is therefore worth a controlled experiment, not a presumed diagnosis. [OpenJDK guidance](https://github.com/openjdk/valhalla-docs/blob/main/site/value-objects.md)

## 7. The one-paragraph stories

**For a Clojure audience:**  
Clojure can already create real Valhalla value classes with a small macro and no compiler patch. In our JMH experiments, a loop-carried vector accumulator ran 3.2–3.7× faster on C2 with effectively no per-iteration allocation—but Graal CE achieved essentially the same result with ordinary identity objects. The more distinctive opportunity is compact typed storage. On our x86 machine, unchecked Clojure obtained a 1.67× benefit from flattened pixel arrays; checked arithmetic had been hiding much of that gain. The practical lesson is to examine layout, arithmetic, and loop shape together. Value classes expand what readable numeric code can do, while leaving plenty of work for the compiler and library design.

**For a Java audience:**  
These Clojure experiments separate two benefits often bundled together as “Valhalla performance.” Scalarization can sometimes be reproduced by a better JIT: Graal CE removes allocations that C2 retains for loop-carried identity objects. Flattening changes the storage of escaping data, producing a 1.96× Java pixel-scan improvement on our x86 host, though only 1.08× on M2. The most revealing findings are in the details: Oracle Graal’s x86 average hides successful and unsuccessful scalarization across forks, and the value simulation’s residual allocation may be unrelated to its vector objects. Value semantics broaden optimization opportunities; precise attribution still requires inspecting allocations, compiled code, and individual forks.