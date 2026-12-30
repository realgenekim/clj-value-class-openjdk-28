package valhalla.jmh;

import clojure.lang.IFn;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * E8/E9: one frame (8 substeps) of the black-hole sim, 150k particles, through
 * valhalla.viz/step! exactly as the live renderer calls it. Modes:
 * 1 identity sweep, 2 value sweep, 3 arrays, 4 naive Object[] of V3,
 * 5 identity-carry, 6 value-carry. Use -p mode=7 to select SIMD. State is initialised once per trial
 * (seed 42) and keeps evolving across invocations (steady state).
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "--add-modules=jdk.incubator.vector", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E9Sim {
  @Param({"1", "2", "3", "4", "5", "6"}) public long mode;
  @Param({"150000"}) public long particles;

  static final Object DRAG = 0.15, SUBSTEPS = 8L;
  IFn step;
  Object modeObj, arrs, naive, rng;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    rng = new SplittableRandom(42);
    arrs = Clj.fn("valhalla.viz", "init-arrs!").invoke(Clj.fn("valhalla.viz", "make-arrs").invoke(particles), rng);
    naive = mode == 4 ? Clj.fn("valhalla.viz", "naive-sync-in!").invoke(arrs) : null;
    step = Clj.fn("valhalla.viz", "step!");
    modeObj = mode;
  }

  @Benchmark public Object frame() { return step.invoke(modeObj, arrs, naive, DRAG, SUBSTEPS, rng); }
}
