package valhalla.jmh;

import clojure.lang.IFn;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * JIT comparison (C2 vs Graal): the identity sim modes 1 (sweep), 3 (arrays),
 * 5 (identity-carry) from valhalla.bench.ident, a no-preview copy of viz.clj
 * (verified bit-identical to viz/step! for these modes). NO preview flag.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class IdentitySim {
  @Param({"1", "3", "5"}) public long mode;
  @Param({"150000"}) public long particles;

  static final Object DRAG = 0.15, SUBSTEPS = 8L;
  IFn step;
  Object modeObj, arrs, rng;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(false);
    rng = new SplittableRandom(42);
    arrs = Clj.fn("valhalla.bench.ident", "init-arrs!")
        .invoke(Clj.fn("valhalla.bench.ident", "make-arrs").invoke(particles), rng);
    step = Clj.fn("valhalla.bench.ident", "step!");
    modeObj = mode;
  }

  @Benchmark public Object frame() { return step.invoke(modeObj, arrs, DRAG, SUBSTEPS, rng); }
}
