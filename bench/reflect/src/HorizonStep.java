import jdk.incubator.code.Reflect;

/**
 * Plain Java black-hole particle step with horizon branching, marked @Reflect
 * for Babylon code reflection. No vectors anywhere in this file.
 *
 * Difference from valhalla.blackhole/step-arr!: particles inside the softened
 * horizon (d2 < 0.0004) are marked in hits[] and stay in place instead of
 * respawning via spawn-id.
 */
public class HorizonStep {
  @Reflect
  public static void stepOne(double[] px, double[] py, double[] pz,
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
    hits[i] = in;
    vx[i] = ux;
    vy[i] = uy;
    vz[i] = uz;
    px[i] = x;
    py[i] = y;
    pz[i] = z;
  }

  public static void runPlain(double[] px, double[] py, double[] pz,
                              double[] vx, double[] vy, double[] vz,
                              double[] hits) {
    int n = px.length;
    for (int i = 0; i < n; i++) {
      stepOne(px, py, pz, vx, vy, vz, hits, i);
    }
  }
}
