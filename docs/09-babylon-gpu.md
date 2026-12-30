# The black hole on a GPU through Project Babylon

**Babylon works here.** One simulation step written in Java, marked `@Reflect` and dispatched through [HAT](https://github.com/openjdk/babylon/tree/code-reflection/hat), ran on a GPU and agreed with the same step in plain Java. Whether the GPU is worth it depends on how much work goes into each call.

Time for **one step**, 32-bit numbers, Ryzen 9 7950X3D and its small integrated GPU:

| Where it runs | 200,000 particles | 2,000,000 particles |
|---|---:|---:|
| GPU through Babylon, 1 step a call | 1.56 ms | 15.6 ms |
| **GPU through Babylon, 100 steps a call** | **0.040 ms** | **0.31 ms** |
| CPU vectors in Clojure, one core, 1 step a call (`:simd32`) | 0.075 ms | |
| CPU vectors in Java, one core, 100 steps a call | 0.143 ms | 5.1 ms (not explained) |
| **CPU vectors in Java, all 16 cores, 100 steps a call** | **0.031 ms** | **0.31 ms** |

So the small GPU beats one core and roughly equals all sixteen, once it gets enough work in a call. An Apple M2 (CPU) and a rented Nvidia L4 are to follow in [`results/babylon`](../results/babylon). The CPU code for 100 steps is simple: it works on one vector at a time and waits for each square root, so it can probably be made faster.

The simulator's own modes, 64-bit, one core, 200,000 particles: value classes 1.53 ms, plain arrays 0.81 ms, vectors 0.17 ms.

## What we learned

1. **A GPU call has to be paid for.** With one step a call the small Ryzen GPU loses clearly. With 100 steps a call the same GPU needs about 1/40 of the time for a step. We did not take the cost of a call apart: it grows with the number of particles, so it is not only a fixed start.
2. **One GPU thread for each particle is right for this problem.** Particles do not look at each other. The tile and tensor models in [Juan Fumero's talk](https://www.youtube.com/watch?v=_1fi5GaWXxY) speed up matrices and have nothing to offer here.
3. **Memory layout still decides.** The simple cosine similarity, one GPU thread for each row, is right and very slow on this GPU: about 10 ms for 2,000 rows, against 0.08 ms on one CPU core with vectors. We suspect the order of the memory accesses and have not proven it.
4. **The live window would gain little.** Drawing takes about 2.7 ms of a frame, so even free arithmetic could not lift it much above 370 frames a second.
5. **AVX-512 against AVX2** on one core, cosine similarity: 0.085 against 0.096 ms (2,000 rows), 3.7 against 4.2 ms (50,000 rows). Vectors at all are the large gain, their width a small one.
6. **More threads can be slower.** With 32 threads on 16 cores the vector mode of the live window needs about 3.1 ms a frame for its arithmetic. An earlier run with 16 threads needed 0.67 ms.

## Method

- **Right first, fast second.** Each GPU run compares every component of every particle with plain Java from the same start, and the marks of the particles that fell in one by one. Three particles start inside on purpose. A result with a planted error of 0.001 must be called WRONG, and is.
- **What is timed.** GPU: the whole call as the Java program sees it. Copying the result back is given separately. The first call, which translates the kernel, is given separately too. CPU: the whole pass over all particles.
- **Medians** after a warm-up, two or three laps. Each CPU figure has its own JVM.
- **32-bit numbers** in all GPU figures. This GPU has no 64-bit floats. The default simulator uses 64 bits, and its figures are in [07](07-blackhole-vectors.md).
- **A difference from the simulator:** a particle that falls in is marked and stays. The simulator replaces it in particle order with a random number that depends on earlier ones. Many steps in one call would need a random stream for each particle, so the picture would be equally valid and not identical.
- **The machine:** Ryzen 9 7950X3D, 16 cores, its integrated GPU with 2 compute units, Linux, Mesa's OpenCL (rusticl). Our timings waited for their turn on a shared computer and ran without other test runs, but it was not idle: load average 7 to 12 at the start of the CPU run. Differences of a few percent mean nothing.
- **Raw output:** [`results/babylon`](../results/babylon).

## What went wrong on the way

- A benchmark that ran several variants in one JVM said AVX-512 was four times slower than AVX2. Alone in its JVM it was faster. We did not find the exact cause.
- We first concluded that the small GPU could not beat one CPU core. That was one step a call.
- A kernel method called `kernel` fails with only "backend failed to compile": the name is reserved in OpenCL. `HAT` as an environment variable is read by the toolkit itself.
- Building HAT with Maven's `-T` finishes without an error and leaves jars out.
- HAT's own test suite on the Ryzen GPU: 135 passed, 4 failed (three math functions, one Fourier transform), 36 not supported, 2 outside the precision. The simulator uses none of the failed functions.

## Run it again

```sh
bench/vectors/run.sh                                  # CPU, JDK 28; set J28 if it is not the SDKMAN one
babylon/setup-linux.sh ~/babylon                      # x86-64 Linux: pinned JDK, Maven and HAT in one folder
BABYLON_JDK=~/babylon/jdk HAT_DIR=~/babylon/babylon/hat babylon/run.sh
PROJECT=my-project babylon/gcp-gpu-run.sh             # rents an Nvidia L4, measures, deletes the machine
```

The Babylon JDK is an unofficial, experimental build from [builds.shipilev.net](https://builds.shipilev.net/openjdk-jdk-babylon-code-reflection/) (source `1792c001f457`). We could not read the publisher's checksum, so the script pins the one we saw. We ran it in a sandbox without network, home folder or logins; do the same or use a machine that holds nothing. There is no such build for the Mac.

The cloud script deletes its machine when it ends or fails, and Google deletes it after 90 minutes in any case. Look afterwards that nothing named `blackhole-gpu-` is left.

[Our notes on the talk](10-babylon-talk-notes.md) · [Direct OpenCL from Clojure, without Babylon](08-clojure-gpu.md)
