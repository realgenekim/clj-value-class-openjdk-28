# How Clojure could reach a GPU

**Start with a Java method that adds two arrays of floats. Call it from Clojure and check every result.** That would answer the first question about Babylon without moving the simulator. The [4.8× speedup](07-blackhole-vectors.md) came from the Ryzen CPU. We have no GPU timings and no Mac measurements.

## What crosses the language boundary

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

## Only after addition works

Try one step with six float buffers, one work item per particle. Compare against `:simd32`, report maximum component errors and check which particles fell in. Have the GPU flag hits and let the CPU respawn them in index order for the first comparison. The benchmark seed depends on earlier hits and the live window has a random stream per chunk. Include transfers, synchronization and readback in elapsed time. Report first-use compilation separately.

This is a proposal. No GPU kernel was run for this page. The local setup notes now report that an administrator enabled OpenCL and the integrated GPU appeared in the device list without double precision. That listing leaves kernel execution and access from this session unverified.

[Juan Fumero’s talk](https://www.youtube.com/watch?v=_1fi5GaWXxY&t=1158s) introduces code reflection at 19:18 and shows the kernel and dispatch around 24:35–25:52. The matrix results in that talk do not predict particle simulation speed.
