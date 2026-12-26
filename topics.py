"""
Topics: which topic a point is about, and moving points between topic notes.

The guide (topics.txt) and the rules are the same as on the phone
(Topics.kt and Organize.kt) - keep them alike. The phone does the sorting of
new notes, because it also compares by meaning with its small AI; the laptop
uses the words for instant labels, and moves a point when you pick another
topic for it.
"""

import os
import re

from richtext import item_done, parse_line

OTHER = "OTHER"
SURE = 0.6      # how far ahead the best topic must be before it counts
CLEAR = 2.0     # far enough ahead on words alone

STOP = set("a an the to of on in for and my new get with from about all is it at i we do how what "
           "why who our your his her their this that these as or be old some up out off one two "
           "three more so few me you by he she they not no can".split())
_TOKEN = re.compile(r"[a-z0-9]+")


def _find_guide():
    here = os.path.dirname(os.path.abspath(__file__))
    for p in (os.path.join(here, "topics.txt"),
              os.path.join(here, "android", "app", "src", "main", "assets", "topics.txt")):
        if os.path.exists(p):
            return p
    raise FileNotFoundError("topics.txt")


def tokens(text):
    return _TOKEN.findall(text.lower().replace("'", ""))


def stem(w):
    for end, to in (("ies", "y"), ("sses", "ss"), ("ing", ""), ("es", "e"), ("ed", ""), ("s", "")):
        if w.endswith(end) and len(w) - len(end) >= 3 and not w.endswith("ss"):
            return w[:-len(end)] + to
    return w


def _key(s):
    return re.sub(r"\s+", " ", s.strip().lower())


NAMES, _words, _phrases, _also = [], {}, {}, {}


def _load():
    cur = ""
    with open(_find_guide(), encoding="utf-8") as f:
        for raw in f:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            if line.startswith("["):
                cur = line.strip("[]")
                NAMES.append(cur)
                _also[_key(cur)] = cur
                continue
            kind, rest = line.split(":", 1)
            rest = rest.strip()
            if kind in ("words", "strong"):
                v = 2.2 if kind == "strong" else 1.0
                for t in tokens(rest):
                    d = _words.setdefault(stem(t), {})
                    d[cur] = max(d.get(cur, 0), v)
            elif kind == "phrases":
                for p in rest.split(","):
                    _phrases.setdefault(" ".join(stem(t) for t in tokens(p)), {})[cur] = 2.6
            elif kind == "also":
                for p in rest.split(","):
                    _also[_key(p)] = cur


_load()


def title(topic):
    """"WATCH LIST" -> "Watch list"."""
    return topic[:1].upper() + topic[1:].lower()


def named(header):
    """The topic a header stands for by name ("Groceries" -> SHOPPING), or ""."""
    return _also.get(_key(header).rstrip(":. "), "")


def _near(a, b):
    if abs(len(a) - len(b)) > 1:
        return False
    i = 0
    while i < min(len(a), len(b)) and a[i] == b[i]:
        i += 1
    x, y = a[i:], b[i:]
    if len(x) == len(y):
        return x[1:] == y[1:] or (len(x) >= 2 and x[0] == y[1] and x[1] == y[0] and x[2:] == y[2:])
    return x[1:] == y if len(x) > len(y) else x == y[1:]


_typos = {}


def _lookup(w):
    if w in _words:
        return _words[w]
    if len(w) < 6 or any(c.isdigit() for c in w):
        return None
    if w not in _typos:      # a typing mistake: only when it points one way
        hits = []
        for k, v in _words.items():
            if len(k) >= 6 and k[0] == w[0] and _near(w, k) and v not in hits:
                hits.append(v)
        _typos[w] = hits[0] if len(hits) == 1 else None
    return _typos[w]


def score(text):
    out = [0.0] * len(NAMES)
    ws = [(w, stem(w)) for w in tokens(text)]
    for w, s in ws:
        if w in STOP or s in STOP:
            continue
        hit = _lookup(s)
        if hit:
            for t, v in hit.items():
                out[NAMES.index(t)] += v / (1 + 0.35 * (len(hit) - 1))
    for n in (2, 3, 4):
        for i in range(len(ws) - n + 1):
            for t, v in _phrases.get(" ".join(s for _, s in ws[i:i + n]), {}).items():
                out[NAMES.index(t)] += v
    return out


def pick(scores, ahead=SURE):
    order = sorted(range(len(scores)), key=lambda i: -scores[i])
    best = scores[order[0]]
    return NAMES[order[0]] if best > 0 and best - scores[order[1]] >= ahead else ""


def main(counts, total):
    """The topic that at least half of total is about, ahead of every other
    one, or ""."""
    by = sorted(counts, key=lambda t: -counts[t])
    if not by or counts[by[0]] * 2 < total or (len(by) > 1 and counts[by[1]] == counts[by[0]]):
        return ""
    return by[0]


# ------------------------------------------------------- moving points --
def _plain(raw):
    return "".join(s[0] for s in parse_line(raw)["segs"])


def _is_top(raw):
    return bool(parse_line(raw)["kind"]) and not raw.startswith(" ")


def own_header(note):
    """A header you wrote yourself at the top of the note, or ""."""
    if (note.get("title") or "").strip():
        return note["title"].strip()
    rows = [(parse_line(l), _plain(l).strip()) for l in note.get("text", "").split("\n")]
    rows = [(i, t) for i, t in rows if t]
    if not rows:
        return ""
    info, t = rows[0]
    if info["heading"]:
        return t
    struck = all("strike" in s[1] for s in info["segs"] if s[0].strip())
    if info["kind"] or len(rows) < 2 or struck:
        return ""
    if len(t) <= 60 and (any(i["kind"] for i, _ in rows[1:]) or t.endswith(":") or named(t)):
        return t.rstrip(":")
    return ""


def home(notes, section, topic):
    """The note that already collects this topic in a section."""
    for n in notes:
        if n.get("section") == section and n.get("topic") == topic:
            return n
    for n in notes:
        if n.get("section") == section and not n.get("topic") and named(own_header(n)) == topic:
            return n
    return None


def take(text, line):
    """Takes one point with its sub-points out: (rest, [lines]) or None."""
    lines = text.split("\n")
    if not 0 <= line < len(lines) or not _is_top(lines[line]):
        return None
    end = line + 1
    while end < len(lines) and lines[end].strip() and lines[end].startswith("  "):
        end += 1
    return "\n".join(lines[:line] + lines[end:]), lines[line:end]


def add(text, blocks):
    """Puts points into a note: open ones at the end, finished ones with the
    other finished ones. In a list of tick boxes new points get one too; a
    tick box is never taken away."""
    lines = text.split("\n")
    while lines and not _plain(lines[-1]).strip():
        lines.pop()
    open_ = [l for l in lines if _is_top(l) and not item_done(l) and _plain(l).strip()]
    ticks = sum(parse_line(l)["kind"] == "check" for l in open_)
    tick = ticks * 2 > len(open_)
    fin = [b for b in blocks if item_done(b[0])]
    todo = [b for b in blocks if not item_done(b[0])]
    if fin:
        at = next((i for i, l in enumerate(lines) if _is_top(l)), len(lines))
        while at < len(lines) and _is_top(lines[at]) and item_done(lines[at]):
            at += 1
            while at < len(lines) and lines[at].strip() and lines[at].startswith("  "):
                at += 1
        lines[at:at] = [l for b in fin for l in b]
    for b in todo:
        first = b[0]
        if tick and first.startswith("- ") and not first.startswith("- ["):
            first = "- [ ] " + first[2:]
        lines += [first] + b[1:]
    return "\n".join(lines)
