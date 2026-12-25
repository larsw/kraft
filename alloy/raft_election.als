/*
 * Raft leader election, bounded model for kraft (issue #1: Alloy 6 prototype).
 *
 * One model, two variants selected per command through the constant set Cfg.on:
 *
 *   PAPER : Cfg.on = none                     faithful Raft election
 *   KRAFT : Cfg.on = QClear + QRestart + QStale  mirrors RaftNode.kt quirks
 *   (any single quirk can be switched on alone; QNoVotedFor is a mutation of
 *    PAPER used as a sanity check that the model can actually fail)
 *
 * Message network: each message kind is a set of tuples (value semantics).
 * Delivery never removes a message (=> duplication and reordering for free)
 * and `lose` removes any subset (=> loss). Delivery order is arbitrary.
 *
 * Log abstraction: elections only; every node has a CONSTANT lastLogTerm.
 * lastLogIndex is omitted (equal lastLogTerm counts as up-to-date).
 * Majority is hard-wired to 2 of 3 (see `majorityOfThree`).
 *
 * Term scope: Term atoms are totally ordered, first = term 0 (initial term),
 * so "N Term" allows N-1 increments of a node's term.
 */
open util/ordering[Term]

sig Term {}

abstract sig Role {}
one sig Follower, Candidate, Leader extends Role {}

/* ---- variant selection -------------------------------------------------- */
abstract sig Quirk {}
one sig
  QClear,    // (i)   Candidate on same-term AppendEntries calls becomeFollower(): votedFor := none
  QRestart,  // (ii)  start()/restart calls becomeFollower(): votedFor := none
  QStale,    // (iii) startElection counts grants without checking role==Candidate / term==election term
  QNoVotedFor // MUTATION: vote handler ignores the votedFor condition
  extends Quirk {}

one sig Cfg { on: set Quirk }
pred q[x: Quirk] { x in Cfg.on }

pred PAPER { no Cfg.on }
pred KRAFT { Cfg.on = QClear + QRestart + QStale }

/* ---- state -------------------------------------------------------------- */
sig Node {
  lastLog: one Term,              // constant abstract log (lastLogTerm only)
  var term: one Term,             // persistent currentTerm
  var votedFor: lone Node,        // persistent votedFor
  var role: one Role              // volatile
}

one sig Net {
  var rvReq:   Node -> Node -> Term,         // candidate -> voter -> request term
  var rvGrant: Node -> Node -> Term,         // voter -> candidate -> request term (granted; resp term == request term)
  var rvDeny:  Node -> Node -> Term -> Term, // voter -> candidate -> request term -> response term
  var ae:      Node -> Node -> Term,         // leader -> follower -> term   (empty heartbeat)
  var aeResp:  Node -> Node -> Term,         // follower -> leader -> response term
  // ghost / bookkeeping
  var elected:  Node -> Term,                // (node, term) pairs for which node ever became Leader
  var finished: Node -> Term                 // QStale: elections (node, request term) whose response batch was processed
}

pred majorityOfThree[votes: Int] { votes >= 2 }   // self vote + one grant of the 2 peers

