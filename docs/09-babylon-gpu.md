# The black hole on a GPU through Project Babylon

**Babylon works here.** One simulation step written in Java, marked `@Reflect` and dispatched through [HAT](https://github.com/openjdk/babylon/tree/code-reflection/hat), ran on a GPU and agreed with the same step in plain Java. Whether the GPU is worth it depends on how much work goes into each call.

Time for **one step**, 32-bit numbers, Ryzen 9 7950X3D and its small integrated GPU:

| Where it runs | 200,000 particles | 2,000,000 particles |
|---|---:|---:|
| GPU through Babylon, 1 step a call | 1.56 ms | 15.6 ms |
| **GPU through Babylon, 100 steps a call** | **0.039 ms** | **0.31 ms** |
| The same GPU from Clojure through OpenCL, 1 step a call | 0.41 ms | 3.47 ms |
| **The same GPU from Clojure through OpenCL, 100 steps a call** | **0.029 ms** | **0.27 ms** |
| CPU vectors in Clojure, one core, 1 step a call (`:simd32`) | 0.075 ms | |
| CPU vectors in Java, one core, 100 steps a call | 0.143 ms | 5.1 ms (not explained) |
| **CPU vectors in Java, parallel, all cores offered, 100 steps a call** | **0.031 ms** | **0.31 ms** |

So the small GPU beats one core once it gets enough work in a call, and is then about level with the whole processor. Through Babylon it equals it at 2 million particles and needs 28% longer at 200,000. From Clojure through OpenCL it is 5 to 11% ahead, which we call a tie, because the processor code is not tuned. An Apple M2 and a rented Nvidia L4 follow [below](#nvidia-l4-and-apple-m2). The CPU code for 100 steps is simple: it works on one vector at a time, waits for each square root and uses masks throughout, so it can probably be made faster. The parallel version offers 128 pieces of work to all cores; we did not record how many threads took part.

The simulator's own modes, 64-bit, one core, 200,000 particles: value classes 1.53 ms, plain arrays 0.81 ms, vectors 0.17 ms.

## Nvidia L4 and Apple M2

Milliseconds for one step, 32-bit numbers. GPU rows are the middle of three laps, processor rows are the middle of two; where those differed by half or more, both are given.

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

- **Babylon's cost per call.** On the L4, 100 steps for 200,000 particles took 2.65 ms a call through Babylon and 0.17 ms from Clojure through OpenCL, with the same physics on the same card. We did not take the difference apart. A hint: for 2 million particles a Babylon call takes about 11 ms with 1 step and about 12 ms with 100, and copying the result takes about 11 ms too. So it looks as if HAT moves the data on every call, while the direct version leaves it on the card.
- **Copying back is outside these times.** For 2 million particles and seven arrays: L4 24 ms (direct) and 11 ms (Babylon), M2 7 ms. The first call is printed separately, but it is also one of the calls that the median is taken from. The direct version builds its kernel before the clock starts.
- **There is no Babylon JDK for the Mac** at the place we use, so the M2's GPU ran only the direct version: [`gpu_steps.clj`](../src/valhalla/gpu_steps.clj) with [`orbit_steps.cl`](../src/valhalla/orbit_steps.cl). Apple marks OpenCL as deprecated; it still works.
- **Checks.** Every particle was compared with plain Java, and a planted error of 0.001 was called WRONG on each machine. On the M2 the GPU's numbers were identical to Java's.
- **Apple's GPU event clock is left out.** Its figures were impossibly small, so it does not seem to count nanoseconds. We give the time that Clojure sees.
- **Noise on the M2.** It was a laptop in use, on battery. The first processor run was disturbed by our own other work, so the step rows were repeated by themselves and the table uses only the repeat. The disturbed laps are kept in the raw file.
- **The rented machine:** g2-standard-4 with an Intel Xeon at 2.2 GHz and driver 580.196.11. A first try that installed the driver on plain Ubuntu failed, because the driver never answered. Google's Ubuntu image with the driver in it worked at once.

- **The small Ryzen GPU both ways.** Direct is about 4 times faster than Babylon at 1 step a call and 1.1 to 1.35 times at 100, where the calculation itself takes most of the time. Copying back 2 million particles took 16 to 20 ms. A later single lap gave 4.97 ms instead of 3.47 for 2 million particles and 1 step, so that figure is less steady than its three laps suggest.

## What we learned

1. **A GPU call has to be paid for.** With one step a call the small Ryzen GPU loses clearly. With 100 steps a call the same GPU needs about 1/40 of the time for a step (Babylon). We did not take the cost of a call apart: it grows with the number of particles, so it is not only a fixed start.
2. **One GPU thread for each particle is right for this problem.** Particles do not look at each other. The tile and tensor models in [Juan Fumero's talk](https://www.youtube.com/watch?v=_1fi5GaWXxY) speed up matrices and have nothing to offer here.
3. **Memory layout still decides.** The simple cosine similarity, one GPU thread for each row, is right and very slow on this GPU: about 10 ms for 2,000 rows, against 0.08 ms on one CPU core with vectors. We suspect the order of the memory accesses and have not proven it.
4. **The live window would gain little.** Drawing takes about 2.7 ms of a frame, so even free arithmetic could not lift it much above 370 frames a second.
5. **AVX-512 against AVX2** on one core, cosine similarity: 0.085 against 0.096 ms (2,000 rows), 3.7 against 4.2 ms (50,000 rows). Vectors at all are the large gain, their width a small one.
6. **More threads can be slower.** With 32 threads on 16 cores the vector mode of the live window needs about 3.1 ms a frame for its arithmetic. An earlier run with 16 threads needed 0.67 ms.

## Method

- **Right first, fast second.** Each GPU run compares every component of every particle with plain Java from the same start, on the state after the last call, and the marks of the particles that fell in one by one. Three particles start inside on purpose. A result with a planted error of 0.001 must be called WRONG, and is. It is put into the copied result, so it proves that the comparison works, not that the GPU did the work; for that we print the name of the device. The verdict judges places and fallen particles. The largest difference in speed is printed and not judged.
- **What is timed.** GPU: the whole call as the Java program sees it. Copying the result back is given separately. The first call, which translates the kernel, is given separately too, and is also among the calls that the median is taken from. CPU: the whole pass over all particles.
- **Medians** after a warm-up, two or three laps. The simulator's own modes are averages of 500 steps instead, two laps, and are compared with plain Java by the tests beforehand, not in that run. Each CPU figure has its own JVM.
- **32-bit numbers** in all GPU figures. This GPU has no 64-bit floats. The default simulator uses 64 bits, and its figures are in [07](07-blackhole-vectors.md).
- **A difference from the simulator:** a particle that falls in is marked and stays. The simulator replaces it in particle order with a random number that depends on earlier ones. Many steps in one call would need a random stream for each particle, so the picture would be equally valid and not identical.
- **The machine:** Ryzen 9 7950X3D, 16 cores, its integrated GPU with 2 compute units, Linux, Mesa's OpenCL (rusticl). Our timings waited for their turn on a shared computer and ran without other test runs, but it was not idle: load average 7 to 12 at the start of the CPU run. Differences of a few percent mean nothing.
- **Raw output:** [`results/babylon`](../results/babylon).

## What went wrong on the way

- Our scripts printed WRONG and still ended as a success. They now fail on a wrong result, a missing line or a planted error that is not caught.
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
bench/opencl/run.sh                                   # GPU from Clojure without Babylon, Mac or Linux
PROJECT=my-project KEEP=1 babylon/gcp-gpu-run.sh      # rents an Nvidia L4, measures, deletes the machine; KEEP=1 leaves it up for repair if the timings fail
```

The Babylon JDK is an unofficial, experimental build from [builds.shipilev.net](https://builds.shipilev.net/openjdk-jdk-babylon-code-reflection/) (source `1792c001f457`). We could not read the publisher's checksum, so the script pins the one we saw. We ran it in a sandbox without network, home folder or logins; do the same or use a machine that holds nothing. There is no such build for the Mac.

The cloud script deletes its machine when it ends, and when it fails unless `KEEP=1` is set. Google deletes it after 90 minutes in any case. Look afterwards that nothing named `blackhole-gpu-` is left.

[Our notes on the talk](10-babylon-talk-notes.md) · [Direct OpenCL from Clojure, without Babylon](08-clojure-gpu.md)
