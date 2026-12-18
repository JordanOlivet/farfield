#!/usr/bin/env bash
# Series of Farfield dev servers, one per loader and version pair, run one after the other.
# Edit PAIRS, WT, SUMMARY and CMDS. CMDS is a bash file of echo and sleep lines fed to each server's stdin.
set -u
WT=${WT:-$PWD}
SUMMARY=${SUMMARY:-$PWD/series.out}
CMDS=${CMDS:?set CMDS to the console script}
SCRIPTS=${SCRIPTS:-$(cd "$(dirname "$0")/../scripts" && pwd)}
PAIRS="neoforge:1.21.1 fabric:1.21.1 forge:1.20.1"

summarize() {
    local name=$1 log=$2
    {
        echo "##### $name"
        grep -a -m1 -o -E 'Done \([0-9.,]+ ?s\)' "$log"
        grep -a -o -E ' ([0-9]+|spawn): (waiting|running|done|paused|cancelled)[:,].{0,160}' "$log" | sort -u | head -8
        echo "farfield error lines: $(grep -a -i -E 'ERROR|Exception' "$log" | grep -a -i -c farfield)"
        grep -a -E 'BUILD (SUCCESSFUL|FAILED)' "$log" | tail -1
    } >> "$SUMMARY"
}

run_one() {
    local loader=$1 mc=$2 name="$1-$2" mcArg=""
    [ "$mc" = 1.21.1 ] || mcArg="-Pmc=$mc"
    powershell -NoProfile -ExecutionPolicy Bypass -File "$(cygpath -w "$SCRIPTS/wait-games.ps1")" || {
        echo "ABORT before $name: a game still runs" >> "$SUMMARY"
        exit 3
    }
    (sleep 60; bash "$CMDS"; sleep 20; echo stop) | (cd "$WT" && ./gradlew.bat ":$loader:runServer" $mcArg --no-daemon --console plain) > "$name.log" 2>&1
    summarize "$name" "$name.log"
}

: > "$SUMMARY"
for pair in $PAIRS; do
    run_one "${pair%%:*}" "${pair##*:}"
done
echo "series finished at $(date +%H:%M:%S)" >> "$SUMMARY"
