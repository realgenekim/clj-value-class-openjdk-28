#!/usr/bin/env bash
# The full publication sequence on one box, with a noise receipt alongside.
#   J28=... GRAAL_ORACLE=... GRAAL_CE=... bench/run-all.sh
# 1. smoke (platform sanity)  2. full (JDK 28 EA: identity vs value, ~70 min)
# 3. graal on Oracle GraalVM, graal on GraalVM CE, and C2 on the SAME CE build
#    (-XX:-UseJVMCICompiler): only the JIT differs.  (~18 min each)
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; cd "$ROOT"
# One run per checkout: a second run-all wipes bench/target under the first one (2026-10-14
# incident: a late-starting duplicate killed the M2's C2 stage). mkdir is an atomic lock.
LOCK="$ROOT/bench/.run-all.lock"
if ! mkdir "$LOCK" 2>/dev/null; then
  echo "REFUSING: another run-all holds $LOCK (pid $(cat "$LOCK/pid" 2>/dev/null || echo ?))." >&2
  echo "If it is truly dead, remove the lock directory and retry." >&2
  exit 3
fi
echo $$ > "$LOCK/pid"
LOG="results/jmh/$(uname -n | cut -d. -f1)-run-all-$(date +%Y-%m-%d-%H%M%S)"
mkdir -p results/jmh
# noise receipt: load + steal (Linux) or load + thermal state (macOS), every 30 s
( while true; do
    echo "== $(date '+%H:%M:%S') $(uptime | sed 's/.*load average[s]*: /load /')"
    if [ "$(uname -s)" = Darwin ]; then pmset -g therm 2>/dev/null | grep -iE 'CPU_Speed_Limit|thermal|level' ; else vmstat 1 2 | tail -1; fi
    sleep 30; done ) > "$LOG.noise.txt" 2>&1 &
NOISE=$!
trap 'kill $NOISE 2>/dev/null; rm -rf "$LOCK"' EXIT
step() { echo "######## $(date '+%H:%M:%S') $*" | tee -a "$LOG.steps.txt"; "$@" >> "$LOG.steps.txt" 2>&1; echo "######## exit $? $(date '+%H:%M:%S')" | tee -a "$LOG.steps.txt"; }
step bench/run-jmh.sh smoke
step bench/run-jmh.sh full
step bench/run-jmh.sh graal --jvm "$GRAAL_ORACLE" --tag oracle
step bench/run-jmh.sh graal --jvm "$GRAAL_CE" --tag ce
step bench/run-jmh.sh c2-25 --jvm "$GRAAL_CE" --jvm-append "-XX:-UseJVMCICompiler" --tag c2-on-ce-build
echo "######## ALL DONE $(date '+%H:%M:%S')" | tee -a "$LOG.steps.txt"
