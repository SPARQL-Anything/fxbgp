#!/bin/bash
# RQ2 load-then-query rerun with a 4 GB heap, on the original RQ2 inputs (rebuttal).
# Usage: bash stream-performance-evaluation/execute_rq2_ltq_4g.sh <experiments_rq2_folder> [runs]
set -u
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$SCRIPT_DIR"
source functions.sh

RQ2="${1:?path to web-conf-2026-experiments/rq2}"
RUNS="${2:-1}"
IN_CSV="$RQ2/csv/input_csv"; IN_JSON="$RQ2/json/input_json"; IN_XML="$RQ2/xml/input_xml"
JAR="$REPO/target/fxbgp-test-executor-1.2.0.stream.jar"
OUT="$SCRIPT_DIR/results-rq2-ltq-4g-original"
MEM=4096; EXECUTOR="materialisation"; SIZE=100000; TIMEOUT=5

for f in "$JAR" "$IN_CSV/100000.csv" "$IN_JSON/100000_H=2_K=1000.json" "$IN_XML/100000_H=2_K=1000T.xml"; do
  [ -e "$f" ] || { echo "Missing: $f"; exit 1; }
done
mkdir -p "$OUT/csv" "$OUT/json" "$OUT/xml"

for ((RUN=1; RUN<=RUNS; RUN++)); do
  for ((TPs=1; TPs<=10; TPs++)); do
    for ((VARs=1; VARs<=TPs*2+1; VARs++)); do
      for P in 0 1; do
        echo "$(date '+%H:%M:%S') csv H_1 $TPs $VARs $P"
        monitor-query-stream $JAR $MEM $IN_CSV H_1 $TPs $VARs $P $SIZE csv $EXECUTOR "$OUT/csv" $RUN $TIMEOUT
      done
    done
  done
  for QT in "H=2_K=1000" "H=3_K=100" "H=4_K=32" "H=5_K=16" "H=6_K=10"; do
    for ((TPs=1; TPs<=10; TPs++)); do
      for ((VARs=1; VARs<=TPs*2+1; VARs++)); do
        for P in 0 1; do
          echo "$(date '+%H:%M:%S') json $QT $TPs $VARs $P"
          monitor-query-stream $JAR $MEM $IN_JSON $QT $TPs $VARs $P $SIZE json $EXECUTOR "$OUT/json" $RUN $TIMEOUT
        done
      done
    done
  done
  for QT in "H=2_K=1000T" "H=3_K=100T" "H=4_K=32T" "H=5_K=16T" "H=6_K=10T"; do
    for ((TPs=3; TPs<=10; TPs++)); do
      for ((VARs=1; VARs<=TPs*2+1; VARs++)); do
        for P in 0 1; do
          echo "$(date '+%H:%M:%S') xml $QT $TPs $VARs $P"
          monitor-query-stream $JAR $MEM $IN_XML $QT $TPs $VARs $P $SIZE xml $EXECUTOR "$OUT/xml" $RUN $TIMEOUT
        done
      done
    done
  done
done
echo "Done. Results in $OUT/{csv,json,xml}/time.tsv"

