import jdk.incubator.vector.*;
import java.util.*; import java.util.stream.*;
/** The step of babylon/BlackHoleGpu with the Java Vector API, 32-bit: the fair opponent of many steps in one GPU call.
 *  Each vector of particles does all its steps before the next one, as a GPU thread does. Args: particles steps-per-call one|all */
public class StepsCpu {
  static final VectorSpecies<Float> S = FloatVector.SPECIES_PREFERRED;
  static void run(float[][] a, float[] hits, int lo, int hi, int sub) {
    for (int i = lo; i < hi; i += S.length()) { var m = S.indexInRange(i, hi);
      var x = FloatVector.fromArray(S, a[0], i, m); var y = FloatVector.fromArray(S, a[1], i, m); var z = FloatVector.fromArray(S, a[2], i, m);
      var ux = FloatVector.fromArray(S, a[3], i, m); var uy = FloatVector.fromArray(S, a[4], i, m); var uz = FloatVector.fromArray(S, a[5], i, m);
      var in = FloatVector.fromArray(S, hits, i, m).compare(VectorOperators.GT, .5f);
      for (int s = 0; s < sub; s++) { var d2 = x.mul(x).add(y.mul(y)).add(z.mul(z)).add(1.0e-4f); in = in.or(d2.compare(VectorOperators.LT, 0.0004f)); var go = in.not();
        var k = FloatVector.broadcast(S, -2.0e-4f).div(d2.mul(d2.sqrt()));
        ux = ux.add(x.mul(k), go); uy = uy.add(y.mul(k), go); uz = uz.add(z.mul(k), go);
        x = x.add(ux.mul(2.0e-4f), go); y = y.add(uy.mul(2.0e-4f), go); z = z.add(uz.mul(2.0e-4f), go); }
      x.intoArray(a[0], i, m); y.intoArray(a[1], i, m); z.intoArray(a[2], i, m); ux.intoArray(a[3], i, m); uy.intoArray(a[4], i, m); uz.intoArray(a[5], i, m);
      FloatVector.zero(S).blend(1f, in).intoArray(hits, i, m); } }
  static void plain(float[][] a, float[] hits, int sub) {
    for (int i = 0; i < hits.length; i++) { float x = a[0][i], y = a[1][i], z = a[2][i], ux = a[3][i], uy = a[4][i], uz = a[5][i];
      for (int s = 0; s < sub && hits[i] == 0; s++) { float d2 = x * x + y * y + z * z + 1.0e-4f; if (d2 < 0.0004f) { hits[i] = 1; break; }
        float k = -2.0e-4f / (d2 * (float) Math.sqrt(d2)); ux += x * k; uy += y * k; uz += z * k; x += ux * 2.0e-4f; y += uy * 2.0e-4f; z += uz * 2.0e-4f; }
      a[0][i] = x; a[1][i] = y; a[2][i] = z; a[3][i] = ux; a[4][i] = uy; a[5][i] = uz; } }
  static float[][] start(int n) { var r = new Random(7); float[][] c = new float[6][n]; for (int i = 0; i < n; i++) { double rad = .15 + .85 * r.nextDouble(), t = 2 * Math.PI * r.nextDouble(), v = 1 / Math.sqrt(rad);
      c[0][i] = (float) (rad * Math.cos(t)); c[1][i] = (float) (rad * Math.sin(t)); c[2][i] = (float) (.02 * r.nextGaussian()); c[3][i] = (float) (-v * Math.sin(t)); c[4][i] = (float) (v * Math.cos(t)); }
    for (int i : new int[]{0, n / 2, n - 1}) c[0][i] = c[1][i] = c[2][i] = .001f; return c; }
  static void call(float[][] a, float[] h, int sub, boolean par) { int n = h.length, L = S.length(), c = par ? 128 : 1; var s = IntStream.range(0, c); if (par) s = s.parallel();
    s.forEach(k -> run(a, h, (int) ((long) n * k / c) / L * L, k == c - 1 ? n : (int) ((long) n * (k + 1) / c) / L * L, sub)); }
  public static void main(String[] g) { int n = Integer.parseInt(g[0]), sub = Integer.parseInt(g[1]); boolean par = g[2].equals("all");
    float[][] a = start(n), b = start(n); float[] h = new float[n], hb = new float[n]; int calls = Math.max(1, 200 / sub); for (int i = 0; i < calls; i++) { call(a, h, sub, par); plain(b, hb, sub); }
    double worst = 0; int wrong = 0; for (int i = 0; i < n; i++) { if (h[i] != hb[i]) wrong++; for (int j = 0; j < 6; j++) worst = Math.max(worst, Math.abs(a[j][i] - b[j][i])); }
    for (long e = System.nanoTime() + 2_500_000_000L; System.nanoTime() < e; ) call(a, h, sub, par);
    long[] t = new long[Math.max(15, 2000 / sub)]; for (int i = 0; i < t.length; i++) { long s = System.nanoTime(); call(a, h, sub, par); t[i] = System.nanoTime() - s; } Arrays.sort(t); double ms = t[t.length / 2] / 1e6;
    System.out.printf("%d particles, %d steps a call | %d-bit vectors, %s | median %.4f ms a step | largest difference %.1e, wrong %d | %s%n", n, sub, S.vectorBitSize(), par ? "all cores" : "one core", ms / sub, worst, wrong, worst < 1e-4 && wrong == 0 ? "ok" : "WRONG"); } }
