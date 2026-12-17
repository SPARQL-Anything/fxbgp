#!/bin/bash
# RQ1 runtime curve, 10K-500K rows, both executors (rebuttal).
# Usage (from anywhere):
#   bash stream-performance-evaluation/execute_rq1_runtime_curve.sh            # pattern H_1 1 3 1
#   bash stream-performance-evaluation/execute_rq1_runtime_curve.sh --with-1024  # also H_1 10 11 0 (1024 BTPs, ~1 h)

set -u
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$SCRIPT_DIR"
source functions.sh

JAR="$REPO/target/fxbgp-test-executor-1.2.0.stream.jar"
INPUT="$REPO/target/test-classes/io/github/sparqlanything/fxbgp/stream/performance/performance-test/input"
OUT="$SCRIPT_DIR/results-rq1-runtime-curve"
MEM=4096        # same as RQ1
TIMEOUT=120     # minutes per run

for f in "$JAR" "$INPUT/10000.csv" "$INPUT/100000.csv" "$INPUT/500000.csv"; do
  [ -e "$f" ] || { echo "Missing: $f"; exit 1; }
done
mkdir -p "$OUT"

run() {  # pattern TPs VARs PVARs size executor
  echo "$(date '+%H:%M:%S') $*"
  monitor-query-stream "$JAR" $MEM "$INPUT" $1 $2 $3 $4 $5 csv $6 "$OUT" 1 $TIMEOUT
  tail -1 "$OUT/time.tsv"
}

# Pattern of RQ1 with load-then-query data at 10K-500K (6 BTPs)
for N in 10000 100000 500000; do
  run H_1 1 3 1 $N materialisation
  run H_1 1 3 1 $N stream
done

# Optional: expensive pattern (1024 BTPs)
if [ "${1:-}" = "--with-1024" ]; then
  for N in 10000 100000 500000; do
    run H_1 10 11 0 $N materialisation
    run H_1 10 11 0 $N stream
  done
fi

echo "Done. Results in $OUT/time.tsv"
cat "$OUT/time.tsv"
