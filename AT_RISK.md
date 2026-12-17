# At-risk-of-waiting analysis (real-world BGPs)

## Validation against Section 8.3 (paper value in brackets)

- query files: 449 (449); parse errors: 67
- BGPs extracted from SERVICE clauses: 1494 (1,556)
- set aside: empty 47 + RDF sources 27 = 74 (79)
- FX-unsatisfiable: 2 (1); satisfiability unknown (timeout/error, kept): 2
- analysed BGPs: 1418 (1,477), from 371 queries (408)
- not single-rooted: 19 (16)
- covered (single-rooted, k <= 1): 1091 76.9% (1,149, 77.8%)
- depth-bounded (k = 0): 772 54.4% (804, 54.4%)
- other single-rooted: 308 (312); rdfs:member >= 2: 142 (142); fx:anySlot >= 2: 38 (38)
- single-BGP queries: 183 (199); of which covered: 144 (161)

## BTP distribution (BGPs with known count: 1416)

- median 2; <= 32: 1318 93.1%; >= 256: 47; >= 512: 36; unknown (timeout/error): 2

## At risk of waiting (upper bound: actual waiting also depends on document order)

- at risk: 35 / 1418 2.5%; among covered: 12 / 1091 1.1%
- with a number-slot sibling (rdf:_n): 2 0.1%; among covered: 0

### Number-slot cases (inspect n by hand)

- query-38.rq #1: [http://www.w3.org/1999/02/22-rdf-syntax-ns#_2]
- query-41.rq #1: [http://www.w3.org/1999/02/22-rdf-syntax-ns#_2]
