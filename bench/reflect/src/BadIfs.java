import jdk.incubator.code.Reflect;

/**
 * Negative test cases that a sound code-reflection vectorizer must REFUSE,
 * never silently skip or miscompile.
 */
public class BadIfs {
  @Reflect
  public static void badCallInIf(double[] px, double[] hits, int i) {
    double x = px[i];
    if (x > 0.0) {
      x = Math.cbrt(x);
    }
    px[i] = x;
  }

  @Reflect
  public static void badEarlyReturn(double[] px, double[] hits, int i) {
    double x = px[i];
    if (x < 0.0004) {
      return;
    }
    px[i] = x + 1.0;
  }

  @Reflect
  public static void badStoreInIf(double[] px, double[] hits, int i) {
    double x = px[i];
    if (x < 0.0004) {
      hits[i] = 1.0;
    }
    px[i] = x + 1.0;
  }

  @Reflect
  public static void badIndexCompare(double[] px, int i) {
    double x = px[i];
    if (i < i) {
      x = 0.0;
    }
    px[i] = x;
  }

  @Reflect
  public static void badCrossLane(double[] px, int i) {
    double x = px[i];
    px[i + 1] = x;
  }

  @Reflect
  public static double badNonDoubleConst(double x) {
    String s = "not-a-double";
    return s.length() > 0 ? x : 0.0;
  }

  @Reflect
  public static void badLoopInIf(double[] px, int i) {
    double x = px[i];
    if (x > 0.0) {
      while (x > 1.0) {
        x = x * 0.5;
      }
    }
    px[i] = x;
  }

  @Reflect
  public static void badStoreThenLoadEarly(double[] px, double[] py, double[] pz,
                                           double[] vx, double[] vy, double[] vz,
                                           double[] hits, int i) {
    double x = px[i];
    double y = py[i];
    double z = pz[i];
    double ux = vx[i];
    double uy = vy[i];
    double uz = vz[i];
    double in = hits[i];
    px[i] = x * 2.0;
    y = y + px[i];
    double d2 = x * x + y * y + z * z + 1.0e-4;
    if (d2 < 0.0004) {
      in = 1.0;
    }
    if (in < 0.5) {
      double k = 2.0e-4 * (-1.0 / (d2 * Math.sqrt(d2)));
      ux = ux + x * k;
      uy = uy + y * k;
      uz = uz + z * k;
      x = x + ux * 2.0e-4;
      y = y + uy * 2.0e-4;
      z = z + uz * 2.0e-4;
    }
    hits[i] = in;
    vx[i] = ux;
    vy[i] = uy;
    vz[i] = uz;
    px[i] = x;
    py[i] = y;
    pz[i] = z;
  }

  @Reflect
  public static void badStoreThenLoadLate(double[] px, double[] py, double[] pz,
                                          double[] vx, double[] vy, double[] vz,
                                          double[] hits, int i) {
    double x = px[i];
    double y = py[i];
    double z = pz[i];
    double ux = vx[i];
    double uy = vy[i];
    double uz = vz[i];
    double in = hits[i];
    double d2 = x * x + y * y + z * z + 1.0e-4;
    if (d2 < 0.0004) {
      in = 1.0;
    }
    if (in < 0.5) {
      double k = 2.0e-4 * (-1.0 / (d2 * Math.sqrt(d2)));
      ux = ux + x * k;
      uy = uy + y * k;
      uz = uz + z * k;
      x = x + ux * 2.0e-4;
      y = y + uy * 2.0e-4;
      z = z + uz * 2.0e-4;
    }
    px[i] = x;
    double back = px[i];
    hits[i] = in;
    ux = ux + back;
    vx[i] = ux;
    vy[i] = uy;
    vz[i] = uz;
    px[i] = x;
    py[i] = y;
    pz[i] = z;
  }
}
