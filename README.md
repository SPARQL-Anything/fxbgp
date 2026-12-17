# Bounded-Memory Basic Graph Pattern Evaluation over Tree-Shaped Data (Implementation)

## Compile
Compile without tests.

```bash
mvn clean install -DskipTests
```
## Generate executable jar

```bash
mvn install -DskipTests -Pgenerate-jar
```
Produces `target/fxbgp-test-executor-1.2.0-SNAPSHOT.jar` (the main class is `io.github.sparqlanything.fxbgp.RunExecutionTests`).

## Generate Data

To generate the data used in the experiments run

```bash
mvn test -Dtest=io.github.sparqlanything.fxbgp.stream.performance.PerformanceTest
```

The generated data will be under `target/test-classes/io/github/sparqlanything/fxbgp/stream/performance/performance-test/input`.

Notes on the generator:
- `generateDataRQ1` produces the RQ1 CSV files (10K–2M rows) and the CSV queries.
- `generateData` produces the RQ2 inputs. In this branch its size is set to `100_000` (it was `10_000`),
  which yields the RQ2 configurations `H=2_K=1000`, `H=3_K=100`, `H=4_K=32`, `H=5_K=16`, `H=6_K=10`.
- Queries are reproducible (seeded `Random(42)`), but data values are not: regenerated files differ
  from the original ones (e.g. `100000.csv` differs from the first byte), so result counts of BGPs
  with constants can differ. To reproduce the original numbers, use the original RQ2 inputs
  (`rq2/{csv,json,xml}/input_*` in the experiment archive), not regenerated ones.

## Execution traces

The traces of the experiments for the research questions RQ1 and RQ2 are contained in `execution_traces.zip`.
More about the execution traces and how to reproduce the experiments can be found in the README file of the archive.
The archive contains the stream (BMA) traces; the RQ2 load-then-query traces at 50 MB
(`rq2/*/result-materialisation-performance-*`) and the BMA reruns (`rq2/*/stream-performance-*-rerun`)
are in the full experiment archive (separate experiment archive).

### Measurement procedure
- Both executors are run by `RunExecutionTests`; the timer covers the whole execution, including the
  consumption of every solution (`countResults`).
- `stream-performance-evaluation/functions.sh` (`monitor-query-stream`) starts one JVM per run with `-Xmx`,
  appends the result line to `time.tsv`, writes stderr to `ERR_*.tsv` and samples the process with
  `ps -o pid,%cpu,%mem,vsz,rss` every 0.2 s into `MEM_*.tsv`.
- `time.tsv` columns: size, [format], pattern, TPs, VARs, PVARs, BTPs, [BTP nodes], results, executor, time (ms);
  `T` = timeout, `-` = no BGP for the configuration (unsatisfiable or not generated).
- On heap exhaustion no line is written to `time.tsv` and `ERR_*.tsv` contains `OutOfMemoryError`.
- Container identifiers in the implementation are JSON paths (any fresh blank node would give the same answers).

---

## Additional experiments

### 1. Fan-out stress test (deferred key)

Worst case for fan-out: `?x ?p ?v . ?x rdf:_K ?l` over CSV files without header (N rows × 10 columns,
root fan-out N), with the awaited slot first (K = 1) or last (K = N). Stream executor only, `-Xmx50m`.

- Code: `src/main/java/io/github/sparqlanything/fxbgp/stream/FanOutStressTest.java`
  (`generate <csv> <rows>` / `run <csv> <rows> <first|last>`; reports results, time, peak live heap
  after GC sampled every 20 ms, status).
- Script: `fan-out-stress-tests.sh` (N = 10K, 100K, 500K, 1M, 2M). Output: `fanout/results.tsv`.
- Input files `fanout/fanout_<N>.csv` (1.1 MB to 220 MB) are not versioned (`.gitignore`). The script
  generates the missing ones; to generate one file only:
  `java -cp target/<jar> io.github.sparqlanything.fxbgp.stream.FanOutStressTest generate fanout/fanout_<N>.csv <N>`.
- The script overwrites `fanout/results.tsv`. "Last" runs from 100K rows do not terminate with an error
  (see below) and must be stopped by hand.

| Rows | K = 1 (first) | K = N (last) |
|---|---|---|
| 10K | 1.3 s, 6.6 MB | 175 s, 27.1 MB |
| 100K | 10 s, 6.5 MB | heap exhausted |
| 500K | 45 s, 6.5 MB | heap exhausted |
| 1M | 90 s, 6.5 MB | heap exhausted |
| 2M | 161 s, 6.5 MB | heap exhausted |

