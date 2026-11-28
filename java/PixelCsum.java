// David Simms' Devoxx 2026 slide (~10:45), identity vs value side by side.
public class PixelCsum {
  static final class IPixel { final int argb; IPixel(int argb) { this.argb = argb; } }
  static final value class VPixel { final int argb; VPixel(int argb) { this.argb = argb; } }

  static long csumI(IPixel[] pixels) { long sum = 0; for (IPixel p : pixels) sum += p.argb & 0xff; return sum; }
  static long csumV(VPixel[] pixels) { long sum = 0; for (VPixel p : pixels) sum += p.argb & 0xff; return sum; }

  public static void main(String[] a) {
    int n = 10_000_000;
    IPixel[] ip = new IPixel[n]; VPixel[] vp = new VPixel[n];
    for (int i = 0; i < n; i++) { int v = (int) (i * 2654435761L); ip[i] = new IPixel(v); vp[i] = new VPixel(v); }
    long s = 0;
    for (int r = 0; r < 3; r++) {
      for (int w = 0; w < 20; w++) { s += csumI(ip); s += csumV(vp); }
      long t = System.nanoTime(); for (int k = 0; k < 50; k++) s += csumI(ip); double mi = (System.nanoTime() - t) / 50 / 1e6;
      t = System.nanoTime(); for (int k = 0; k < 50; k++) s += csumV(vp); double mv = (System.nanoTime() - t) / 50 / 1e6;
      System.out.printf("java  identity %.3f ms  value %.3f ms  gain %+.0f%%%n", mi, mv, (mi / mv - 1) * 100);
    }
    System.out.println(s == 42 ? "" : "(sink ok)");
  }
}
