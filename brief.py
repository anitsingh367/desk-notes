"""
A short brief of what is finished in a note, and a title made from what the
note is about. Both are only for showing: the note's text is never changed.

There is no writing AI here. The labels (BUSINESS, MONEY...) say what a task
is about, and key_words() picks the telling words out of it. The phone app has
the same rules in Brief.kt - keep the two alike.
"""

import re

from richtext import finished_entries, parse_line, without_finished

# words that say nothing about the subject; they also split a task into phrases
SKIP = set("""
a an the this that these those some any all each every both more most much many
i me my we our us you your he his she her it its they them their who whom which
what when where why how is are was were be been being am do does did doing done
have has had having will would shall should can could may might must not no yes
and or but if then than so because as of in on at to for from with without by
about into onto over under after before between through during up down out off
again also just only very too there here now etc such other others another
make makes making get gets getting check checking see look give take put go going
need needs want wants try start finish complete add ask talk tell let keep use
using work working good best better ready general tomorrow today yesterday new
""".split())

_WORD = re.compile(r"[\w'&+/-]+")


def _plain(raw):
    return "".join(t for t, _ in parse_line(raw)["segs"]).strip()


def key_words(text):
    """'Add customer photos on the website' -> 'customer photos, website'"""
    phrases, cur, last = [], [], 0
    for m in _WORD.finditer(text):
        if text[last:m.start()].strip() and cur:       # a comma, full stop...
            phrases.append(cur)
            cur = []
        last = m.end()
        if m.group().lower() in SKIP:
            if cur:
                phrases.append(cur)
            cur = []
        else:
            cur.append(m.group())
    if cur:
        phrases.append(cur)
    if not phrases:
        return text.strip()
    phrases = [p[:4] for p in phrases]
    order = sorted(range(len(phrases)), key=lambda i: (-len(phrases[i]), i))
    pick = order[:1]
    if len(phrases[pick[0]]) < 3 and len(order) > 1:
        pick.append(order[1])
    pick = [phrases[i] for i in sorted(pick)]
    sep = " " if all(len(p) == 1 for p in pick) else ", "
    return sep.join(" ".join(p) for p in pick)


def done_brief(md, label_of):
    """[(label, how many, ['key words', ...])] for the finished points,
    biggest group first. A sub-point counts under its main point's label."""
    lines = md.split("\n")
    groups = {}
    for i in finished_entries(lines):
        text = _plain(lines[i])
        if not text:
            continue
        top = i
        while top > 0 and lines[top].startswith(" "):
            top -= 1
        label = label_of(_plain(lines[top]) or text) or "OTHER"
        groups.setdefault(label, []).append(key_words(text))
    order = sorted(groups, key=lambda g: (g == "OTHER", -len(groups[g])))
    return [(g, len(groups[g]), groups[g]) for g in order]


def brief_line(words, most=3):
    more = len(words) - most
    return " · ".join(words[:most]) + (f" · +{more}" if more > 0 else "")


def note_title(md, label_of):
    """(title, line under it). Your own first line wins when it is a heading
    or plain text above a list; otherwise the title says what the open points
    are about."""
    rows = [(parse_line(l), _plain(l)) for l in without_finished(md).split("\n")]
    rows = [(info, t) for info, t in rows if t]
    if not rows:
        return "Empty note", ""
    first = rows[0][1]
    second = rows[1][1] if len(rows) > 1 else ""
    tasks = [t for info, t in rows if info["kind"] and info["level"] == 0]
    if not rows[0][0]["kind"] or len(tasks) < 3:
        return first, second
    counts = {}
    for t in tasks:
        lab = label_of(t)
        if lab:
            counts[lab] = counts.get(lab, 0) + 1
    names = [n.capitalize() for n in sorted(counts, key=lambda n: -counts[n])[:3]]
    if not names:
        return key_words(tasks[0]) + " · " + key_words(tasks[1]), first
    if len(names) == 1:
        return names[0] + ": " + key_words(tasks[0]), first
    return ", ".join(names[:-1]) + " & " + names[-1], first
