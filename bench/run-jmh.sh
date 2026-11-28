#!/usr/bin/env bash
# JMH suite for valhalla-test. Works on macOS and Linux (x86_64 / aarch64).
#
#   bench/run-jmh.sh <config> [--jvm JAVA_HOME] [--include REGEX] [--jvm-append "FLAGS"] [--tag NAME]
#     --jvm-append  extra fork flags via JMH -jvmArgsAppend (keeps each class's @Fork flags),
#                   e.g. "-XX:-UseJVMCICompiler" = C2 on a GraalVM build
#     --tag         label added to the output file names
#
# configs (see bench/README.md):
#   smoke        all benchmarks, forks 1, warmup 1x1s, measurement 2x1s, -prof gc  (~5 min)
#   full         all benchmarks, forks 5, warmup 5x2s, measurement 10x2s, -prof gc (~70 min)
#   graal-smoke  identity-only benchmarks on GraalVM (JDK 25), forks 1, warmup 3x5s, meas. 2x1s
#   graal        identity-only benchmarks on GraalVM (JDK 25), forks 5, warmup 15x2s, meas. 10x2s
#   c2-25-smoke  same as graal-smoke on HotSpot JDK 25 (the C2 baseline for graal)
#   c2-25        same as graal on HotSpot JDK 25
#
# JDK resolution (env overrides, sdkman defaults; the sdkman default JDK is never changed):
#   J28         JDK 28 Valhalla EA: compiles the harness; runs smoke/full
#   GRAAL_HOME  GraalVM JDK 25 for graal*
#   J25         HotSpot JDK 25 for c2-25*
#   --jvm PATH  runs the benchmarks on this JAVA_HOME instead (compilation still uses J28)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${SDKMAN_DIR:-$HOME/.sdkman}/candidates/java"
J28="${J28:-$SDK/28.0.0.0+ea.19-open}"
GRAAL_HOME="${GRAAL_HOME:-$SDK/25.0.2-graalce}"
J25="${J25:-$SDK/25.0.2-open}"

usage() { sed -n '2,23p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }

CONFIG="${1:-}"; case "$CONFIG" in ""|-h|--help) usage ;; esac; shift
RUN_JVM=""; INCLUDE=""; JVM_APPEND=""; TAG=""
while [ $# -gt 0 ]; do
  case "$1" in
    --jvm) RUN_JVM="$2"; shift 2 ;;
    --include) INCLUDE="$2"; shift 2 ;;
    --jvm-append) JVM_APPEND="$2"; shift 2 ;;
    --tag) TAG="$2"; shift 2 ;;
    -h|--help) usage ;;
    *) echo "unknown argument: $1" >&2; usage ;;
  esac
done

SMOKE=(-f 1 -wi 1 -w 1s -i 2 -r 1s)
FULL=(-f 5 -wi 5 -w 2s -i 10 -r 2s)
# JIT comparison (C2 vs Graal): Graal compiles more slowly. Measured on an M2, Graal needed
# ~9 s of warmup before IdentitySim mode 1 left its 49 ms/op pre-compiled state for 5 ms/op.
# Both JITs get the same, longer warmup.
JIT_SMOKE=(-f 1 -wi 3 -w 5s -i 2 -r 1s)
JIT_FULL=(-f 5 -wi 15 -w 2s -i 10 -r 2s)
ALL='valhalla\.jmh\..*'
IDENT='valhalla\.jmh\.Identity.*'
case "$CONFIG" in
  smoke)       OPTS=("${SMOKE[@]}"); DEF_INC="$ALL";   DEF_JVM="$J28" ;;
  full)        OPTS=("${FULL[@]}");  DEF_INC="$ALL";   DEF_JVM="$J28" ;;
  graal-smoke) OPTS=("${JIT_SMOKE[@]}"); DEF_INC="$IDENT"; DEF_JVM="$GRAAL_HOME" ;;
  graal)       OPTS=("${JIT_FULL[@]}"); DEF_INC="$IDENT"; DEF_JVM="$GRAAL_HOME" ;;
  c2-25-smoke) OPTS=("${JIT_SMOKE[@]}"); DEF_INC="$IDENT"; DEF_JVM="$J25" ;;
  c2-25)       OPTS=("${JIT_FULL[@]}"); DEF_INC="$IDENT"; DEF_JVM="$J25" ;;
  *) echo "unknown config: $CONFIG" >&2; usage ;;
esac
RUN_JVM="${RUN_JVM:-$DEF_JVM}"
INCLUDE="${INCLUDE:-$DEF_INC}"

for j in "$J28" "$RUN_JVM"; do
  [ -x "$j/bin/java" ] || { echo "no java at $j/bin/java (set J28 / GRAAL_HOME / J25 or pass --jvm)" >&2; exit 1; }
done
command -v clojure >/dev/null || { echo "clojure CLI not found on PATH (https://clojure.org/guides/install_clojure)" >&2; exit 1; }

