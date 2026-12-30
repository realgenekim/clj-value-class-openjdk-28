# How Clojure could reach a GPU

**Clojure ran one 32-bit black-hole step on the Ryzen’s integrated GPU.** We called OpenCL through Java’s Foreign Function & Memory API. Babylon itself has since run from Java, see [09](09-babylon-gpu.md). Calling it from Clojure, as proposed below, is still to do. The [4.8× speedup](07-blackhole-vectors.md) came from the CPU. The Mac and an Nvidia L4 have since run many steps a call from Clojure, see [09](09-babylon-gpu.md#nvidia-l4-and-apple-m2).

## Direct OpenCL from Clojure on the Ryzen

Two small checks on 30 December 2026 used the working Java 28 runtime with [Clojure FFM bindings](../src/valhalla/opencl.clj). No Babylon build was involved. The driver warned that the patched Mesa libclc was absent. Compare every result on this stack with a reference, even if an earlier run passed.

The [runner](../src/valhalla/gpu.clj) requires a GPU. Rusticl’s device name contains “Processor” because the GPU is integrated. For each launch the runner checks the GPU device type, the device on the command queue, the queue on the kernel event, the command type and completion status. The [event and comparison records](../results/blackhole/opencl.edn) include driver identity and device timestamps expressed as elapsed nanoseconds.

**Addition.** All 257 sums in [add.cl](../src/valhalla/add.cl) matched the CPU. Corrupting a copy of the final result by one made the same comparison flag index 256. The device reported 0.02664 ms for the kernel. A first call including transfers and waiting took 6.01 ms.

**One simulation step.** The [orbit kernel](../src/valhalla/orbit.cl) updates six float arrays with one work item per particle, using the benchmark’s softened horizon and a time step of 0.0002. For this test indices 0, 7 and 199999 start at the origin. The GPU flags crossings. The CPU checks those flags and replaces the three particles in index order because each seed depends on prior hits.

Every one of 200,000 flags matched. Comparing all 1,200,000 output components with `:simd32` gave exact positions. Of 600,000 velocities, 35,114 components differed in their low bits. The largest absolute error was 1.1921 × 10⁻⁷, below the 2 × 10⁻⁶ limit set for this step. The largest count of differences came from z velocity (34,888), with maximum absolute error 2.183 × 10⁻¹¹. OpenCL division and square root can round differently. This check does not isolate the cause or predict long-run drift.

| Included in the one-shot measurement | Elapsed |
|---|---:|
| GPU kernel event | 0.223 ms |
| Upload, dispatch, synchronization and readback | 8.809 ms |
| Same plus CPU hit check and ordered respawn | 20.477 ms |

The rows overlap. The host transferred 5.6 MB each way, including a sentinel-filled flag buffer. These first-call figures exclude context setup, program build, buffer allocation and the final component comparison. They include first-use overhead inside the measured calls. The [earlier CPU numbers](07-blackhole-vectors.md) are warmed runs with no hits. A single GPU step is a correctness check and cannot establish a speedup.

To repeat on 64-bit Linux with a working OpenCL GPU, use the machine’s normal GPU access and scheduling rules. Run the second command only if the first succeeds.

```sh
./run28 -J--enable-native-access=ALL-UNNAMED -M:valhalla -m valhalla.gpu add &&
  ./run28 -J--enable-native-access=ALL-UNNAMED -M:valhalla -m valhalla.gpu orbit
```

## How the proposed Babylon bridge would work

Clojure would prepare inputs, call a static Java method and check the returned data. Babylon’s `javac` preserves a model of Java code marked `@Reflect`. HAT (Heterogeneous Accelerator Toolkit) can translate that model into OpenCL for a selected device. A normal Clojure `defn` bypasses `javac`, so keep the dispatch lambdas and the kernel in Java too.

Here is the proposed ten-line Java core inside a class called `GpuAdd`. This is an uncompiled sketch following the [OpenJDK nbody example](https://github.com/openjdk/babylon/tree/code-reflection/hat/examples/nbody). It uses `GIX()` for the index of the current GPU work item. Pin one Babylon revision before using it, since older examples pass a context object instead.

```java
@Reflect public static void add(int n, F32Array a, F32Array b, F32Array out) {
    int i = GIX();
    if (i < n) out.array(i, a.array(i) + b.array(i));
}
@Reflect public static void dispatch(ComputeContext cc, int n, F32Array a, F32Array b, F32Array out) {
    cc.dispatchKernel(NDRange.of1D(n), () -> add(n, a, b, out));
}
public static void run(Accelerator acc, int n, F32Array a, F32Array b, F32Array out) {
    acc.compute((@Reflect Accelerator.Compute) cc -> dispatch(cc, n, a, b, out));
}
```

The proposed Clojure call is `(GpuAdd/run acc (int n) a b out)`. Setup would select the OpenCL GPU explicitly and allocate three HAT `F32Array` buffers of at least `n` elements with that accelerator. Keep ordinary Clojure collections on the host.

**Proof of execution.** Start with 257 pairs of small whole numbers exactly representable as floats. Prefill the output with a sentinel, wait for completion and read it back. Check every element against CPU addition and verify a deliberately wrong subtraction fails. Record the selected device, the OpenCL queue’s device and a completed kernel event or equivalent backend trace for this dispatch. HAT also supports Java execution. Correct output alone leaves the GPU claim unverified.

## Three routes

| Route | What we would write | When to use it |
|---|---|---|
| Java bridge through [Babylon and HAT](https://github.com/openjdk/babylon/tree/code-reflection/hat) | The methods above plus accelerator and buffer setup | First choice to test Babylon. Keep the rest of the application in Clojure. |
| Construct a Babylon model in Clojure | Emit typed operations, control flow and buffer access, then find or build a way to pass that model to HAT | Research option if many Clojure kernels justify compiler work. Direct ingestion of a hand-built model by HAT is unverified. |
| OpenCL through [Panama’s Foreign Function & Memory API](https://docs.oracle.com/en/java/javase/25/core/calling-c-library-function-foreign-function-and-memory-api.html) | Bind the native OpenCL calls, write the kernel in OpenCL C, manage buffers, events and cleanup | Shorter route to testing the GPU on the current JDK. It would leave the Babylon question open. |

## What the Mac needs

1. **Check the GPU first.** [Apple documents OpenCL as deprecated but available on Apple Silicon GPUs](https://developer.apple.com/documentation/apple-silicon/porting-your-macos-apps-to-apple-silicon). Confirm the actual GPU and OpenCL version. Plan on 32-bit floats given [Apple GPU arithmetic limits](https://metal.juliagpu.org/stable/development/troubleshooting/). Query [`CL_DEVICE_DOUBLE_FP_CONFIG`](https://registry.khronos.org/OpenCL/specs/unified/html/OpenCL_API.html#clGetDeviceInfo) on the selected device. Zero rules out OpenCL doubles. Keep double precision on the CPU.
2. **Keep the JDKs separate.** A future Mac trial needs a matching arm64 Babylon JDK and HAT from one revision. For a source build, check that revision’s boot JDK, Xcode command line tools, Maven, CMake and any required `jextract` targets against the [HAT instructions](https://github.com/openjdk/babylon/tree/code-reflection/hat). Use a separate shell and the revision’s OpenCL launch settings. Leave `run28` on the working JDK.
3. **Check value classes independently.** Babylon’s [version file](https://github.com/openjdk/babylon/blob/code-reflection/make/conf/version-numbers.conf) lists JDK 28 and class-file major 72. That matches the major version in [`defvalue`](../src/valhalla/defvalue.clj). It does not establish support for this preview. On the exact Babylon runtime, enable preview and check [`valhalla.probe`](../src/valhalla/probe.clj) for `isValue` and `IdentityException` on locking. Until that passes, keep the addition test in a standalone Clojure namespace without simulator imports.

[Juan Fumero’s talk](https://www.youtube.com/watch?v=_1fi5GaWXxY&t=1158s) introduces code reflection at 19:18 and shows the kernel and dispatch around 24:35–25:52. The matrix results in that talk do not predict particle simulation speed.
