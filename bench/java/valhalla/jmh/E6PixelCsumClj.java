package valhalla.jmh;

import clojure.lang.IFn;
import clojure.lang.Indexed;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/** E6: David Simms' PixelCsum over 10M pixels, Clojure (valhalla.pixel/csum-id vs csum-val). */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E6PixelCsumClj {
  static final int N = 10_000_000;
  IFn.OL csumId, csumVal;
  Object identityPixels, valuePixels;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    Indexed arrs = (Indexed) Clj.fn("valhalla.bench.value", "make-pixels").invoke((long) N);
    identityPixels = arrs.nth(0);
    valuePixels = arrs.nth(1);
    csumId = (IFn.OL) Clj.fn("valhalla.pixel", "csum-id");
    csumVal = (IFn.OL) Clj.fn("valhalla.pixel", "csum-val");
    if (csumId.invokePrim(identityPixels) != csumVal.invokePrim(valuePixels))
      throw new IllegalStateException("identity and value csum disagree");
  }

  @Benchmark public long identity() { return csumId.invokePrim(identityPixels); }
  @Benchmark public long value() { return csumVal.invokePrim(valuePixels); }
}
