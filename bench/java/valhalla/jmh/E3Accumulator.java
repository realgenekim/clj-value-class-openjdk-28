package valhalla.jmh;

import clojure.lang.IFn;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * E3 (docs/03): a 3-vector accumulator carried through a Clojure `loop`.
 * Same def-acc macro source; deftype IV3 vs defvalue V3.
 * Score is ns per loop iteration; gc.alloc.rate.norm is bytes per iteration.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@OperationsPerInvocation(E3Accumulator.N)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E3Accumulator {
  static final int N = 10_000_000;
  IFn.LO accId, accVal;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    accId = (IFn.LO) Clj.fn("valhalla.bench.ident", "acc-id");
    accVal = (IFn.LO) Clj.fn("valhalla.bench.value", "acc-val");
  }

  @Benchmark public Object identity() { return accId.invokePrim(N); }
  @Benchmark public Object value() { return accVal.invokePrim(N); }
}
