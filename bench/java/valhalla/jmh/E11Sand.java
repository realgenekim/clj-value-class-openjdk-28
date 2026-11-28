package valhalla.jmh;

import clojure.lang.IFn;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * E11: one frame of the falling-sand sim through valhalla.sand/step-world!,
 * exactly as the live window calls it (emitters on). Modes, same rules source:
 * 1 identity (immutable ICell in Object[], new object only on change),
 * 2 value (defvalue Cell, flat Cell[]), 3 packed int[], 4 mutable deftype.
 * The world is built once per trial from the same initial scene and keeps
 * evolving across invocations (steady state).
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E11Sand {
  @Param({"1", "2", "3", "4"}) public long mode;
  @Param({"450", "2048"}) public long size;

  static final Object EMIT = 1L;
  IFn step;
  Object world;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    Object init = Clj.fn("valhalla.sand", "initial-state").invoke(size, size);
    world = Clj.fn("valhalla.sand", "make-world").invoke(mode, size, size, init, 0L);
    step = Clj.fn("valhalla.sand", "step-world!");
  }

  @Benchmark public Object frame() { return world = step.invoke(world, EMIT); }
}
