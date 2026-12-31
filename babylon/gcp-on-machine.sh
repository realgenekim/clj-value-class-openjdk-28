#!/bin/bash
# The part of gcp-gpu-run.sh that runs on the rented machine; it can be repeated there. Prints the timings.
# Needs an image with Nvidia's driver in it, and beside this folder: src, bench and jars (Clojure).
set -uo pipefail; cd "$(dirname "$0")/.." || exit 1; R=$PWD; B=${B:-$HOME/b}; export DEBIAN_FRONTEND=noninteractive
say() { echo "[$(date -u +%T)] $*" >&2; }
for i in $(seq 18); do nvidia-smi >/dev/null 2>&1 && break; sleep 10; done
nvidia-smi >/dev/null || { say "the driver does not answer"; sudo dmesg | grep -iE 'nvidia|NVRM' | tail -15 >&2; exit 1; }
say "driver answers"
command -v clinfo cmake g++ >/dev/null && [ -e /usr/include/CL/cl.h ] || { for i in $(seq 30); do sudo apt-get -qq update && break; sleep 5; done
  sudo apt-get -qq -o DPkg::Lock::Timeout=300 install -y ocl-icd-opencl-dev opencl-headers clinfo cmake g++ git xz-utils; } >apt.log 2>&1 || { tail -20 apt.log >&2; exit 1; }
clinfo -l | grep -q 'Device.*NVIDIA' || { say "no OpenCL device"; exit 1; }; say "OpenCL sees the GPU"
[ -f "$B/babylon/hat/build/libopencl_backend.so" ] || bash babylon/setup-linux.sh "$B" >setup.log 2>&1 || { tail -20 setup.log >&2; exit 1; }; say "Babylon and HAT are built"
export BABYLON_JDK=$B/jdk HAT_DIR=$B/babylon/hat J28=$B/jdk
echo "Google Cloud g2-standard-4, $(nvidia-smi --query-gpu=name,driver_version --format=csv,noheader), $(grep -m1 'model name' /proc/cpuinfo | sed 's/.*: //')"
echo "==== through Babylon"; bash babylon/run.sh || BAD=1; say "Babylon timings done"
echo "==== from Clojure through OpenCL"; CP=src:$(echo jars/*.jar | tr ' ' ':') bash bench/opencl/run.sh || BAD=1; say "Clojure timings done"
echo "==== HAT matrix example, results checked"; cd "$HAT_DIR" || exit 1
for s in 1024 4096; do timeout 300 "$J28/bin/java" @.ffi-opencl-example matmul.Main --size=$s --iterations=20 $([ $s = 1024 ] && echo --check || echo --skip-sequential) 2>&1 | grep -E 'correct|wrong'
  echo "size $s, ns per run: $(tail -n +2 table-results-mxm-2DTILING-$s.csv | tr '\n' ' ')"; done
[ -z "${BAD:-}" ]   # a failed check above fails the whole run
