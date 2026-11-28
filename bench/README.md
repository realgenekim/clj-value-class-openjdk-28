# JMH benchmarks

A reproducible JMH version of the experiments in `docs/03-experiments.md` (E3, E6, E7, E8/E9),
plus a C2-vs-Graal comparison of the identity-carry gap.

```sh
bench/run-jmh.sh smoke                 # ~2 min, checks that everything runs
bench/run-jmh.sh full                  # ~70 min, the publishable numbers
bench/run-jmh.sh c2-25                 # ~18 min, identity-only, HotSpot JDK 25 (C2)
bench/run-jmh.sh graal                 # ~18 min, identity-only, GraalVM JDK 25 (Graal JIT)
bench/run-jmh.sh <config> --jvm /path/to/java_home   # run on another JDK
bench/run-jmh.sh <config> --include 'valhalla\.jmh\.E9Sim.*'   # subset (JMH regex)
```

Each run writes to `results/jmh/`:
- `<host>-<config>-<YYYY-MM-DD>.json`: raw JMH JSON (works with https://jmh.morethan.io)
- `.meta.txt`: CPU model, cores, memory, OS, power/governor, load at start, `java -version`, JIT
- `.log`: the full JMH console output
- `.md`: the summary table, also printed at the end of the run

A second run on the same day gets a `-HHMMSS` suffix. Nothing is overwritten.
To re-summarize: `clojure -M:jmh -m valhalla.bench.summarize results/jmh/<file>.json`.

## Configs

| config | benchmarks | JVM (default) | forks | warmup | measurement | profiler |
|---|---|---|---|---|---|---|
| `smoke` | all 26 | `$J28` | 1 | 1 × 1 s | 2 × 1 s | `-prof gc` |
| `full` | all 26 | `$J28` | 5 | 5 × 2 s | 10 × 2 s | `-prof gc` |
| `c2-25-smoke` | `Identity*` (4) | `$J25` | 1 | 3 × 5 s | 2 × 1 s | `-prof gc` |
| `c2-25` | `Identity*` (4) | `$J25` | 5 | 15 × 2 s | 10 × 2 s | `-prof gc` |
| `graal-smoke` | `Identity*` (4) | `$GRAAL_HOME` | 1 | 3 × 5 s | 2 × 1 s | `-prof gc` |
| `graal` | `Identity*` (4) | `$GRAAL_HOME` | 5 | 15 × 2 s | 10 × 2 s | `-prof gc` |

**Why the JIT-comparison configs warm up longer:** Graal compiles more slowly than C2. With a
1 s warmup, Graal's `IdentitySim mode=1` measured 49.8 ms/op and 384 MB/op, which looked like an
escape-analysis failure. It wasn't one: the hot method simply hadn't been compiled yet. With
longer warmup, warmup iterations ran at 58, 46, 50, 49 ms, then 10 ms, and measurement ran at
5.0 ms with near-zero allocation, after about 9 s. Both JITs get the same 30 s warmup so the
comparison is fair. Always check the `.log` warmup lines for a late step-change.

JDK resolution (environment variables, with sdkman defaults; the script never changes the sdkman default):

| variable | default | used for |
|---|---|---|
| `J28` | `~/.sdkman/candidates/java/28.0.0.0+ea.19-open` | compiling the harness (always); running `smoke`/`full` |
| `J25` | `~/.sdkman/candidates/java/25.0.2-open` | `c2-25*` |
| `GRAAL_HOME` | `~/.sdkman/candidates/java/25.0.2-graalce` | `graal*` |

Every fork uses `-Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g`. Value-class benchmarks
add `--enable-preview`. Flags live in each class's `@Fork(jvmArgs = ...)`. Do not pass
`-jvmArgs` to JMH: it would replace them. Each benchmark's setup checks the preview flag and
fails the trial if it doesn't match.

### Expected run time
JMH runs each benchmark × param combination in its own forks, so time ≈ combinations × forks ×
(warmup + measurement + JVM start, Clojure load and setup ≈ 3–6 s).
Measured overhead on an M2 is about 1 s per fork.
- `full`: 26 × 5 × (10 s + 20 s + ~1–2 s) ≈ **68–70 min**. Allow 80 min on a slower or busier box.
- `graal` / `c2-25`: 4 × 5 × (30 s + 20 s + ~2 s) ≈ **17–18 min** each.
- `smoke`: 1 min 43 s measured. `graal-smoke` / `c2-25-smoke`: about 1 min 15 s each.

## Benchmarks

| class | what | fork |
|---|---|---|
| `E3Accumulator.identity` / `.value` | 3-vector accumulator carried through `loop`, 10M iterations; `deftype IV3` vs `defvalue V3`, same `def-acc` macro. Score is **ns per iteration**, `gc.alloc.rate.norm` is **bytes per iteration** (`@OperationsPerInvocation`). | preview |
| `E6PixelCsumClj.identity` / `.value` | `valhalla.pixel/csum-id` vs `csum-val` over 10M pixels | preview |
| `E6PixelCsumJava.identity` / `.value` | Java control: `java/PixelCsum.java` with a JEP 401 `value class` | preview |
| `E9Sim.frame mode=1..6` | one frame (8 substeps) of `valhalla.viz/step!`, 150k particles. State is set up once per trial (seed 42) and keeps evolving. | preview |
| `E7BoxedPreview.run` / `E7BoxedNoPreview.run` | 5 `valhalla.boxed` workloads (`reduce-map-inc`, `transduce`, `reduce-double-acc`, `frequencies`, `boxed-loop-acc`) on the same JDK 28, with and without `--enable-preview` | both |
| `IdentityE3.identity` | E3 identity accumulator, no preview | no-preview |
| `IdentitySim.frame mode=1,3,5` | identity sim modes from `valhalla.bench.ident`, no preview | no-preview |

`Identity*` runs on any JDK 21+, so it is the C2-vs-Graal comparison. `viz.clj` defines a
`defvalue` class at load and so can't load without preview. `bench/clj/valhalla/bench/ident.clj`
therefore holds a copy of its identity-side sim. The copy was checked: after 200 frames of
20k particles from seed 42, modes 1, 3 and 5 give **bit-identical** particle arrays and eaten
counts to `viz/step!`.

## Design notes
- **Plain Java JMH, not jmh-clojure.** The suite needs a Java `value class` control compiled
  with `--enable-preview`, and preview and no-preview forks in the same run. Per-class
  `@Fork(jvmArgs)` handles both, and the output is the standard JMH JSON that Java reviewers
  already know. Benchmarks call Clojure through `clojure.java.api.Clojure`, using the primitive
  interfaces (`IFn.LO`, `IFn.OL`) where the fn has them. The calls are per op (ms-scale
  operations, or 10M iterations for E3), so call overhead is negligible.
- **Two javac passes.** The Clojure-calling classes are compiled `--release 21`, so they load
  in no-preview forks and on JDK 25. `E6PixelCsumJava` is compiled `--release 28
  --enable-preview` and only loads in a preview fork. The two passes' `META-INF/BenchmarkList`
  files are concatenated.
- Results go to the JMH Blackhole by returning them from each `@Benchmark` method.
- The `±` in the table is JMH's 99.9% confidence-interval half-width. In `smoke` (1 fork,
  2 iterations) it is meaningless or `n/a`. Use `full` for anything you publish.

