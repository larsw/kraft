# Alloy 6 model of Raft leader election (prototype for issue #1)

Bounded model of leader election for 3 nodes, with two variants selected per
command through `Cfg.on`:

* **PAPER**: Raft as described in the paper (persistent term and votedFor, vote
  granted iff `req.term >= term`, votedFor empty or same candidate, candidate log
  up to date, majority 2 of 3, restart keeps term and votedFor).
* **KRAFT**: PAPER plus the quirks read from `RaftNode.kt`, individually
  switchable:
  * `QClear` (i): a Candidate that gets a same-term AppendEntries calls
    `becomeFollower(term)`, which clears votedFor (line 274 -> 312).
  * `QRestart` (ii): `start()` ends in `becomeFollower(currentTerm)`, clearing
    the persisted votedFor (line 138).
  * `QStale` (iii): `startElection` counts grants without checking that the node
    is still Candidate or that `currentTerm` equals the election term (lines
    395-438); each election's response batch is processed once.
  * `QNoVotedFor` is not from the code: it is a mutation of PAPER (vote handler
    ignores the votedFor condition) used to show the checks can fail.

Property: `ElectionSafety`, at most one node ever becomes Leader in a given term
(ghost relation `Net.elected`, so it is checked over the whole history, not just
over simultaneous leaders).

## Modelled / abstracted

Modelled: election timeout, RequestVote and its grant/deny responses (with
response term), empty AppendEntries heartbeats and their responses (term
step-down), restart, message loss, duplication, reordering. Messages are sets of
value tuples; delivery never removes a message (so duplication and reordering are
free) and a `lose` step removes any subset.

Abstracted away, so results say nothing about them:

* Log: every node has a constant `lastLog` term (up-to-date check on term only;
  lastLogIndex omitted, so equal terms count as up to date). No client commands,
  no log replication, no commit.
* Time: timeouts may fire at any moment; no RPC deadlines. The election response
  batch (`parMap`) is modelled by letting the election finish at any time with any
  subset of the responses (the rest is "transport failure").
* Each handler is atomic (the real one holds the mutex). `startElection` reading
  `currentTerm` after `becomeCandidate` returned (a possible extra race) is NOT
  modelled, nor is the fact that `becomeFollower`/`becomeCandidate` persist
  state with an un-awaited `scope.launch` (so persist-before-respond is not
  guaranteed). Both were seen when reading the code and are unverified.
* Exactly 3 nodes; majority hard-wired to 2. Nothing is claimed for 5 nodes.
* Term scope: `N Term` = terms t0..t(N-1), t0 is the initial term.
* Steps: `1..K steps` = lasso traces of 1..K states (stuttering allowed).

## Run

```
./run-checks.sh            # all commands (downloads Alloy 6.2.0 into .cache/ on first use)
./run-checks.sh --quick    # skip the two slow UNSAT checks
./run-checks.sh KraftSafety
SOLVER=glucose ./run-checks.sh
```

Needs Java 17+ (tested with 25) and, for the trace printer, python3 (stdlib only).
The script exits non-zero iff a must-hold check has a counterexample, a run (or
the mutation check) is unsatisfiable, or Alloy fails or yields no result line.
Counterexamples in the KRAFT checks are reported (with `trace.py`) but do not fail it.

CLI facts (Alloy 6.2.0, verified): `exec` exits 0 regardless of SAT/UNSAT unless
the command has `expect N`, then a mismatch exits 1; `-c NoSuchCommand` runs
nothing and exits 0 (so the script requires a result line); `-q` also hides the
result line; for CI parse the stdout line `NN. check|run NAME ... SAT|UNSAT`
(`check ... SAT` = counterexample) and/or rely on `expect` + exit code. The JSON
`receipt.json` has no verdict; `-t json` writes one `NAME-solution-0.json` per
SAT result, which `trace.py` prints.

## Results (3 nodes, this machine, 22 cores, Java 25)

