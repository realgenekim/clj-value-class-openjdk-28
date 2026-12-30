import jdk.incubator.vector.*;
import java.util.*; import java.util.stream.*;
/** Cosine of one query with many rows, 32-bit. Args: rows dim plain|simd one|all. One variant per JVM: several in one JVM distorted each other. */
public class CosineCpu {
  static final VectorSpecies<Float> S = FloatVector.SPECIES_PREFERRED;
  static float plain(float[] m, int o, float[] q, int d, float nq) {
    float dot = 0, n = 0; for (int i = 0; i < d; i++) { float a = m[o + i]; dot += a * q[i]; n += a * a; }
    return (float) (dot / (Math.sqrt(n) * nq)); }
  static float simd(float[] m, int o, float[] q, int d, float nq) {
    int L = S.length(), i = 0; var d0 = FloatVector.zero(S); var d1 = d0; var n0 = d0; var n1 = d0;
    for (; i + 2 * L <= d; i += 2 * L) {
      var a = FloatVector.fromArray(S, m, o + i); var b = FloatVector.fromArray(S, m, o + i + L);
      d0 = a.fma(FloatVector.fromArray(S, q, i), d0); d1 = b.fma(FloatVector.fromArray(S, q, i + L), d1);
      n0 = a.fma(a, n0); n1 = b.fma(b, n1); }
    float dot = d0.add(d1).reduceLanes(VectorOperators.ADD), n = n0.add(n1).reduceLanes(VectorOperators.ADD);
    for (; i < d; i++) { float a = m[o + i]; dot += a * q[i]; n += a * a; }
    return (float) (dot / (Math.sqrt(n) * nq)); }
  static void run(float[] m, float[] q, int d, float nq, float[] out, boolean v, boolean par) {
    int rows = out.length, chunks = par ? 64 : 1; var s = IntStream.range(0, chunks); if (par) s = s.parallel();
    s.forEach(c -> { int hi = (int) ((long) rows * (c + 1) / chunks);
      for (int r = (int) ((long) rows * c / chunks); r < hi; r++) out[r] = v ? simd(m, r * d, q, d, nq) : plain(m, r * d, q, d, nq); }); }
  public static void main(String[] a) {
    int rows = Integer.parseInt(a[0]), d = Integer.parseInt(a[1]); var rnd = new Random(42);
    float[] m = new float[rows * d], q = new float[d]; for (int i = 0; i < m.length; i++) m[i] = rnd.nextFloat() - .5f; for (int i = 0; i < d; i++) q[i] = rnd.nextFloat() - .5f;
    double nn = 0; for (float x : q) nn += x * x; float nq = (float) Math.sqrt(nn);
    double[] ref = new double[rows]; for (int r = 0; r < rows; r++) { double dot = 0, n = 0; for (int i = 0; i < d; i++) { double x = m[r * d + i]; dot += x * q[i]; n += x * x; } ref[r] = dot / (Math.sqrt(n) * Math.sqrt(nn)); }
    int reps = (int) Math.max(15, 3_000_000_000L / ((long) rows * d) / 10);
    { boolean v = a[2].equals("simd"), par = a[3].equals("all");
      float[] out = new float[rows]; for (long e = System.nanoTime() + 2_500_000_000L; System.nanoTime() < e; ) run(m, q, d, nq, out, v, par);
      long[] t = new long[reps]; for (int i = 0; i < reps; i++) { long s = System.nanoTime(); run(m, q, d, nq, out, v, par); t[i] = System.nanoTime() - s; } Arrays.sort(t);
      double worst = 0; for (int r = 0; r < rows; r++) worst = Math.max(worst, Math.abs(out[r] - ref[r]));
      System.out.printf("rows %d dim %d | %d-bit vectors | %-5s | %-9s | median %.3f ms | largest error %.1e %s%n", rows, d, S.vectorBitSize(), v ? "simd" : "plain", par ? "all cores" : "one core", t[reps / 2] / 1e6, worst, worst < 1e-5 ? "ok" : "WRONG"); } } }