K = 1: flat memory, linear time. K = N: memory grows with the rows; the heap is exhausted between 10K and
100K rows. With G1 the JVM does not throw OOM but spends ~75% of the time in GC (old gen 94–99%,
~12 full GCs/s); these runs were stopped (`CRASH` in `results.tsv`).

### 2. RQ1 runtime curve, both executors

(?s, ?p, ?o) (pattern `H_1`, 1 TP, 3 vars, 1 predicate variable) over the RQ1 CSV files, `-Xmx4g`, one run.

- Script: `stream-performance-evaluation/execute_rq1_runtime_curve.sh`
  (`--with-1024` also runs the 1024-BTP pattern `H_1 10 11 0`, not executed).
- Output: `stream-performance-evaluation/results-rq1-runtime-curve/`.

| Rows | Load-then-query | Stream |
|---|---|---|
| 10K | 0.85 s | 0.98 s |
| 100K | 3.8 s | 5.2 s |
| 500K | 16.4 s | 26.1 s |
| 1M | out of memory (original RQ1 traces) | 48 s (original RQ1 traces) |
| 2M | out of memory (original RQ1 traces) | 77 s (original RQ1 traces) |

Result counts match the original RQ1 traces. The 10K–500K runs were executed while the stress test was
running; load-then-query times are within ~8% of the original ones.

Multi-hour RQ1 runs (original traces): star_10 on 2M rows, 1024 BTPs, 3 h 31 m; tree_10_var_on_p
(`H_2`, 10 TPs, 12 vars, 1 predicate variable) on 1M rows, 2048 BTPs, 12 h 49 m.
The original RQ1 traces contain two 1-TP/3-var runs at 2M rows: `H_1` (77 s, 22,000,001 results) and
`H_2` (2 m 49 s, 20,000,000 results).

### 3. RQ2 per-query table (50 MB, original traces)

One row per BGP: format, pattern, TPs, VARs, PVARs, BTPs, results, status / median time / failed runs for
both executors, slowdown. Built from the original RQ2 traces (BMA reruns take precedence).
Output: `rq2_per_query_50MB.csv` (kept in the main working copy, not in this branch).

- Answered: stream 124 / 358 / 338, load-then-query 20 / 172 / 170 (CSV / JSON / XML).
- 830 rows: 3 BGPs (1 CSV, 2 XML) exhaust the 50 MB heap while computing the BTPs, before execution
  (`RunExecutionTests.java:130/139`); they are not counted among the 827 satisfiable BGPs.
- 7 stream timeouts (512–1,536 BTPs; 5 CSV, 2 JSON). 22 timed-out runs in the traces: 7 BGPs × 3 runs,
  plus one run of a BGP that completed in its other two runs.
- Median per-BGP slowdown on the 362 BGPs answered by both: CSV 1.02×, JSON 1.08×, XML 1.005×,
  JSON+XML 1.05×, all 1.05×.
- Median slowdown by BTPs (per BGP): ≤8: 0.93–1.23×; 16: 1.33×; 32: 1.28×; 64: 2.47×; 128: 1.86×;
  256: 4.84× (6 BGPs); 512: 10.5× (2 BGPs).
- RSS (`MEM_*.tsv`): averaged over all runs ~33–34 MB (JSON, XML) and 77 MB (CSV), because ~1,700
  configurations exit immediately; on runs ≥ 1 s, mean 106–142 MB, median peak 140–160 MB.

### 4. Load-then-query with 4 GB on RQ2

All RQ2 configurations, load-then-query only, `-Xmx4g`, 5-minute timeout, one run, original RQ2 inputs.

- Script: `stream-performance-evaluation/execute_rq2_ltq_4g.sh <path to experiment archive>/rq2 [runs]`.
- Output: `stream-performance-evaluation/results-rq2-ltq-4g-original/{csv,json,xml}`.
- A first run on regenerated data (see the generator notes above) was discarded and is not versioned
  (`stream-performance-evaluation/results-rq2-ltq-4g/` in `.gitignore`).

Results:
- Answers all 830 BGPs; no timeouts.
- Peak RSS on the BGPs that exhaust 50 MB: median 809 MB (CSV), 1.2 GB (JSON), 1.1 GB (XML), max 2.1 GB;
  on the BGPs that pass at 50 MB: median 558–793 MB.
