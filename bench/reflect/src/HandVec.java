import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

/**
 * Hand-written Java Vector API implementation of HorizonStep.stepOne
 * using DoubleVector.SPECIES_PREFERRED, indexInRange masked tails, and blend.
 */
public class HandVec {
  static final VectorSpecies<Double> S = DoubleVector.SPECIES_PREFERRED;

  public static void run(double[] px, double[] py, double[] pz,
                         double[] vx, double[] vy, double[] vz,
                         double[] hits) {
    int n = px.length;
    int w = S.length();
    int bound = S.loopBound(n);
    DoubleVector vSoft = DoubleVector.broadcast(S, 1.0e-4);
    DoubleVector vHor2 = DoubleVector.broadcast(S, 0.0004);
    DoubleVector vOne  = DoubleVector.broadcast(S, 1.0);
    DoubleVector vHalf = DoubleVector.broadcast(S, 0.5);
    DoubleVector vDt   = DoubleVector.broadcast(S, 2.0e-4);
    DoubleVector vNeg1 = DoubleVector.broadcast(S, -1.0);

    for (int i = 0; i < bound; i += w) {
      DoubleVector x  = DoubleVector.fromArray(S, px, i);
      DoubleVector y  = DoubleVector.fromArray(S, py, i);
      DoubleVector z  = DoubleVector.fromArray(S, pz, i);
      DoubleVector ux = DoubleVector.fromArray(S, vx, i);
      DoubleVector uy = DoubleVector.fromArray(S, vy, i);
      DoubleVector uz = DoubleVector.fromArray(S, vz, i);
      DoubleVector in = DoubleVector.fromArray(S, hits, i);

      DoubleVector d2 = x.mul(x).add(y.mul(y)).add(z.mul(z)).add(vSoft);
      VectorMask<Double> fallen = d2.compare(VectorOperators.LT, vHor2);
      in = in.blend(vOne, fallen);

      VectorMask<Double> alive = in.compare(VectorOperators.LT, vHalf);
      DoubleVector k = vDt.mul(vNeg1.div(d2.mul(d2.lanewise(VectorOperators.SQRT))));
      DoubleVector ux2 = ux.add(x.mul(k));
      DoubleVector uy2 = uy.add(y.mul(k));
      DoubleVector uz2 = uz.add(z.mul(k));
      DoubleVector x2  = x.add(ux2.mul(vDt));
      DoubleVector y2  = y.add(uy2.mul(vDt));
      DoubleVector z2  = z.add(uz2.mul(vDt));

      ux = ux.blend(ux2, alive);
      uy = uy.blend(uy2, alive);
      uz = uz.blend(uz2, alive);
      x  = x.blend(x2, alive);
      y  = y.blend(y2, alive);
      z  = z.blend(z2, alive);

      in.intoArray(hits, i);
      ux.intoArray(vx, i);
      uy.intoArray(vy, i);
      uz.intoArray(vz, i);
      x.intoArray(px, i);
      y.intoArray(py, i);
      z.intoArray(pz, i);
    }

    if (bound < n) {
      VectorMask<Double> active = S.indexInRange(bound, n);
      DoubleVector x  = DoubleVector.fromArray(S, px, bound, active);
      DoubleVector y  = DoubleVector.fromArray(S, py, bound, active);
      DoubleVector z  = DoubleVector.fromArray(S, pz, bound, active);
      DoubleVector ux = DoubleVector.fromArray(S, vx, bound, active);
      DoubleVector uy = DoubleVector.fromArray(S, vy, bound, active);
      DoubleVector uz = DoubleVector.fromArray(S, vz, bound, active);
      DoubleVector in = DoubleVector.fromArray(S, hits, bound, active);

      DoubleVector d2 = x.mul(x).add(y.mul(y)).add(z.mul(z)).add(vSoft);
      VectorMask<Double> fallen = d2.compare(VectorOperators.LT, vHor2);
      in = in.blend(vOne, fallen);

      VectorMask<Double> alive = in.compare(VectorOperators.LT, vHalf);
      DoubleVector k = vDt.mul(vNeg1.div(d2.mul(d2.lanewise(VectorOperators.SQRT))));
      DoubleVector ux2 = ux.add(x.mul(k));
      DoubleVector uy2 = uy.add(y.mul(k));
      DoubleVector uz2 = uz.add(z.mul(k));
      DoubleVector x2  = x.add(ux2.mul(vDt));
      DoubleVector y2  = y.add(uy2.mul(vDt));
      DoubleVector z2  = z.add(uz2.mul(vDt));

      ux = ux.blend(ux2, alive);
      uy = uy.blend(uy2, alive);
      uz = uz.blend(uz2, alive);
      x  = x.blend(x2, alive);
      y  = y.blend(y2, alive);
      z  = z.blend(z2, alive);

      in.intoArray(hits, bound, active);
      ux.intoArray(vx, bound, active);
      uy.intoArray(vy, bound, active);
      uz.intoArray(vz, bound, active);
      x.intoArray(px, bound, active);
      y.intoArray(py, bound, active);
      z.intoArray(pz, bound, active);
    }
  }
}
