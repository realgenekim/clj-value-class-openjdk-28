/** The reference: the same steps in plain Java on one core. */
public class StepsPlain {
  public static void run(float[][] a, float[] hits, long sub) {
    for (int i = 0; i < hits.length; i++) { float x = a[0][i], y = a[1][i], z = a[2][i], ux = a[3][i], uy = a[4][i], uz = a[5][i];
      for (int s = 0; s < sub; s++) { float d2 = x * x + y * y + z * z + 1.0e-4f; if (d2 < 0.0004f) { hits[i] = 1; break; }
        float k = 2.0e-4f * (-1.0f / (d2 * (float) Math.sqrt(d2))); ux += x * k; uy += y * k; uz += z * k; x += ux * 2.0e-4f; y += uy * 2.0e-4f; z += uz * 2.0e-4f; }
      a[0][i] = x; a[1][i] = y; a[2][i] = z; a[3][i] = ux; a[4][i] = uy; a[5][i] = uz; } } }