- Time: run on a different machine than the original stream runs. On BGPs answered by load-then-query in
  both runs, the new runs take 1.09× (CSV), 2.32× (JSON), 2.06× (XML) the original time, so only CSV is
  comparable. CSV, stream (50 MB) vs load-then-query (4 GB), median slowdown: all 3.05× (124 BGPs);
  1–32 BTPs 2.2×; 33–128 BTPs 13.4×; >128 BTPs 46×.
- Result mismatches on 6 CSV BGPs (`csv_queries/H_1/TP_3/V_5_1.txt` … `TP_8/V_10_1.txt`, 24–768 BTPs):
  the original stream traces return 1,100,001 − (number of rdf:_n patterns − 1) solutions. Caused by a
  bug of the stream executor fixed after the original runs; stream results for RQ2 must be regenerated.

### 5. Real-world corpus analyses

- At risk of waiting: `src/test/java/io/github/sparqlanything/fxbgp/stream/AtRiskOfWaitingTest.java`
  (`mvn test -Dtest=io.github.sparqlanything.fxbgp.stream.AtRiskOfWaitingTest -DfailIfNoTests=false`).
  Output: `AT_RISK.md` (summary, with validation against the original corpus figures), `AT_RISK.csv` (per BGP).
  - Re-extraction: 1,418 BGPs (67 query files fail to parse in this extraction, vs 1,477 originally);
    parse-independent shares match (rdfs:member ≥ 2: 142, fx:anySlot ≥ 2: 38, depth-bounded 54.4%).
  - At risk (variable predicate, rdfs:member or fx:anySlot, with a constant-predicate sibling other
    than rdf:type): 2.5% of all BGPs; 1.1% of covered BGPs, all on string keys. Numbered-slot siblings:
    2 BGPs (0.1%), none covered, both rdf:_2.
  - BTPs per BGP: median 2; ≤ 32 for 93%; ≥ 256 for at most 3.5%; ≥ 512 for at most 2.7%
    (also from `fxtheory/RWQ_SolutionPatterns.csv`).
- `REAL_WORLD_BMA.md` (`RealWorldBMATest`) uses an older criterion (distinct variable predicates only,
  fx:anySlot BGPs skipped, empty BGPs counted) and does not reproduce the current figures.

### 6. Real-world BGPs over real data

Separate project: `real-world-bgp` (in the experiment archive folder) (README, scripts, runner and `REPORT.md`).
BGPs of the real-world corpus with a retrievable CSV/JSON/XML source (46 files, 114 BGPs, 44 queries);
stream `-Xmx50m` vs load-then-query `-Xmx4g`.
- 45 BGPs (33 queries, 39 files) use only core options; 44 (32 queries, 38 files, up to 8.6 MB) run with
  both executors with identical results; stream ≤ 8.3 MB live heap, load-then-query up to 1 GB
  (2.1 GB RSS) at similar times.
- The other 69 BGPs use SPARQL Anything options not implemented by the stream executor (json.path,
  trim-strings, csv.null-string, namespace, blank-nodes, xml.path, json.literalize): errors or different results.

---

## Open tasks

1. Regenerate the RQ2 stream results with the fixed executor (mismatches in experiment 4).
2. Run stream (50 MB) and load-then-query (4 GB) on the same machine for JSON/XML (and possibly 3 runs),
   to obtain a comparable time comparison.
3. Document how the reported per-BTP slowdowns (2.8× at 256, 4.9× at 512, within 30% up to 32 BTPs) were
   computed; per-BGP medians from the traces do not reproduce them (experiment 3).
4. Document how "~35 MB RSS (std 1.56 MB)" was computed, or replace it with per-run peak values (experiment 3).
5. Clarify which run corresponds to "(?s, ?p, ?o) on 2M rows": `H_1` (77 s) or `H_2` (2 m 49 s) (experiment 2).
6. Check the RQ1 stream run `H_1 10 11 1` on 1M rows (1,536 ms, 99,140 results, empty error file).
7. Fix the query extraction for the real-world corpus (67 files fail to parse) to recover the 1,477 BGPs,
   and rerun `AtRiskOfWaitingTest` on the full set.
8. Optionally, support more SPARQL Anything options in the stream executor (json.path, trim-strings,
   csv.null-string, …) and extend the real-world benchmark accordingly.
9. Merge the per-query table, the stress-test and runtime-curve results into the execution-trace archive,
   and add plots for experiments 1, 2 and 4.
10. Consider sharing matching states between BTPs and format-specific BTP pruning (JSON: no types,
    arrays with numbered slots only) to reduce the cost of BGPs with many BTPs.
