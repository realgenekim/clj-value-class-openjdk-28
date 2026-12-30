# Notes: bringing GPU computing to Java

Juan Fumero (Oracle, Java Platform Group), *Reflect, Transform, Accelerate*, Devoxx Belgium 2026: [video](https://www.youtube.com/watch?v=_1fi5GaWXxY). These are our notes. Transcript and slides are the speaker's and are not here.

**In one sentence:** Babylon keeps a readable model of a Java method, and HAT turns that model into GPU code while the program runs.

| Time | What is said | For the black hole |
|---|---|---|
| 3:12 | A language model in Java on a MacBook M4 Max through OpenCL: about 140 tokens a second, against 14 for parallel Java, which he says is not tuned | A MacBook is a real GPU machine |
| 7:17 | Two ways to a GPU: call a ready library, or make the GPU code at run time | Clojure can do the first without Babylon, see [08](08-clojure-gpu.md) |
| 11:21 | On a Mac, CPU and GPU share memory. A separate card must be sent its data | Put many steps into one call |
| 19:18 | `@Reflect` tells `javac` to keep the code model | Clojure does not go through `javac`, so the kernel stays in Java |
| 21:58 | A backend using the Java Vector API "might" be possible | Vectors first was no detour |
| 22:32 | The method body is the work of one GPU thread | One particle, one thread |
| 25:33 | Three layers: kernel, order of kernels, normal Java | Clojure can be the outer layer |
| 28:34 | Matrices of 1,024 × 1,024 on an RTX 5060: parallel Java about 300 ms, simple HAT about 2 ms, tuned about 0.3 ms | No forecast for particles |
| 33:37 | Tensors and tiles: easier and faster, for work made of blocks | Not for us |
| 47:05 | "All of this is still work in progress" | Try it, build nothing lasting on it |

Not in the talk: Clojure, 64-bit numbers on a GPU, Babylon together with value classes.
