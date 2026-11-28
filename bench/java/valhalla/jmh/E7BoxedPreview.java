package valhalla.jmh;

import clojure.lang.IFn;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * E7: ordinary boxed-math Clojure (valhalla.boxed workloads, 1M elements) on the
 * JDK 28 EA, fork WITH --enable-preview.
 * Compare with E7BoxedNoPreview.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E7BoxedPreview {
  static final Map<String, String> LABELS = Map.of(
      "reduce-map-inc", "reduce + (map inc range)",
      "transduce", "transduce map inc +",
      "reduce-double-acc", "reduce double acc (fn)",
      "frequencies", "frequencies mod 1000",
      "boxed-loop-acc", "boxed loop acc (Object)");

  @Param({"reduce-map-inc", "transduce", "reduce-double-acc", "frequencies", "boxed-loop-acc"})
  public String workload;
  IFn f;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    String label = LABELS.get(workload);
    for (Object w : (Iterable<?>) Clj.var("valhalla.boxed", "workloads")) {
      List<?> pair = (List<?>) w;
      if (label.equals(pair.get(0))) f = (IFn) pair.get(1);
    }
    if (f == null) throw new IllegalStateException("no workload labelled " + label);
  }

  @Benchmark public Object run() { return f.invoke(); }
}
