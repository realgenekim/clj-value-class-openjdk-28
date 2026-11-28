# Value classes in Clojure (JDK 28, JEP 401 preview)

*How to get a real Valhalla value class from Clojure, and why `deftype` can't do it.*

## TL;DR

```clojure
(require '[valhalla.defvalue :refer [defvalue]])

(defvalue Vec3 [^double x ^double y ^double z])

(->Vec3 1.0 2.0 3.0)                                 ;=> #Vec3[1.0 2.0 3.0]
(.isValue Vec3)                                      ;=> true
(identical? (->Vec3 1.0 2.0 3.0) (->Vec3 1.0 2.0 3.0)) ;=> true  (== compares fields)
(.-x ^Vec3 (->Vec3 1.0 2.0 3.0))                     ;=> 1.0
(locking (->Vec3 1.0 2.0 3.0) :x)                    ;; throws java.lang.IdentityException
```

Run it on the JDK 28 EA with `--enable-preview` (use `./run28 -M:valhalla ...`; see the README).

## What a value class is, in bytecode

The JVM decides whether a class is a value class from its class file alone. Compile
`value record Vec3(double x, double y, double z) {}` with javac and run `javap -v` on it
(the `probe/` folder has this):

| | identity class (`Plain.java`) | value class (`Vec3.java`) |
|---|---|---|
| class file version | 72.0 | **72.65535** (minor 0xFFFF = "uses preview features") |
| class flags | `ACC_PUBLIC ACC_FINAL ACC_SUPER` (0x0031) | `ACC_PUBLIC ACC_FINAL` (0x0011): **no 0x0020** |
| field flags | `ACC_FINAL` | `ACC_PRIVATE ACC_FINAL ACC_STRICT_INIT` (0x0812) |
| constructor | `super()` first, then fields | **all `putfield`s first**, then `super()` |

Notes:
- Bit 0x0020 was `ACC_SUPER`. JEP 401 renames it **`ACC_IDENTITY`**. A class that has the bit
  is an identity class. A preview class file that lacks it is a value class.
- `ACC_STRICT_INIT` (0x0800) marks a *strict* field. It must be assigned before the
  superclass constructor runs, and it can never be seen in an unassigned state. That is what
  allows the JVM to copy a value object freely.

## Why `deftype` / `defrecord` / `gen-class` can't do it

Clojure's compiler emits every class as a **Java 8 (52.0) class file with `ACC_SUPER` set**.
- Any class file older than the preview format is an identity class by definition.
- Even in the new format, `ACC_SUPER` is now `ACC_IDENTITY`.
- Clojure's constructors also call `super()` first.

So every class the Clojure compiler makes is an identity class, and no type hint or option
changes that.

## How `defvalue` works

Source: `src/valhalla/defvalue.clj` (~100 lines). When the macro expands, it:

1. Builds the class bytes with the JDK's **`java.lang.classfile`** API (final since JDK 24):
   - `withVersion 72 65535`
   - `withFlags ACC_PUBLIC|ACC_FINAL` (no identity bit)
   - superclass `java.lang.Object`
   - one `public final strict` field per declared field
   - a constructor that `putfield`s every argument, then calls `Object.<init>`
2. Loads the bytes with `clojure.lang.Compiler/LOADER`'s `DynamicClassLoader.defineClass`, the
   same loader `deftype` uses, so the class can be redefined at the REPL.
3. Expands to `(import ...)`, a constructor fn `->Name`, and a `print-method`.

Fields can be `^double`, `^long`, `^int`, `^float`, or untagged (`Object`).
- Clojure fns can only take `long`/`double` primitives. So `->Name` takes `long`/`double`
  and narrows with `unchecked-int`/`unchecked-float`, which wraps like a Java cast.
- `(Name. ...)` with exact types also works.

You get `equals`, `hashCode` and `toString` from `Object` without generating anything, because
for a value object `Object.equals` is `==`, and `==` compares field values.

### Limitations

- **No AOT.** The class exists only in memory and is redefined each time the namespace loads.
- **No methods, interfaces, or protocols yet.** Write behaviour as fns over `(.-field v)`. Adding
  `:implements` would mean emitting method bodies with the ClassFile API.
- **No value class can extend another.** The superclass is always `Object`. JEP 401 allows
  abstract value superclasses, which `defvalue` doesn't support.
- `--enable-preview` is required at runtime. A JVM older than 28 throws
  `UnsupportedClassVersionError ... 72.65535` when the macro expands.
- Fields cannot be null-restricted (`Vec3!`). That is a future JEP, not in JDK 28.

## Using value objects from Clojure

- **Type-hint everything** (`^Vec3`). With `*warn-on-reflection*` on, an unhinted `(.-x v)` is
  reflective and ruins the benchmark.
- **Use direct linking** (`-Dclojure.compiler.direct-linking=true`, set in the `:valhalla` alias)
  so small fns like `v+` become static calls the JIT can inline.
- **Typed arrays**: `(make-array Vec3 n)`, hinted as `^valhalla.blackhole.Vec3/1` (Clojure 1.12
  array-class syntax).
- **`identical?` becomes field comparison** for value objects. Code that uses `identical?` as a
  cheap "same instance" check (caches, sentinels) behaves differently.
- **`locking`, `WeakReference` and identity-based maps** throw `IdentityException`.
- **JDK value-based classes become value classes under `--enable-preview`**: `Integer`, `Long`,
  `Double`, `Optional`, `java.time.*`, and others. Clojure's boxed numbers are exactly these, so
  a whole Clojure program behaves a little differently under `--enable-preview`. Simms (≈12:23)
  quotes a colleague seeing ~20% gains in a tool that heavily used `Integer`. A good next
  experiment for Clojure workloads.
