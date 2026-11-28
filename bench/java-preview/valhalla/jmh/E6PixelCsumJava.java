package valhalla.jmh;

import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * E6 Java control: java/PixelCsum.java under JMH. Identity class vs JEP 401
 * `value class`, 10M pixels. Compiled with --release 28 --enable-preview, so this
 * class (and its JMH-generated code) only loads in a preview fork.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E6PixelCsumJava {
  static final class IPixel { final int argb; IPixel(int argb) { this.argb = argb; } }
  static final value class VPixel { final int argb; VPixel(int argb) { this.argb = argb; } }

  static final int N = 10_000_000;
  IPixel[] ip;
  VPixel[] vp;

  @Setup(Level.Trial)
  public void setup() {
    ip = new IPixel[N];
    vp = new VPixel[N];
    for (int i = 0; i < N; i++) { int v = (int) (i * 2654435761L); ip[i] = new IPixel(v); vp[i] = new VPixel(v); }
    if (identity() != value()) throw new IllegalStateException("csum disagree");
  }

  @Benchmark public long identity() { long sum = 0; for (IPixel p : ip) sum += p.argb & 0xff; return sum; }
  @Benchmark public long value() { long sum = 0; for (VPixel p : vp) sum += p.argb & 0xff; return sum; }
}
