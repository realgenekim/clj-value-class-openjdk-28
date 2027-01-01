#!/usr/bin/env bash
set -euo pipefail

: "${BABYLON_JDK:?Set BABYLON_JDK to your Babylon JDK home (with jdk.incubator.code and jdk.incubator.vector)}"
: "${BLACKHOLE_REPO:?Set BLACKHOLE_REPO to a checkout with deps.edn :valhalla alias (for Clojure classpath)}"

DIR="$(cd "$(dirname "$0")" && pwd)"
JDK="$BABYLON_JDK"
REPO_DIR="$BLACKHOLE_REPO"
OUT="$DIR/build"
MODE="${1:-verify}"

mkdir -p "$OUT"

# Compile all Java sources cleanly from source (no pre-built class files required)
"$JDK/bin/javac" --add-modules jdk.incubator.code -d "$OUT" \
  "$DIR/src/Step.java" "$DIR/src/HorizonStep.java" "$DIR/src/BadIfs.java"
"$JDK/bin/javac" -d "$OUT" "$DIR/src/PlainFiss.java"
"$JDK/bin/javac" --add-modules jdk.incubator.vector -d "$OUT" "$DIR/src/HandVec.java"

# Resolve Clojure runtime classpath from BLACKHOLE_REPO without modifying it
CLJ_CP="$(cd "$REPO_DIR" && JAVA_HOME="$JDK" PATH="$JDK/bin:$PATH" clojure -Spath -M:valhalla)"
CP="$DIR:$OUT:$CLJ_CP"

run_jvm() {
  local extra_opts="$1"
  shift
  # shellcheck disable=SC2086
  "$JDK/bin/java" \
    --enable-preview \
    --add-modules=jdk.incubator.code,jdk.incubator.vector \
    -Dclojure.compiler.direct-linking=true \
    -Xms2g -Xmx2g \
    $extra_opts \
    -cp "$CP" \
    clojure.main -m reflect-vec "$@"
}

run_variant() {
  local spec="$1" mix="$2"
  case "$spec" in
    plain-java)      run_jvm ""                 race plain-java      "$mix" 200000 plain-java ;;
    plain-java-nosw) run_jvm "-XX:-UseSuperWord" race plain-java      "$mix" 200000 plain-java-nosw ;;
    fiss1024)        run_jvm ""                 race fiss1024        "$mix" 200000 fiss1024 ;;
    fiss1024-nosw)   run_jvm "-XX:-UseSuperWord" race fiss1024        "$mix" 200000 fiss1024-nosw ;;
    clojure-reflect) run_jvm ""                 race clojure-reflect "$mix" 200000 clojure-reflect ;;
    hand-vec)        run_jvm ""                 race hand-vec        "$mix" 200000 hand-vec ;;
    *) echo "Unknown variant: $spec" >&2; exit 2 ;;
  esac
}

if [[ "$MODE" == "verify" ]]; then
  echo "JDK: $("$JDK/bin/java" -version 2>&1 | head -n 1)"
  run_jvm "" verify
  exit 0
fi

if [[ "$MODE" == "race" ]]; then
  echo "=== GRAND TOUR LAST STOP: HORIZON-IF VECTOR RACE ==="
  echo "UTC: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "JDK: $("$JDK/bin/java" -version 2>&1 | head -n 1)"
  echo "Load before: $(cat /proc/loadavg)"
  echo ""

  # Mandatory verification gate before timing
  run_jvm "" verify
  echo ""

  # Rotated 3-lap fresh-JVM race across few / half / many (n = 200,000)
  for mix in few half many; do
    echo "--- Mix: $mix (n=200000, warm=400, timed=101, 3 fresh JVMs rotated) ---"
    for lap in 1 2 3; do
      echo "  [lap $lap] load: $(cat /proc/loadavg)"
      case "$lap" in
        1) order=(plain-java fiss1024 clojure-reflect hand-vec plain-java-nosw fiss1024-nosw) ;;
        2) order=(clojure-reflect hand-vec plain-java-nosw fiss1024-nosw plain-java fiss1024) ;;
        3) order=(plain-java-nosw fiss1024-nosw plain-java fiss1024 clojure-reflect hand-vec) ;;
      esac
      for spec in "${order[@]}"; do
        run_variant "$spec" "$mix"
      done
    done
    echo ""
  done

  echo "Load after: $(cat /proc/loadavg)"
  echo "UTC end: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  exit 0
fi

echo "Usage: $0 [verify|race]" >&2
exit 2
