package valhalla.jmh;

import clojure.lang.IFn;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.*;
import valhalla.jmh.E6AgetProbe.IPPixel;
import valhalla.jmh.E6AgetProbe.PPixel;

/**
 * Follow-up to E6AgetProbe (RT.aget refuted). Java's PixelCsum loop over a flat value
 * array is ~1.8x faster than Clojure's. Two candidate causes, separated:
 *  (a) Clojure loop locals are long: a long counter with an l2i on every array index;
 *  (b) Clojure's + and inc are overflow-checked by default (Numbers.add/inc).
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 2)
@Measurement(iterations = 10, time = 2)
@Fork(value = 5, jvmArgs = {"--enable-preview", "-Dclojure.compiler.direct-linking=true", "-Xms2g", "-Xmx2g"})
@State(Scope.Benchmark)
public class E6LoopShape {
  static final int N = 10_000_000;
  IPPixel[] ip;
  PPixel[] vp;
  IFn.OL cljChecked, cljUnchecked, cljUncheckedId;

  @Setup(Level.Trial)
  public void setup() {
    Clj.requirePreview(true);
    ip = new IPPixel[N];
    vp = new PPixel[N];
    for (int i = 0; i < N; i++) { int v = (int) (i * 2654435761L); ip[i] = new IPPixel(v); vp[i] = new PPixel(v); }
    cljChecked     = (IFn.OL) Clj.fn("valhalla.bench.aget-probe", "csum-aget-val");
    cljUnchecked   = (IFn.OL) Clj.fn("valhalla.bench.loop-probe", "csum-unchecked-val");
    cljUncheckedId = (IFn.OL) Clj.fn("valhalla.bench.loop-probe", "csum-unchecked-id");
    long j = javaIntIndex();
    if (j != javaLongIndex() || j != javaLongIndexChecked() || j != javaIntIndexIdentity()
        || j != cljChecked.invokePrim(vp) || j != cljUnchecked.invokePrim(vp) || j != cljUncheckedId.invokePrim(ip))
      throw new IllegalStateException("csum disagree");
  }

  @Benchmark public long javaIntIndex() {
    PPixel[] a = vp; long s = 0;
    for (int i = 0; i < a.length; i++) s += a[i].argb & 0xff;
    return s;
  }
  @Benchmark public long javaIntIndexIdentity() {
    IPPixel[] a = ip; long s = 0;
    for (int i = 0; i < a.length; i++) s += a[i].argb & 0xff;
    return s;
  }
  @Benchmark public long javaLongIndex() {
    PPixel[] a = vp; long s = 0; long n = a.length;
    for (long i = 0; i < n; i++) s += ((long) a[(int) i].argb) & 0xffL;
    return s;
  }
  /** Clojure's default semantics: long counter, overflow-checked add and inc. */
  @Benchmark public long javaLongIndexChecked() {
    PPixel[] a = vp; long s = 0; long n = a.length;
    for (long i = 0; i < n; i = Math.incrementExact(i)) s = Math.addExact(s, ((long) a[(int) i].argb) & 0xffL);
    return s;
  }
  @Benchmark public long cljCheckedValue()     { return cljChecked.invokePrim(vp); }
  @Benchmark public long cljUncheckedValue()   { return cljUnchecked.invokePrim(vp); }
  @Benchmark public long cljUncheckedIdentity() { return cljUncheckedId.invokePrim(ip); }
}