# ---------------------------------------------------------------------------
# Build. Two javac passes, both with the JMH annotation processor:
#   1. Clojure-calling benchmarks, --release 21 (no preview bits), so they load in
#      no-preview forks and on JDK 25 (Graal / C2 baseline).
#   2. E6PixelCsumJava, --release 28 --enable-preview (it declares a `value class`);
#      only ever loaded in a preview fork.
# The two META-INF/BenchmarkList (and CompilerHints) files are concatenated.
cd "$ROOT"
echo "== build (javac from $J28)"
CP="$(JAVA_HOME="$J28" PATH="$J28/bin:$PATH" clojure -Spath -M:jmh)"
T="$ROOT/bench/target"
rm -rf "$T"; mkdir -p "$T/c1" "$T/c2" "$T/classes/META-INF"
"$J28/bin/javac" -proc:full --release 21 -cp "$CP" -d "$T/c1" bench/java/valhalla/jmh/*.java
"$J28/bin/javac" -proc:full --release 28 --enable-preview -Xlint:-preview -cp "$CP:$T/c1" -d "$T/c2" \
  bench/java-preview/valhalla/jmh/*.java
cp -R "$T/c1/." "$T/classes/"; cp -R "$T/c2/." "$T/classes/"
for f in BenchmarkList CompilerHints; do
  cat "$T/c1/META-INF/$f" "$T/c2/META-INF/$f" > "$T/classes/META-INF/$f" 2>/dev/null || true
done

# ---------------------------------------------------------------------------
# Output paths and host metadata.
HOST="$(uname -n | cut -d. -f1)"
DATE="$(date +%Y-%m-%d)"
OUT="$ROOT/results/jmh"; mkdir -p "$OUT"
BASE="$OUT/$HOST-$CONFIG${TAG:+-$TAG}-$DATE"
[ -e "$BASE.json" ] && BASE="$BASE-$(date +%H%M%S)"   # never overwrite an earlier run

case "$(uname -s)" in
  Darwin)
    CPU="$(sysctl -n machdep.cpu.brand_string)"
    CORES="$(sysctl -n hw.ncpu) logical ($(sysctl -n hw.perflevel0.physicalcpu 2>/dev/null || echo ?) performance cores)"
    MEM="$(( $(sysctl -n hw.memsize) / 1073741824 )) GiB"
    OSV="macOS $(sw_vers -productVersion) ($(uname -srm))"
    POWER="$(pmset -g batt 2>/dev/null | head -1 || true)" ;;
  *)
    CPU="$(grep -m1 -E 'model name|Model' /proc/cpuinfo | cut -d: -f2- | sed 's/^ *//' || echo unknown)"
    CORES="$(nproc) logical"
    MEM="$(awk '/MemTotal/ {printf "%.0f GiB", $2/1048576}' /proc/meminfo)"
    OSV="$( (. /etc/os-release 2>/dev/null && echo "$PRETTY_NAME") || echo Linux) ($(uname -srm))"
    GOV="$(cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null || echo n/a)"
    TURBO="$(cat /sys/devices/system/cpu/intel_pstate/no_turbo 2>/dev/null || cat /sys/devices/system/cpu/cpufreq/boost 2>/dev/null || echo n/a)"
    POWER="governor $GOV; intel no_turbo/boost $TURBO" ;;
esac

{
  echo "host:      $HOST"
  echo "date:      $(date '+%Y-%m-%d %H:%M:%S %Z')"
  echo "config:    $CONFIG   include: $INCLUDE"
  echo "jmh opts:  ${OPTS[*]} -prof gc"
  echo "cpu:       $CPU"
  echo "cores:     $CORES"
  echo "memory:    $MEM"
  echo "os:        $OSV"
  echo "power:     $POWER"
  echo "load:      $(uptime | sed 's/.*load average[s]*: //') (at start)"
  echo "clojure:   $(basename "$(echo "$CP" | tr ':' '\n' | grep -m1 'org/clojure/clojure/')" .jar)"
  echo "java_home: $RUN_JVM"
  echo "jvm append: ${JVM_APPEND:-none}"
  "$RUN_JVM/bin/java" -version 2>&1 | sed 's/^/java:      /'
  "$RUN_JVM/bin/java" $JVM_APPEND -XX:+PrintFlagsFinal -version 2>/dev/null \
    | awk '/ UseJVMCICompiler / {j=$4} END {print "jit:       " (j=="true" ? "Graal (UseJVMCICompiler=true)" : "C2 (UseJVMCICompiler=" (j=="" ? "absent" : j) ")")}'
} > "$BASE.meta.txt"
cat "$BASE.meta.txt"

# ---------------------------------------------------------------------------
# Run. Fork flags come from each class's @Fork(jvmArgs=...); never pass -jvmArgs here
# (it would replace them; each benchmark's setup refuses a mismatched preview flag).
echo "== jmh $CONFIG -> $BASE.json"
START=$(date +%s)
"$RUN_JVM/bin/java" -Xmx1g -cp "$CP" org.openjdk.jmh.Main "$INCLUDE" \
  "${OPTS[@]}" ${JVM_APPEND:+-jvmArgsAppend "$JVM_APPEND"} -prof gc -foe true -rf json -rff "$BASE.json" 2>&1 | tee "$BASE.log"
echo "== wall: $(( ($(date +%s) - START) / 60 )) min $(( ($(date +%s) - START) % 60 )) s"

# ---------------------------------------------------------------------------
echo "== summary ($BASE.md)"
JAVA_HOME="$J28" PATH="$J28/bin:$PATH" clojure -M:jmh -m valhalla.bench.summarize "$BASE.json"
