#!/bin/bash
# 16-bit numbers in the black hole, on a GPU driven from Clojure. Needs a GPU with cl_khr_fp16 and JDK 28 (see run28).
# bench/float16/run.sh laps | picture N FRAMES [fault] | physics N CALLS SUB | look N STEPS FILE.png
cd "$(dirname "$0")/../.." || exit 1; OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
export J28="${J28:-$HOME/.sdkman/candidates/java/28.0.0.0+ea.19-open}"; [ -x "$J28/bin/java" ] || { echo "no JDK 28 at $J28; set J28"; exit 1; }
"$J28/bin/javac" -d "$OUT" bench/opencl/StepsPlain.java bench/float16/Plot.java || exit 1
CP=${CP:-$(./run28 -Spath -M:valhalla)}; [ -n "$CP" ] || exit 1
r() { "$J28/bin/java" --enable-preview --add-modules=jdk.incubator.vector --enable-native-access=ALL-UNNAMED -Dclojure.compiler.direct-linking=true \
  -Djava.awt.headless=true -Xms3g -Xmx3g -cp "$CP:$OUT" clojure.main -m valhalla.picture "$@" 2>&1 | grep -v '^WARNING'; }
[ "$1" = laps ] || { r "$@"; exit; }
bad() { echo "CHECK FAILED: $1" >&2; exit 1; }
set -o pipefail
echo "== planted fault: way d must say DIFFERENT"; r picture 20000 8 fault > "$OUT/fault"; code=$?; cat "$OUT/fault"
[ $code = 2 ] && grep -q '^d .*DIFFERENT$' "$OUT/fault" || bad "the planted fault was not caught (exit $code)"
for lap in 1 2 3; do echo "== lap $lap"; r picture 200000 20 || bad "a picture that should be the same is not"
  r picture 2000000 16 || bad "a picture that should be the same is not"; r physics 2000000 12 1 && r physics 2000000 5 100 || bad "the 32-bit steps differ from plain Java"; done