/* ---- frame helpers ------------------------------------------------------ */
pred nodesSameExcept[n: Node] {
  all m: Node - n | m.term' = m.term and m.votedFor' = m.votedFor and m.role' = m.role
}
pred kRq  { Net.rvReq' = Net.rvReq }
pred kGr  { Net.rvGrant' = Net.rvGrant }
pred kDn  { Net.rvDeny' = Net.rvDeny }
pred kAe  { Net.ae' = Net.ae }
pred kAr  { Net.aeResp' = Net.aeResp }
pred kEl  { Net.elected' = Net.elected }
pred kFin { Net.finished' = Net.finished }

/* ---- actions ------------------------------------------------------------ */

// election timeout: becomeCandidate()  (RaftNode.becomeCandidate)
pred timeout[n: Node] {
  n.role != Leader
  some n.term.next
  n.term' = n.term.next
  n.role' = Candidate
  n.votedFor' = n
  nodesSameExcept[n]
  Net.rvReq' = Net.rvReq + (n -> (Node - n) -> n.term.next)
  kGr and kDn and kAe and kAr and kEl and kFin
}

// voter n handles RequestVote(term t) from candidate c  (RaftNode.handleRequestVote)
pred recvRV[n: Node, c: Node, t: Term] {
  c != n
  c -> n -> t in Net.rvReq
  {
  let t0 = n.term |
  let higher = gt[t, t0] |
  let cur = (higher implies t else t0) |
  let vf = (higher implies none else n.votedFor) |      // becomeFollower(t) clears votedFor
  let canVote = (q[QNoVotedFor] or no vf or vf = c) |
  let logOk = gte[c.lastLog, n.lastLog] |
  let ok = (gte[t, cur] and canVote and logOk) | {
    n.term' = cur
    n.role' = (higher implies Follower else n.role)
    n.votedFor' = (ok implies c else vf)
    ok implies (
      Net.rvGrant' = Net.rvGrant + (n -> c -> t) and kDn
    ) else (
      Net.rvDeny' = Net.rvDeny + (n -> c -> t -> cur) and kGr
    )
  } }
  nodesSameExcept[n]
  kRq and kAe and kAr and kEl and kFin
}

// follower n handles AppendEntries(term t) heartbeat from l  (RaftNode.handleAppendEntries)
pred recvAE[n: Node, l: Node, t: Term] {
  l != n
  l -> n -> t in Net.ae
  {
  let t0 = n.term |
    gt[t, t0] implies {
      n.term' = t and n.role' = Follower and no n.votedFor'
      Net.aeResp' = Net.aeResp + (n -> l -> t)
    } else t = t0 implies {
      n.term' = t0
      n.role' = (n.role = Candidate implies Follower else n.role)
      // PAPER: stepping down keeps votedFor.  QClear: becomeFollower(term) clears it (RaftNode.kt:274)
      n.votedFor' = ((n.role = Candidate and q[QClear]) implies none else n.votedFor)
      Net.aeResp' = Net.aeResp + (n -> l -> t0)
    } else {
      n.term' = t0 and n.role' = n.role and n.votedFor' = n.votedFor
      Net.aeResp' = Net.aeResp + (n -> l -> t0)
    }
  }
  nodesSameExcept[n]
  kRq and kGr and kDn and kAe and kEl and kFin
}

// leader l sees an AppendEntries response with a higher term: becomeFollower(term)
pred aeRespHigher[l: Node, f: Node, rt: Term] {
  f -> l -> rt in Net.aeResp
  gt[rt, l.term]
  l.term' = rt and l.role' = Follower and no l.votedFor'
  nodesSameExcept[l]
  kRq and kGr and kDn and kAe and kAr and kEl and kFin
}

// candidate n sees a RequestVote denial with a higher term: becomeFollower(term)
// KRAFT: this is the early-return inside the counting loop, so the election batch is consumed.
pred denyHigher[n: Node, p: Node, e: Term, rt: Term] {
  p -> n -> e -> rt in Net.rvDeny
  gt[rt, n.term]
  q[QStale] implies (e not in n.(Net.finished) and Net.finished' = Net.finished + n -> e)
               else kFin
  n.term' = rt and n.role' = Follower and no n.votedFor'
  nodesSameExcept[n]
  kRq and kGr and kDn and kAe and kAr and kEl
}

// node n becomes leader based on grants for the election with request term e
pred win[n: Node, e: Term] {
  some g: Node - n | g -> n -> e in Net.rvGrant      // at least one peer granted (1 self + 1 grant = 2 of 3)
  majorityOfThree[add[1, #{ g: Node - n | g -> n -> e in Net.rvGrant }]]
  q[QStale] implies {
    // KRAFT: no check of role or term, each election batch is counted once
    e not in n.(Net.finished)
    Net.finished' = Net.finished + n -> e
  } else {
    // PAPER: only a current Candidate, in the election's own term
    n.role = Candidate and n.term = e
    kFin
  }
  n.role' = Leader and n.term' = n.term and n.votedFor' = n.votedFor
  Net.elected' = Net.elected + n -> n.term
  nodesSameExcept[n]
  kRq and kGr and kDn and kAe and kAr
}

// leader l sends empty AppendEntries to everybody (heartbeat)
pred sendHB[l: Node] {
  l.role = Leader
  Net.ae' = Net.ae + (l -> (Node - l) -> l.term)
  (all m: Node | m.term' = m.term and m.votedFor' = m.votedFor and m.role' = m.role)
  kRq and kGr and kDn and kAr and kEl and kFin
}

// crash + restart: term and votedFor are persistent, role is volatile
pred restart[n: Node] {
  n.term' = n.term and n.role' = Follower
  // KRAFT: start() ends with becomeFollower(currentTerm) which clears votedFor (RaftNode.kt:138)
  n.votedFor' = (q[QRestart] implies none else n.votedFor)
  nodesSameExcept[n]
  kRq and kGr and kDn and kAe and kAr and kEl and kFin
}

// message loss (any subset)
pred lose {
  Net.rvReq' in Net.rvReq and Net.rvGrant' in Net.rvGrant and Net.rvDeny' in Net.rvDeny
  Net.ae' in Net.ae and Net.aeResp' in Net.aeResp
  (all m: Node | m.term' = m.term and m.votedFor' = m.votedFor and m.role' = m.role)
  kEl and kFin
}

pred skip {
  (all m: Node | m.term' = m.term and m.votedFor' = m.votedFor and m.role' = m.role)
  kRq and kGr and kDn and kAe and kAr and kEl and kFin
}

pred step {
  skip or lose
  or (some n: Node | timeout[n] or restart[n] or sendHB[n])
  or (some n, c: Node, t: Term | recvRV[n, c, t] or recvAE[n, c, t])
  or (some n, p: Node, e, rt: Term | aeRespHigher[n, p, rt] or denyHigher[n, p, e, rt])
  or (some n: Node, e: Term | win[n, e])
}

fact init {
  all n: Node | n.term = first and no n.votedFor and n.role = Follower
  no Net.rvReq and no Net.rvGrant and no Net.rvDeny and no Net.ae and no Net.aeResp
  no Net.elected and no Net.finished
}

fact traces { always step }

/* ---- properties --------------------------------------------------------- */

// Election Safety: at most one leader per term (over the whole history, not just simultaneously)
pred ElectionSafety { always (all t: Term | lone Net.elected.t) }

/*
 * Commands.  `expect` is only given where the outcome is a regression gate
 * (Alloy's exec then exits 1 on a mismatch).  Checks without `expect` document
 * KNOWN, modelled bugs in RaftNode.kt: a counterexample there is the expected
 * result, and run-checks.sh reports it without failing.
 * In Alloy, "check ... SAT" means a counterexample WAS found.
 * `1..N steps` = traces of 1..N states (stuttering is allowed, so shorter
 * behaviours are covered).
 */

// ---- Must HOLD (bounded)                       [slow: minutes with glucose]
check PaperSafety        { PAPER implies ElectionSafety }              for exactly 3 Node, 3 Term, 1..12 steps expect 0
check QClearAlone        { Cfg.on = QClear implies ElectionSafety }    for exactly 3 Node, 3 Term, 1..12 steps expect 0

// ---- Known bugs in the KRAFT variant: counterexample expected
check KraftSafety        { KRAFT implies ElectionSafety }              for exactly 3 Node, 3 Term, 1..12 steps
check RestartAlone       { Cfg.on = QRestart implies ElectionSafety }  for exactly 3 Node, 2 Term, 1..10 steps
check StaleAlone         { Cfg.on = QStale implies ElectionSafety }    for exactly 3 Node, 3 Term, 1..12 steps

// ---- Mutation sanity: PAPER minus the votedFor condition MUST have a counterexample
check MutationNoVotedFor { Cfg.on = QNoVotedFor implies ElectionSafety } for exactly 3 Node, 2 Term, 1..10 steps expect 1

// ---- Non-vacuity: all MUST be satisfiable
run LeaderElectedPaper   { PAPER and eventually some Net.elected } for exactly 3 Node, 3 Term, 1..12 steps expect 1
run LeaderElectedKraft   { KRAFT and eventually some Net.elected } for exactly 3 Node, 3 Term, 1..12 steps expect 1
run TwoTermsPaper        { PAPER and eventually (some disj t1, t2: Term | some Net.elected.t1 and some Net.elected.t2) } for exactly 3 Node, 3 Term, 1..14 steps expect 1
run ReelectAfterRestartPaper { PAPER and eventually (some n: Node | restart[n] and some n.votedFor) and eventually some Net.elected } for exactly 3 Node, 3 Term, 1..12 steps expect 1
run VoteDeniedAlreadyVoted { PAPER and eventually (some Net.rvDeny) } for exactly 3 Node, 3 Term, 1..10 steps expect 1
run VoteDeniedByLog      { PAPER and eventually (some p, c: Node, t: Term | recvRV[p, c, t] and gte[t, p.term] and (no p.votedFor or gt[t, p.term] or p.votedFor = c) and lt[c.lastLog, p.lastLog]) } for exactly 3 Node, 3 Term, 1..10 steps expect 1
run MessageLoss          { PAPER and eventually (lose and Net.rvReq' != Net.rvReq) and eventually some Net.elected } for exactly 3 Node, 3 Term, 1..12 steps expect 1
run DuplicateDelivery    { PAPER and eventually (some n, c: Node, t: Term | recvRV[n, c, t] and after (eventually recvRV[n, c, t])) } for exactly 3 Node, 3 Term, 1..8 steps expect 1
