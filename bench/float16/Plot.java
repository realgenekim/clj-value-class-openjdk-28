/** Draws on one processor core, same picture rule as valhalla.viz/plot!, in 32-bit arithmetic. */
public class Plot {
  static final float SC = 391.30435f, C = 450f, K = 255f / 4.2f;
  static void add(int[] pix, int at, int c) { int q = pix[at];
    int r = Math.min(255, ((q >> 16) & 255) + ((c >> 16) & 255)), g = Math.min(255, ((q >> 8) & 255) + ((c >> 8) & 255)), b = Math.min(255, (q & 255) + (c & 255));
    pix[at] = r << 16 | g << 8 | b; }
  static int point(float x, float y, float z, float sp, float ct, float st) { int sx = (int) (C + SC * x), sy = (int) (C + SC * (ct * y + st * z));
    if (sx < 0 || sx >= 900 || sy < 0 || sy >= 900) return -1; return sx | sy << 10 | Math.max(0, Math.min(255, (int) ((sp - .8f) * K))) << 20; }
  static float sp(float x, float y, float z) { return (float) Math.sqrt(x * x + y * y + z * z); }
  static void dot(int[] pix, int[] lut, int p) { if (p != -1) add(pix, ((p >> 10) & 1023) * 900 + (p & 1023), lut[p >>> 20]); }
  public static void all(int[] pix, int[] lut, float[] x, float[] y, float[] z, float[] u, float[] v, float[] w, float ct, float st) {
    for (int i = 0; i < x.length; i++) dot(pix, lut, point(x[i], y[i], z[i], sp(u[i], v[i], w[i]), ct, st)); }
  public static void f(int[] pix, int[] lut, float[] a, float ct, float st) { for (int i = 0; i < a.length; i += 4) dot(pix, lut, point(a[i], a[i+1], a[i+2], a[i+3], ct, st)); }
  static float h(short s) { return Float.float16ToFloat(s); }
  public static void h(int[] pix, int[] lut, short[] a, float ct, float st) { for (int i = 0; i < a.length; i += 4) dot(pix, lut, point(h(a[i]), h(a[i+1]), h(a[i+2]), h(a[i+3]), ct, st)); }
  public static void p(int[] pix, int[] lut, int[] a) { for (int q : a) dot(pix, lut, q); }
  /** {particles whose point is another one, worst distance in pixels, pixels that differ, worst colour difference} */
  public static long[] moved(float[] x, float[] y, float[] z, float[] u, float[] v, float[] w, short[] a, float ct, float st) { long n = 0, worst = 0;
    for (int i = 0; i < x.length; i++) { int p = point(x[i], y[i], z[i], 1, ct, st), q = point(h(a[4*i]), h(a[4*i+1]), h(a[4*i+2]), 1, ct, st);
      if (p != q) { n++; if (p != -1 && q != -1) worst = Math.max(worst, Math.max(Math.abs((p & 1023) - (q & 1023)), Math.abs(((p >> 10) & 1023) - ((q >> 10) & 1023)))); } }
    return new long[]{n, worst}; }
  public static long[] differ(int[] p, int[] q) { long n = 0, w = 0; for (int i = 0; i < p.length; i++) if (p[i] != q[i]) { n++; for (int s = 0; s < 24; s += 8) w = Math.max(w, Math.abs(((p[i] >> s) & 255) - ((q[i] >> s) & 255))); } return new long[]{n, w}; }
}
