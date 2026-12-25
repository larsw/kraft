#!/usr/bin/env bash
# Run the Alloy checks for raft_election.als.
#
# Exit status is non-zero iff
#   - a MUST-HOLD check finds a counterexample, or
#   - a MUST-BE-SATISFIABLE run (or the mutation sanity check) is unsatisfiable, or
#   - Alloy fails / the command produced no result line (see NOTES).
# KNOWN-BUG checks (counterexample expected in the KRAFT variant) never fail the
# script; they are reported, and the trace is printed.
#
# usage: run-checks.sh [--quick] [--solver NAME] [NAME...]
#   --quick   skip the slow UNSAT checks (PaperSafety, QClearAlone: minutes)
#   env: SOLVER (default lingeling.parallel; glucose and minisat work too, sat4j is far slower on UNSAT),
#        JAR (default .cache/alloy.jar), OUT (default out/), TIMEOUT seconds per command (default 3600)
#
# NOTES (verified empirically with Alloy 6.2.0):
#  * `exec` exits 0 whether or not a check has a counterexample, unless the
#    command carries an `expect N` annotation: then a mismatch gives exit 1.
#  * `exec -c NoSuchCommand` runs nothing and still exits 0, so this script also
#    requires the "NN. check|run NAME ... SAT|UNSAT" line in stdout.
#  * In the text summary "check X ... SAT" means a counterexample was found.
set -u
cd "$(dirname "$0")"

SOLVER="${SOLVER:-lingeling.parallel}"
JAR="${JAR:-.cache/alloy.jar}"
OUT="${OUT:-out}"
TIMEOUT="${TIMEOUT:-3600}"
MODEL=raft_election.als
VERSION=6.2.0
URL="https://repo1.maven.org/maven2/org/alloytools/org.alloytools.alloy.dist/$VERSION/org.alloytools.alloy.dist-$VERSION.jar"
SHA1=f399311928e4e9f5cc8a6c09facc36c6dd4f4b9c

quick=0
only=()
while [ $# -gt 0 ]; do
  case "$1" in
    --quick) quick=1 ;;
    --solver) SOLVER="$2"; shift ;;
    *) only+=("$1") ;;
  esac
  shift
done

if [ ! -f "$JAR" ]; then
  mkdir -p "$(dirname "$JAR")"
  echo "downloading Alloy $VERSION ..."
  curl -sSfL -o "$JAR" "$URL" || { echo "download failed"; exit 2; }
fi
echo "$SHA1  $JAR" | sha1sum -c --quiet - || { echo "jar checksum mismatch"; exit 2; }

# name | kind | tier
#   kind: HOLD = must have no counterexample; SAT = must be satisfiable (run, or mutation check
#         that must have a counterexample); BUG = counterexample expected, informational
#   tier: fast | slow
CHECKS="
MutationNoVotedFor|SAT|fast
LeaderElectedPaper|SAT|fast
LeaderElectedKraft|SAT|fast
TwoTermsPaper|SAT|fast
ReelectAfterRestartPaper|SAT|fast
VoteDeniedAlreadyVoted|SAT|fast
VoteDeniedByLog|SAT|fast
MessageLoss|SAT|fast
DuplicateDelivery|SAT|fast
RestartAlone|BUG|fast
StaleAlone|BUG|fast
KraftSafety|BUG|fast
PaperSafety|HOLD|slow
QClearAlone|HOLD|slow
"

for o in "${only[@]:-}"; do
  [ -z "$o" ] && continue
  echo "$CHECKS" | grep -q "^$o|" || { echo "unknown command: $o"; exit 2; }
done

mkdir -p "$OUT"
fail=0
printf '%-26s %-5s %-8s %-8s %s\n' command kind result secs verdict
while IFS='|' read -r name kind tier; do
  [ -z "$name" ] && continue
  if [ ${#only[@]} -gt 0 ]; then
    case " ${only[*]} " in *" $name "*) ;; *) continue ;; esac
  elif [ "$quick" = 1 ] && [ "$tier" = slow ]; then
    continue
  fi
  start=$(date +%s)
  log="$OUT/$name.log"
  timeout "$TIMEOUT" java --enable-native-access=ALL-UNNAMED -jar "$JAR" exec -f \
      -s "$SOLVER" -t json -o "$OUT/$name" -c "$name" "$MODEL" >"$log" 2>&1
  rc=$?
  secs=$(( $(date +%s) - start ))
  line=$(grep -E "^[0-9]+\. +(check|run) +$name +" "$log" | head -1)
  res=$(echo "$line" | awk '{for(i=1;i<=NF;i++) if($i=="SAT"||$i=="UNSAT") print $i}')
  verdict=ok
  if [ -z "$res" ]; then
    verdict="FAIL (no result line, exit $rc; see $log)"; fail=1
  else
    case "$kind:$res" in
      HOLD:UNSAT) verdict="ok (holds up to bound)" ;;
      HOLD:SAT)   verdict="FAIL (counterexample to a property that must hold)"; fail=1 ;;
      SAT:SAT)    verdict="ok (satisfiable)" ;;
      SAT:UNSAT)  verdict="FAIL (unsatisfiable: model is vacuous or mutation not detected)"; fail=1 ;;
      BUG:SAT)    verdict="known bug reproduced (counterexample)" ;;
      BUG:UNSAT)  verdict="NOTE: no counterexample any more (bug fixed or model changed?)" ;;
    esac
    if [ "$rc" -ne 0 ] && [ "$kind" != BUG ] && [ "${verdict#FAIL}" = "$verdict" ]; then
      verdict="FAIL (alloy exit $rc)"; fail=1
    fi
  fi
  printf '%-26s %-5s %-8s %-8s %s\n' "$name" "$kind" "$res" "$secs" "$verdict"
  if [ "$kind" = BUG ] && [ "$res" = SAT ] && command -v python3 >/dev/null; then
    python3 -I trace.py "$OUT/$name/$name-solution-0.json" | sed 's/^/    /'
  fi
done <<EOF
$CHECKS
EOF
exit $fail
