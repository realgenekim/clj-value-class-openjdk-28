package valhalla.jmh;

import clojure.lang.IFn;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * JIT comparison (C2 vs Graal): E3 identity accumulator with NO preview flag,
 * so it runs unchanged on JDK 25 HotSpot, JDK 25 GraalVM, and JDK 28 EA.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@OperationsPerInvocation(IdentityE3.N)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class IdentityE3 {
  static final int N = 10_000_000;
  IFn.LO accId;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(false);
    accId = (IFn.LO) Clj.fn("valhalla.bench.ident", "acc-id");
  }

  @Benchmark public Object identity() { return accId.invokePrim(N); }
}
