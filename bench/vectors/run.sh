#!/bin/bash
# CPU timings for docs/09: correctness checks first, then two laps. Every figure comes from its own JVM.
# Use: bench/vectors/run.sh        J28=/path/to/jdk28/home if it is not the SDKMAN one (see run28)
cd "$(dirname "$0")/../.." || exit 1; H=bench/vectors; OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
export J28="${J28:-$HOME/.sdkman/candidates/java/28.0.0.0+ea.19-open}"; [ -x "$J28/bin/java" ] || { echo "no JDK 28 at $J28; set J28"; exit 1; }
N=$( (sysctl -n hw.ncpu 2>/dev/null || nproc) | head -1 )
echo "machine: $(uname -sm), $(sysctl -n machdep.cpu.brand_string 2>/dev/null || grep -m1 'model name' /proc/cpuinfo | sed 's/.*: //'), $N hardware threads"
echo "load at start: $(uptime | sed 's/.*average[s]*: //')"; "$J28/bin/java" -version 2>&1 | sed -n 2p; echo "commit $(git rev-parse --short HEAD)"
echo "== checks"; ./run28 -M:valhalla:test -e "$(cat $H/tests.clj)" > "$OUT/tests" 2>&1 || { cat "$OUT/tests"; echo "CHECKS FAILED, no timings"; exit 1; }; grep -E 'Ran|failures' "$OUT/tests"
"$J28/bin/javac" --add-modules jdk.incubator.vector -d "$OUT" $H/CosineCpu.java $H/StepsCpu.java 2>/dev/null || { echo "Java did not compile"; exit 1; }
for lap in 1 2; do
 echo "== lap $lap: one step, 200,000 particles, one thread"
 for m in value arrays simd simd32; do ./run28 -M:valhalla -m valhalla.blackhole 200000 500 $m 2>&1 | grep ms/step; done
 echo "== lap $lap: whole frame, 200,000 particles, 8 substeps; mode 3 arrays, mode 7 SIMD"
 for t in 1 "$N"; do for m in 3 7; do MODE=$m THREADS=$t ./run28 -M:valhalla $H/frame.clj 2>&1 | grep fps; done; done
 echo "== lap $lap: cosine similarity, one query against many rows"
 for r in 2000 50000; do for w in one all; do for v in plain simd; do "$J28/bin/java" --add-modules jdk.incubator.vector -cp "$OUT" CosineCpu $r 768 $v $w 2>&1 | grep '^rows'; done; done; done
 echo "== lap $lap: many steps a call, 32 bit, the opponent of the GPU"
 for n in 200000 2000000; do for u in 1 100; do for w in one all; do "$J28/bin/java" --add-modules jdk.incubator.vector -cp "$OUT" StepsCpu $n $u $w 2>&1 | grep particles; done; done; done
done; echo "load at end: $(uptime | sed 's/.*average[s]*: //')"
