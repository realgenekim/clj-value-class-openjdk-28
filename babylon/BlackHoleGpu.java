import hat.*; import hat.Accelerator.Compute; import hat.backend.Backend; import hat.buffer.*; import jdk.incubator.code.Reflect;
import java.lang.invoke.MethodHandles; import java.util.*;
import static hat.KernelContext.*; import static hat.NDRange.of1D;
/** One black hole step, written in Java, run on the GPU by Babylon/HAT; compared with the same Java on the processor.
 *  Args: particles calls steps-per-call [fault]. Physics as in valhalla.blackhole/step-simd32! (dt 0.0002); a particle that falls in is only marked. */
public class BlackHoleGpu {
  @Reflect public static void orbit(F32Array px, F32Array py, F32Array pz, F32Array vx, F32Array vy, F32Array vz, F32Array hits, int sub) {
    if (GIX() < GSX()) { int i = GIX(); float x = px.array(i); float y = py.array(i); float z = pz.array(i);
      float ux = vx.array(i); float uy = vy.array(i); float uz = vz.array(i); float in = hits.array(i);
      for (int s = 0; s < sub; s++) { float d2 = x * x + y * y + z * z + 1.0e-4f;
        if (d2 < 0.0004f) { in = 1.0f; }
        if (in < 0.5f) { float k = 2.0e-4f * (-1.0f / (d2 * HATMath.sqrtf(d2)));
          ux = ux + x * k; uy = uy + y * k; uz = uz + z * k; x = x + ux * 2.0e-4f; y = y + uy * 2.0e-4f; z = z + uz * 2.0e-4f; } }
      hits.array(i, in); vx.array(i, ux); vy.array(i, uy); vz.array(i, uz); px.array(i, x); py.array(i, y); pz.array(i, z); } }
  @Reflect public static void step(ComputeContext cc, F32Array px, F32Array py, F32Array pz, F32Array vx, F32Array vy, F32Array vz, F32Array hits, int n, int sub) {
    cc.dispatchKernel(of1D(n), () -> orbit(px, py, pz, vx, vy, vz, hits, sub)); }
  static void cpu(float[][] a, float[] hits, int sub) { float[] px = a[0], py = a[1], pz = a[2], vx = a[3], vy = a[4], vz = a[5];
    for (int i = 0; i < px.length; i++) { float x = px[i], y = py[i], z = pz[i], ux = vx[i], uy = vy[i], uz = vz[i];
      for (int s = 0; s < sub; s++) { float d2 = x * x + y * y + z * z + 1.0e-4f; if (d2 < 0.0004f) { hits[i] = 1; break; }
        float k = 2.0e-4f * (-1.0f / (d2 * (float) Math.sqrt(d2))); ux += x * k; uy += y * k; uz += z * k; x += ux * 2.0e-4f; y += uy * 2.0e-4f; z += uz * 2.0e-4f; }
      px[i] = x; py[i] = y; pz[i] = z; vx[i] = ux; vy[i] = uy; vz[i] = uz; } }
  public static void main(String[] args) {
    int n = Integer.parseInt(args[0]), steps = Integer.parseInt(args[1]), sub = Integer.parseInt(args[2]); boolean fault = args.length > 3; var r = new Random(7);
    float[][] c = new float[6][n]; for (int i = 0; i < n; i++) { double rad = .15 + .85 * r.nextDouble(), t = 2 * Math.PI * r.nextDouble(), v = 1 / Math.sqrt(rad);
      c[0][i] = (float) (rad * Math.cos(t)); c[1][i] = (float) (rad * Math.sin(t)); c[2][i] = (float) (.02 * r.nextGaussian()); c[3][i] = (float) (-v * Math.sin(t)); c[4][i] = (float) (v * Math.cos(t)); }
    int[] in = {0, n / 2, n - 1}; for (int i : in) c[0][i] = c[1][i] = c[2][i] = .001f;
    var acc = new Accelerator(MethodHandles.lookup(), Backend.FIRST); F32Array[] g = new F32Array[6]; for (int j = 0; j < 6; j++) g[j] = F32Array.createFrom(acc, c[j]);
    F32Array h = F32Array.create(acc, n); for (int i = 0; i < n; i++) h.array(i, 0f); float[] ch = new float[n], hh = new float[n]; float[][] back = new float[6][n];
    F32Array px = g[0], py = g[1], pz = g[2], vx = g[3], vy = g[4], vz = g[5];
    long[] t = new long[steps], tc = new long[steps];
    for (int s = 0; s < steps; s++) { long a = System.nanoTime(); acc.compute((@Reflect Compute) cc -> step(cc, px, py, pz, vx, vy, vz, h, n, sub)); t[s] = System.nanoTime() - a; }
    long a = System.nanoTime(); for (int j = 0; j < 6; j++) g[j].copyTo(back[j]); h.copyTo(hh); double copy = (System.nanoTime() - a) / 1e6;
    for (int s = 0; s < steps; s++) { a = System.nanoTime(); cpu(c, ch, sub); tc[s] = System.nanoTime() - a; }
    if (fault) back[1][n / 3] += .001f;
    double worstP = 0, worstV = 0; int wrongHits = 0, hits = 0; for (int i = 0; i < n; i++) { if (hh[i] != ch[i]) wrongHits++; if (ch[i] != 0) hits++;
      for (int j = 0; j < 6; j++) { double d = Math.abs(back[j][i] - c[j][i]); if (!(d <= 1e9)) d = 1e9; if (j < 3) worstP = Math.max(worstP, d); else worstV = Math.max(worstV, d); } }
    double first = t[0] / 1e6; Arrays.sort(t); Arrays.sort(tc); boolean ok = worstP < 1e-4 && wrongHits == 0 && hits >= 3;
    System.out.printf("%d particles, %d calls of %d steps | GPU by Babylon: median %.3f ms a call = %.4f ms a step, first call %.0f ms, copy back %.2f ms | plain Java, one core: %.4f ms a step | largest difference place %.1e speed %.1e | fallen in %d, wrong %d | %s%n",
        n, steps, sub, t[steps / 2] / 1e6, t[steps / 2] / 1e6 / sub, first, copy, tc[steps / 2] / 1e6 / sub, worstP, worstV, hits, wrongHits, ok ? "ok" : "WRONG"); } }
