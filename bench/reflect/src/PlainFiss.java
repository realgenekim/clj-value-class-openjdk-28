/**
 * Ordinary Java (no Vector API) branchless loop-fission version of
 * HorizonStep.runPlain, tiled in blocks of 1024 particles.
 *
 * Splits the step into simple branchless loops with IEEE-754 bit-level masks
 * so HotSpot C2 SuperWord can auto-vectorize the sub-loops while preserving
 * identical raw IEEE-754 bits (including NaN, +/-Inf, -0.0, and subnormals).
 */
public class PlainFiss {
  private static final long HORIZON_BITS = Double.doubleToRawLongBits(0.0004);
  private static final long ONE_BITS     = Double.doubleToRawLongBits(1.0);
  private static final long HALF_BITS    = Double.doubleToRawLongBits(0.5);
  private static final long NAN_MIN_BITS = 0x7ff0000000000001L;

  public static void run(double[] px, double[] py, double[] pz,
                         double[] vx, double[] vy, double[] vz,
                         double[] hits) {
    int n = px.length;
    final int B = 1024;
    double[] d2Buf = new double[B];
    double[] kBuf  = new double[B];
    long[]   mBuf  = new long[B];

    for (int o = 0; o < n; o += B) {
      int m = Math.min(B, n - o);

      for (int j = 0; j < m; j++) {
        double x = px[o + j], y = py[o + j], z = pz[o + j];
        d2Buf[j] = x * x + y * y + z * z + 1.0e-4;
      }
      for (int j = 0; j < m; j++) {
        double d2 = d2Buf[j];
        kBuf[j] = 2.0e-4 * (-1.0 / (d2 * Math.sqrt(d2)));
      }
      for (int j = 0; j < m; j++) {
        mBuf[j] = ((Double.doubleToRawLongBits(d2Buf[j]) & 0x7fffffffffffffffL) - HORIZON_BITS) >> 63;
      }
      for (int j = 0; j < m; j++) {
        long f = mBuf[j];
        hits[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(hits[o + j]) & ~f) | (ONE_BITS & f));
      }
      for (int j = 0; j < m; j++) {
        long hb = Double.doubleToRawLongBits(hits[o + j]);
        long ab = hb & 0x7fffffffffffffffL;
        mBuf[j] = ((ab - HALF_BITS) >> 63) | ((hb >> 63) & ((ab - NAN_MIN_BITS) >> 63));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double u = vx[o + j];
        double a = u + px[o + j] * kBuf[j];
        vx[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(a) & al) | (Double.doubleToRawLongBits(u) & ~al));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double x = px[o + j];
        double b = x + vx[o + j] * 2.0e-4;
        px[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(b) & al) | (Double.doubleToRawLongBits(x) & ~al));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double u = vy[o + j];
        double a = u + py[o + j] * kBuf[j];
        vy[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(a) & al) | (Double.doubleToRawLongBits(u) & ~al));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double x = py[o + j];
        double b = x + vy[o + j] * 2.0e-4;
        py[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(b) & al) | (Double.doubleToRawLongBits(x) & ~al));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double u = vz[o + j];
        double a = u + pz[o + j] * kBuf[j];
        vz[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(a) & al) | (Double.doubleToRawLongBits(u) & ~al));
      }
      for (int j = 0; j < m; j++) {
        long al = mBuf[j];
        double x = pz[o + j];
        double b = x + vz[o + j] * 2.0e-4;
        pz[o + j] = Double.longBitsToDouble((Double.doubleToRawLongBits(b) & al) | (Double.doubleToRawLongBits(x) & ~al));
      }
    }
  }
}