Times include JVM start. "SAT" for a `check` = counterexample found.

| command | scope | result | time (lingeling.parallel / glucose) |
|---|---|---|---|
| PaperSafety (must hold) | 3 Term, 12 steps | no counterexample | 55 s / 167 s |
| QClearAlone (must hold) | 3 Term, 12 steps | no counterexample | 72 s / 179 s |
| KraftSafety | 3 Term, 12 steps | counterexample (7 states) | ~7 s (glucose) |
| StaleAlone | 3 Term, 12 steps | counterexample (7 states) | ~4 s |
| RestartAlone | 2 Term, 10 steps | counterexample (8 states) | ~4 s |
| MutationNoVotedFor | 2 Term, 10 steps | counterexample (sanity OK) | ~3 s |
| 8 non-vacuity runs (leader elected PAPER/KRAFT, two terms, re-election after restart, denial by votedFor, denial by log, message loss, duplicate delivery) | 3 Term, 8-14 steps | all satisfiable | 2-4 s each |

Solvers on this Linux box: `glucose`, `minisat`, `sat4j`, `sat4j.light`, and
`lingeling.parallel` (works although it is missing from the `solvers` table) all
run. No cadical in 6.2.0. `electrod` needs an external binary (not tried). On
PaperSafety: lingeling.parallel 55 s, glucose 167 s, minisat and sat4j did not
finish in 400-500 s (measured while 3 jobs ran concurrently). Counterexample
searches take a few seconds with any solver.

Scaling of PaperSafety (UNSAT, glucose; measured with 24 jobs concurrently on 22
cores, so inflated by up to about 1.4x; the uncontended 3 Term/12 steps figure is 167 s vs 235 s here):

| Term \ steps | 6 | 8 | 10 | 12 |
|---|---|---|---|---|
| 2 | 38 s | 59 s | 79 s | 100 s |
| 3 | 49 s | 72 s | 141 s | 235 s |
| 4 | 50 s | 80 s | 213 s | 475 s |

KRAFT (same grid): no counterexample within 6 states for any term scope; with 8
or more steps a counterexample is found in every cell (about 50-60 s wall, mostly
translation overhead under contention). Time grows roughly 2x per +2 steps once
past 8 steps and with each added term; 5+ terms or 16+ steps were not tried.

## Findings

Counterexamples (full traces printed by `./run-checks.sh KraftSafety` etc.):

1. **`QRestart` alone** (8 states): A grants B in term 1, A restarts (votedFor
   forgotten), A grants C in term 1; B and C both become Leader of term 1.
   No unusual timing needed; this is the most serious finding.
2. **`QStale` alone** (7 states): A is Candidate in term 1 and C grants it; before
   A's batch completes, C times out and becomes Candidate in term 2, A (follower
   of term 2 now) votes for C; C becomes Leader of term 2; then A's old batch
   completes and A becomes Leader **of term 2** with a term-1 grant. Two leaders
   in term 2 (A even voted for C). Realistic in the Kotlin code because the
   batch waits for all peers: with one peer down, `GrpcRaftTransport` waits up
   to its 5 s `requestTimeout` while election timeouts default to 150-300 ms.
3. `QClear` alone: no counterexample at 3 Term/12 steps (with 3 nodes a majority
   needs two grants, and the steps needed to exploit a cleared self-vote are not
   available). It is still a deviation from the paper; it was not shown harmful.

Gap to the Kotlin code: the traces are interleavings of the abstract model, not
executions of `RaftNode`. Findings 1 and 2 follow directly from the cited lines
and read as real, but no Kotlin test was written to reproduce them (a
deterministic test with a fake transport would confirm). Timing is only
qualitatively justified.

## Limits

Bounded model checking: "no counterexample" means none within 3 nodes, the given
number of terms and steps, and the abstractions above. It is not a proof, and not
a check of the Kotlin code itself (only of a hand-written model of it).
