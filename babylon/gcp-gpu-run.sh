#!/bin/bash
# Rents one Google Cloud machine with an Nvidia L4, runs the GPU timings, brings the results home, deletes the machine.
#   PROJECT=my-project babylon/gcp-gpu-run.sh          other zones: ZONES="us-west1-a us-east4-a"
# The image has Nvidia's driver in it: installing driver 580 on the plain Ubuntu image built, loaded and then did not answer (30 Dec 2026).
# KEEP=1 leaves the machine up when the timings fail, so that it can be repaired and used instead of rented again.
# Three stops, so that it cannot run on: this script deletes the machine when it ends or fails; Google deletes it
# by itself after 90 minutes (LIMIT); the disk goes with the machine. No service account, no logins on it.
# The ssh key that gcloud adds goes on this machine only, not into the project.
set -uo pipefail; cd "$(dirname "$0")/.." || exit 1; : "${PROJECT:?set PROJECT}"
VM=blackhole-gpu-$(date +%s); ZONES=${ZONES:-us-central1-a us-central1-b us-west1-a us-east4-a us-east1-b}; ZONE=
G() { gcloud --project "$PROJECT" --quiet "$@"; }
gone() { [ -n "$ZONE" ] || return 0; for i in 1 2 3 4 5; do G compute instances delete "$VM" --zone "$ZONE" --delete-disks=all 2>&1 | tail -1
    left=$(G compute instances list --filter="name=$VM" --format='value(name)') && [ -z "$left" ] && { echo "machine $VM is deleted"; ZONE=; return 0; }; sleep 10; done
  echo "NOT DELETED: $VM in $ZONE. Delete it by hand (Google does it ${LIMIT:-90m} after its start)."; return 1; }
trap gone EXIT; trap 'exit 130' INT TERM
for z in $ZONES; do echo "asking for an L4 in $z"; ZONE=$z      # set before the call: a create that breaks off may still have made it
  G compute instances create "$VM" --zone "$z" --machine-type=g2-standard-4 --maintenance-policy=TERMINATE \
    --max-run-duration="${LIMIT:-90m}" --instance-termination-action=DELETE --no-service-account --no-scopes --metadata=block-project-ssh-keys=TRUE \
    --image-family=ubuntu-accelerator-2404-amd64-with-nvidia-580 --image-project=ubuntu-os-accelerator-images --boot-disk-size=50GB --boot-disk-auto-delete --no-shielded-secure-boot && break
  gone || exit 1; done
[ -n "$ZONE" ] || { echo "no zone gave a machine (sold out, or the project's GPU quota is 0)"; exit 1; }
S() { G compute ssh "$VM" --zone "$ZONE" --command "$1"; }
for i in $(seq 20); do S true 2>/dev/null && break; [ "$i" = 20 ] && { echo "no ssh"; exit 1; }; sleep 10; done
J=$(mktemp -d); mkdir "$J/jars"; ./run28 -Spath -M:valhalla | tr ':' '\n' | grep '\.jar$' | xargs -I{} cp {} "$J/jars/" || exit 1   # Clojure itself
COPYFILE_DISABLE=1 tar czf - babylon src bench/opencl -C "$J" jars | S 'mkdir -p r && tar xzf - -C r 2>/dev/null' || exit 1; rm -rf "$J"
O=results/babylon/gpu-nvidia-l4.txt; mkdir -p results/babylon; T=$(mktemp)
S 'bash r/babylon/gcp-on-machine.sh' | tee "$T"; [ "${PIPESTATUS[0]}" = 0 ] || BAD=1
# The programs print WRONG and go on, so count here: every line must say ok, except the two planted faults of Babylon and the one of Clojure.
if [ -z "${BAD:-}" ] && [ "$(grep -v '^==' "$T" | grep -c 'WRONG$')" = 3 ] && [ "$(grep -c '| ok$' "$T")" = 30 ]; then mv "$T" "$O"; echo "results are in $O"; exit 0; fi
echo "no good result, see $T"
if [ -n "${KEEP:-}" ]; then trap - EXIT; echo "KEPT for repair: $VM in $ZONE. Google deletes it after ${LIMIT:-90m}. By hand:"
  echo "  gcloud --project $PROJECT compute instances delete $VM --zone $ZONE --delete-disks=all"; fi
exit 1
