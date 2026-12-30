#!/bin/bash
# Rents one Google Cloud machine with an Nvidia L4, runs the GPU timings, brings the results home, deletes the machine.
#   PROJECT=my-project babylon/gcp-gpu-run.sh          other zones: ZONES="us-west1-a us-east4-a"
# Three stops, so that it cannot run on: this script deletes the machine when it ends or fails; Google deletes it
# by itself after 90 minutes; the disk goes with the machine. No service account, no logins on it.
set -uo pipefail; cd "$(dirname "$0")/.." || exit 1; : "${PROJECT:?set PROJECT}"
VM=blackhole-gpu-$(date +%s); ZONES=${ZONES:-us-central1-a us-central1-b us-west1-a us-east4-a us-east1-b}; ZONE=
G() { gcloud --project "$PROJECT" --quiet "$@"; }
gone() { [ -n "$ZONE" ] || return 0; for i in 1 2 3 4 5; do G compute instances delete "$VM" --zone "$ZONE" --delete-disks=all 2>&1 | tail -1
    left=$(G compute instances list --filter="name=$VM" --format='value(name)') && [ -z "$left" ] && { echo "machine $VM is deleted"; ZONE=; return 0; }; sleep 10; done
  echo "NOT DELETED: $VM in $ZONE. Delete it by hand (Google does it 90 minutes after its start)."; return 1; }
trap gone EXIT; trap 'exit 130' INT TERM
for z in $ZONES; do echo "asking for an L4 in $z"; ZONE=$z      # set before the call: a create that breaks off may still have made it
  G compute instances create "$VM" --zone "$z" --machine-type=g2-standard-4 --maintenance-policy=TERMINATE \
    --max-run-duration=90m --instance-termination-action=DELETE --no-service-account --no-scopes \
    --image-family=ubuntu-2404-lts-amd64 --image-project=ubuntu-os-cloud --boot-disk-size=50GB --boot-disk-auto-delete --no-shielded-secure-boot && break
  gone || exit 1; done
[ -n "$ZONE" ] || { echo "no zone gave a machine (sold out, or the project's GPU quota is 0)"; exit 1; }
S() { G compute ssh "$VM" --zone "$ZONE" --command "$1"; }
for i in $(seq 20); do S true 2>/dev/null && break; [ "$i" = 20 ] && { echo "no ssh"; exit 1; }; sleep 10; done
tar czf - babylon | S 'mkdir -p r && tar xzf - -C r' || exit 1
S 'cat > a.sh <<"X"
set -e; export DEBIAN_FRONTEND=noninteractive; for i in $(seq 30); do sudo apt-get -qq update && break; sleep 5; done
sudo apt-get -qq -o DPkg::Lock::Timeout=300 install -y linux-headers-$(uname -r) nvidia-headless-580-server-open nvidia-utils-580-server libnvidia-compute-580-server ocl-icd-opencl-dev opencl-headers clinfo cmake g++ git xz-utils >apt.log 2>&1 || { tail -20 apt.log; exit 1; }
sudo modprobe nvidia; nvidia-smi --query-gpu=name,driver_version,memory.total --format=csv,noheader; clinfo -l
X
bash a.sh' || exit 1
S 'bash r/babylon/setup-linux.sh $HOME/b 2>&1 | tail -5; test -f b/babylon/hat/build/libopencl_backend.so' || exit 1
O=results/babylon/gpu-nvidia-l4.txt; mkdir -p results/babylon
S '{ echo "Google Cloud g2-standard-4, $(nvidia-smi --query-gpu=name,driver_version --format=csv,noheader), $(grep -m1 "model name" /proc/cpuinfo)"; export BABYLON_JDK=$HOME/b/jdk HAT_DIR=$HOME/b/babylon/hat; timeout 1200 bash r/babylon/run.sh
 echo "== HAT matrix example, results checked"; cd $HAT_DIR; for s in 1024 4096; do timeout 300 $BABYLON_JDK/bin/java @.ffi-opencl-example matmul.Main --size=$s --iterations=20 $([ $s = 1024 ] && echo --check || echo --skip-sequential) 2>&1 | grep -E "correct|wrong"; echo "size $s, ns per run: $(tail -n +2 table-results-mxm-2DTILING-$s.csv | tr "\n" " ")"; done; }' | tee "$O"
grep -q 'particles.*| ok' "$O" && echo "results are in $O" || { echo "no good result in $O"; exit 1; }
