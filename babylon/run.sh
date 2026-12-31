#!/bin/bash
# GPU timings for docs/09 through Babylon/HAT. BABYLON_JDK = JDK built from the code-reflection branch;
# HAT_DIR = the hat folder of openjdk/babylon at that JDK's source revision, already built (mvn package).
# (Not named HAT: the toolkit reads a variable of that name itself.)
cd "$(dirname "$0")" || exit 1; : "${BABYLON_JDK:?}" "${HAT_DIR:?}"; OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT; B=$HAT_DIR/build
CP=$B/hat-core-1.0.jar:$B/hat-optkl-1.0.jar:$B/hat-backend-ffi-shared-1.0.jar:$B/hat-backend-ffi-opencl-1.0.jar
"$BABYLON_JDK/bin/javac" --enable-preview --release 28 --add-modules jdk.incubator.code -cp "$CP" -d "$OUT" BlackHoleGpu.java CosineGpu.java 2>&1 | grep -v '^Note'
j() { "$BABYLON_JDK/bin/java" --enable-preview --add-modules=jdk.incubator.code --enable-native-access=ALL-UNNAMED -Djava.library.path="$B" -cp "$OUT:$CP" "$@" 2>&1 | grep -E 'particles|^rows|Exception|DEVICE_NAME'; }
# The programs print WRONG and go on, so judge here: every planted fault caught, every lap line there and ok.
verdict() { local bad good; bad=$(sed '/^== lap 1$/,$d' "$1" | grep -v '^==' | grep -c ' WRONG$'); good=$(sed '1,/^== lap 1$/d' "$1" | grep -c ' ok$')
  [ "$bad" = "$2" ] && [ "$good" = "$3" ] && return 0; echo "CHECK FAILED: $bad of $2 planted faults caught, $good of $3 results ok" >&2; return 1; }
{ echo "== planted fault, must say WRONG"; j BlackHoleGpu 2000 50 1 fault; j CosineGpu 200 768 fault
for lap in 1 2 3; do echo "== lap $lap"; j BlackHoleGpu 2000 300 1; j BlackHoleGpu 200000 300 1; j BlackHoleGpu 200000 20 100; j BlackHoleGpu 2000000 40 1; j BlackHoleGpu 2000000 5 100; j CosineGpu 2000 768; done; } | tee "$OUT/log"
verdict "$OUT/log" 2 18
