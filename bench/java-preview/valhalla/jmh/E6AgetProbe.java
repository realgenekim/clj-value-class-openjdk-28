package valhalla.jmh;

import clojure.lang.IFn;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;

/**
 * Why doesn't Clojure get PixelCsum's flattening win? Hypothesis: Clojure's `aget`
 * compiles to a call into the shared clojure.lang.RT.aget(Object[], int), whose aaload
 * site is profiled across every array type in the program, so C2 can't specialize it
 * for a flat value array. Same flat PPixel[] array, read four ways.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E6AgetProbe {
  public static final class IPPixel { public final int argb; public IPPixel(int argb) { this.argb = argb; } }
  public static final value class PPixel { public final int argb; public PPixel(int argb) { this.argb = argb; } }

  /** Typed getters: their aaload/getfield sites see only PPixel[]. */
  public static PPixel at(PPixel[] a, int i) { return a[i]; }
  public static int argbAt(PPixel[] a, int i) { return a[i].argb; }

  static final int N = 10_000_000;
  IPPixel[] ip;
  PPixel[] vp;
  IFn.OL cljAgetId, cljAgetVal, cljTypedAt, cljTypedArgb;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    ip = new IPPixel[N];
    vp = new PPixel[N];
    for (int i = 0; i < N; i++) { int v = (int) (i * 2654435761L); ip[i] = new IPPixel(v); vp[i] = new PPixel(v); }
    cljAgetId    = (IFn.OL) Clj.fn("valhalla.bench.aget-probe", "csum-aget-id");
    cljAgetVal   = (IFn.OL) Clj.fn("valhalla.bench.aget-probe", "csum-aget-val");
    cljTypedAt   = (IFn.OL) Clj.fn("valhalla.bench.aget-probe", "csum-typed-at");
    cljTypedArgb = (IFn.OL) Clj.fn("valhalla.bench.aget-probe", "csum-typed-argb");
    long j = javaValue();
    if (j != javaIdentity() || j != cljAgetVal.invokePrim(vp) || j != cljAgetId.invokePrim(ip)
        || j != cljTypedAt.invokePrim(vp) || j != cljTypedArgb.invokePrim(vp))
      throw new IllegalStateException("csum disagree");
  }

  @Benchmark public long javaIdentity() { long s = 0; for (IPPixel p : ip) s += p.argb & 0xff; return s; }
  @Benchmark public long javaValue()    { long s = 0; for (PPixel p : vp) s += p.argb & 0xff; return s; }
  @Benchmark public long cljAgetIdentity() { return cljAgetId.invokePrim(ip); }
  @Benchmark public long cljAgetValue()    { return cljAgetVal.invokePrim(vp); }
  @Benchmark public long cljTypedAtValue()   { return cljTypedAt.invokePrim(vp); }
  @Benchmark public long cljTypedArgbValue() { return cljTypedArgb.invokePrim(vp); }
}
