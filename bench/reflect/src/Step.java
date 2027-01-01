import jdk.incubator.code.Reflect;
public class Step {
  /** one particle's pull on one axis: acceleration = -G * x / r^3 */
  @Reflect public static double pull(double x, double y, double z, double g) {
    double r2 = x*x + y*y + z*z;
    double inv = 1.0 / (r2 * Math.sqrt(r2));
    return -g * x * inv;
  }
}