## Linux setup (e.g. Anvil, x86_64)

```sh
curl -s "https://get.sdkman.io?rcupdate=false" | bash
source ~/.sdkman/bin/sdkman-init.sh
sdk list java | grep -E '28.*ea|graal|25\.0.*-open'
echo n | sdk install java 28.0.0.0+ea.19-open   # Valhalla EA. "n" = don't make it the default.
echo n | sdk install java 25.0.2-open           # C2 baseline
echo n | sdk install java 25.0.2-graalce        # Graal JIT
# Clojure CLI: https://clojure.org/guides/install_clojure (the linux-install script)
```

If sdkman no longer lists `28.0.0.0+ea.19-open`, download the Valhalla EA build from
https://jdk.java.net/valhalla/, unpack it anywhere, and run with `J28=/path/to/jdk-28`.
Use the same EA build on every machine you compare. Record the build in the write-up (it is in
`.meta.txt`).

## Quieting the machine (for `full`)
- **Linux:** close other workloads (`uptime` load near 0). Set the performance governor:
  `sudo cpupower frequency-set -g performance`. For lower variance, disable turbo: Intel
  `echo 1 | sudo tee /sys/devices/system/cpu/intel_pstate/no_turbo`, AMD
  `echo 0 | sudo tee /sys/devices/system/cpu/cpufreq/boost`. Report which you chose (the
  script records governor and turbo state in `.meta.txt`). Optionally pin the whole run with
  `taskset -c 2-7 bench/run-jmh.sh full`. Don't run on a noisy shared VM.
- **macOS:** plug into power, close browsers and IDEs, and disable sleep for the run:
  `caffeinate -dims bench/run-jmh.sh full`. Apple Silicon has no frequency controls, so expect
  wider error bars. Thermals matter on a fanless MacBook Air.
- Run each config twice on different days. If the two runs' CIs don't overlap, investigate
  before publishing.
