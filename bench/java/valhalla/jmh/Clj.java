package valhalla.jmh;

import clojure.java.api.Clojure;
import clojure.lang.IFn;
import java.lang.management.ManagementFactory;

/** Tiny bridge: load a Clojure namespace and fetch a var's value. */
final class Clj {
  private Clj() {}

  static Object var(String ns, String name) {
    Clojure.var("clojure.core", "require").invoke(Clojure.read(ns));
    return ((clojure.lang.IDeref) Clojure.var(ns, name)).deref();
  }

  static IFn fn(String ns, String name) { return (IFn) var(ns, name); }

  /** Guard: fail the trial if the fork's flags are not what the class declares. */
  static void requirePreview(boolean expected) {
    boolean on = ManagementFactory.getRuntimeMXBean().getInputArguments().contains("--enable-preview");
    if (on != expected)
      throw new IllegalStateException("--enable-preview is " + on + " but this benchmark expects " + expected
          + " (were fork jvmArgs overridden on the command line?)");
  }
}
