import hat.*; import hat.Accelerator.Compute; import hat.backend.Backend; import hat.buffer.*; import jdk.incubator.code.Reflect;
import java.lang.invoke.MethodHandles; import java.util.*;
import static hat.KernelContext.*; import static hat.NDRange.of1D;
/** The same on the GPU through HAT: one row = one GPU thread. Args: rows dim. */
public class CosineGpu {
  @Reflect public static void cosineRow(F32Array m, F32Array q, F32Array dots, F32Array norms, int d) {
    if (GIX() < GSX()) { float dot = 0.0f; float n = 0.0f; int o = GIX() * d;
      for (int i = 0; i < d; i++) { float a = m.array(o + i); dot += a * q.array(i); n += a * a; }
      dots.array(GIX(), dot); norms.array(GIX(), n); } }
  @Reflect public static void all(ComputeContext cc, F32Array m, F32Array q, F32Array dots, F32Array norms, int d, int rows) {
    cc.dispatchKernel(of1D(rows), () -> cosineRow(m, q, dots, norms, d)); }
  public static void main(String[] a) {
    int rows = Integer.parseInt(a[0]), d = Integer.parseInt(a[1]); boolean fault = a.length > 2; var rnd = new Random(42);
    float[] m = new float[rows * d], q = new float[d]; for (int i = 0; i < m.length; i++) m[i] = rnd.nextFloat() - .5f; for (int i = 0; i < d; i++) q[i] = rnd.nextFloat() - .5f;
    double nn = 0; for (float x : q) nn += x * x; float nq = (float) Math.sqrt(nn);
    var acc = new Accelerator(MethodHandles.lookup(), Backend.FIRST); System.out.println("backend " + acc.backend.getClass().getName());
    F32Array M = F32Array.createFrom(acc, m), Q = F32Array.createFrom(acc, q), D = F32Array.create(acc, rows), N = F32Array.create(acc, rows);
    int reps = 40; long[] t = new long[reps]; float[] ds = new float[rows], ns = new float[rows], out = new float[rows]; long first = 0;
    for (int k = 0; k < reps; k++) { long s = System.nanoTime(); acc.compute((@Reflect Compute) cc -> all(cc, M, Q, D, N, d, rows)); D.copyTo(ds); N.copyTo(ns);
      for (int r = 0; r < rows; r++) out[r] = (float) (ds[r] / (Math.sqrt(ns[r]) * nq)); t[k] = System.nanoTime() - s; if (k == 0) first = t[0]; }
    if (fault) out[rows / 2] += .001f; Arrays.sort(t); double worst = 0;
    for (int r = 0; r < rows; r++) { double dot = 0, n = 0; for (int i = 0; i < d; i++) { double x = m[r * d + i]; dot += x * q[i]; n += x * x; } worst = Math.max(worst, Math.abs(out[r] - dot / (Math.sqrt(n) * Math.sqrt(nn)))); }
    System.out.printf("rows %d dim %d | GPU by HAT | median %.3f ms with copying back, first %.0f ms | largest error %.1e %s%n", rows, d, t[reps / 2] / 1e6, first / 1e6, worst, worst < 1e-5 ? "ok" : "WRONG"); } }
