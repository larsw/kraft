#!/usr/bin/env python3
"""Pretty-print an Alloy 6 temporal counterexample/instance (JSON from `exec -t json`).

usage: python3 -I trace.py <command>-solution-0.json

Prints, for each transition, what changed (node term/votedFor/role, messages
added or removed, ghost sets).  Node$0/1/2 are shown as A/B/C, Term$k as t<k>
in the order given by the Term ordering (t0 is the initial term).
"""
import json
import sys


def short(a, names):
    return names.get(a, a)


def main(path):
    d = json.load(open(path))
    states = d["instances"]
    sigs = d.get("sigs")
    # Term order from ordering/Ord$0.Next
    first = states[0]["values"]
    nxt = dict((a, b) for a, b in first["ordering/Ord$0"]["Next"])
    cur = first["ordering/Ord$0"]["First"][0][0]
    tnames = {cur: "t0"}
    i = 0
    while cur in nxt:
        cur = nxt[cur]
        i += 1
        tnames[cur] = "t%d" % i
    nodes = sorted(k for k in first if k.startswith("Node$"))
    nnames = {n: "ABCDEFG"[int(n.split("$")[1])] for n in nodes}
    names = {**tnames, **nnames}

    def sh(x):
        return names.get(x, x.split("$")[0])

    def node_view(vals, n):
        v = vals[n]
        term = sh(v["term"][0][0]) if v.get("term") else "?"
        vf = sh(v["votedFor"][0][0]) if v.get("votedFor") else "-"
        role = v["role"][0][0].split("$")[0] if v.get("role") else "?"
        return (term, vf, role)

    def net(vals):
        out = {}
        for k, rows in vals["Net$0"].items():
            out[k] = set(tuple(sh(x) for x in r) for r in rows)
        return out

    cfg = first["Cfg$0"]["on"]
    print("quirks on:", ", ".join(c[0].split("$")[0] for c in cfg) or "(none: PAPER)")
    print("lastLogTerm:", ", ".join("%s=%s" % (nnames[n], sh(first[n]["lastLog"][0][0])) for n in nodes))
    loop = d.get("loopstate")
    prev = None
    for idx, st in enumerate(states):
        vals = st["values"]
        views = {n: node_view(vals, n) for n in nodes}
        nt = net(vals)
        if prev is None:
            print("state 0: initial")
        else:
            pv, pn = prev
            lines = []
            for n in nodes:
                if views[n] != pv[n]:
                    lines.append("  node %s: term %s->%s votedFor %s->%s role %s->%s" % (
                        nnames[n], pv[n][0], views[n][0], pv[n][1], views[n][1], pv[n][2], views[n][2]))
            for k in nt:
                for t in sorted(nt[k] - pn[k]):
                    lines.append("  +%s %s" % (k, " ".join(t)))
                for t in sorted(pn[k] - nt[k]):
                    lines.append("  -%s %s" % (k, " ".join(t)))
            print("state %d%s" % (idx, "" if lines else "  (stutter / no visible change)"))
            for l in lines:
                print(l)
        prev = (views, nt)
    print("loop back to state:", loop)
    print("final: " + "; ".join("%s(term %s, votedFor %s, %s)" % ((nnames[n],) + views[n]) for n in nodes))
    print("elected (node term):", sorted(prev[1]["elected"]))


if __name__ == "__main__":
    main(sys.argv[1])
