#!/bin/bash
# GPU timings from Clojure through OpenCL, without Babylon: macOS (OpenCL is part of the system) or Linux with libOpenCL.so.1.
# Use: bench/opencl/run.sh        J28=/path/to/jdk28/home if it is not the SDKMAN one (see run28)
cd "$(dirname "$0")/../.." || exit 1; OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
export J28="${J28:-$HOME/.sdkman/candidates/java/28.0.0.0+ea.19-open}"; [ -x "$J28/bin/java" ] || { echo "no JDK 28 at $J28; set J28"; exit 1; }
"$J28/bin/javac" -d "$OUT" bench/opencl/StepsPlain.java || exit 1
CP=${CP:-$(./run28 -Spath -M:valhalla)}; [ -n "$CP" ] || exit 1   # CP: a ready classpath, where there is no clojure command
j() { "$J28/bin/java" --enable-preview --add-modules=jdk.incubator.vector --enable-native-access=ALL-UNNAMED -Dclojure.compiler.direct-linking=true -Xms2g -Xmx2g \
  -cp "$CP:$OUT" clojure.main -m valhalla.gpu-steps "$@" 2>&1 | grep -v '^WARNING: Using incubator'; }
# The programs print WRONG and go on, so judge here: every planted fault caught, every lap line there and ok.
verdict() { local bad good; bad=$(sed '/^== lap 1$/,$d' "$1" | grep -v '^==' | grep -c ' WRONG$'); good=$(sed '1,/^== lap 1$/d' "$1" | grep -c ' ok$')
  [ "$bad" = "$2" ] && [ "$good" = "$3" ] && return 0; echo "CHECK FAILED: $bad of $2 planted faults caught, $good of $3 results ok" >&2; return 1; }
{ echo "machine: $(uname -sm), $(sysctl -n machdep.cpu.brand_string 2>/dev/null || grep -m1 'model name' /proc/cpuinfo | sed 's/.*: //')"
echo "load at start: $(uptime | sed 's/.*average[s]*: //')"
echo "== planted fault, must say WRONG"; j 2000 50 1 fault
for lap in 1 2 3; do echo "== lap $lap"; j 2000 300 1; j 200000 300 1; j 200000 20 100; j 2000000 40 1; j 2000000 5 100; done
echo "load at end: $(uptime | sed 's/.*average[s]*: //')"; } | tee "$OUT/log"
verdict "$OUT/log" 1 15
