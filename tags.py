"""
Task labels (CAREER, BUSINESS, ...) for the desktop app.

The phone works the labels out (with its small on-device model) and syncs
them here, so both show the same. Order used here:
  1. a label picked by hand (here or on the phone)
  2. the label the phone worked out
  3. clear words, until the phone has seen the task
Labels picked by hand here are sent to the phone, which learns from them.
"""

import json
import os
import re

from richtext import parse_line

CATEGORIES = ["CAREER", "BUSINESS", "CONTENT", "STUDY", "MONEY", "PEOPLE", "HOME"]

# first match wins: topic before action (same as the phone)
KEYWORDS = [
    ("CONTENT", ["reel", "reels", "video", "videos", "youtube", "instagram", "insta",
                 "thumbnail", "script", "post"]),
    ("BUSINESS", ["seo", "shopify", "boutique", "client", "clients", "customer",
                  "customers", "store", "shop"]),
    ("CAREER", ["job", "jobs", "resume", "cv", "interview", "recruiter", "linkedin", "naukri"]),
    ("STUDY", ["read", "study", "learn", "course", "college", "exam", "lecture", "book"]),
    ("MONEY", ["pay", "bill", "bills", "insurance", "bank", "refund", "tax", "taxes",
               "rent", "emi", "transfer"]),
    ("PEOPLE", ["call", "email", "mail", "message", "text", "whatsapp", "talk", "meet",
                "meeting", "reply", "ring"]),
    ("HOME", ["buy", "groceries", "grocery", "clean", "laundry", "cook", "repair"]),
]


def key(text):
    return re.sub(r"\s+", " ", text.strip().lower())


def task_text(md_line):
    """The plain text of a task line, or None if the line is not a task.
    Tasks are tick boxes and top-level list points (same as the phone)."""
    info = parse_line(md_line)
    if info["heading"]:
        return None
    if info["kind"] == "check" or (info["kind"] == "bullet" and info["level"] == 0):
        text = "".join(seg[0] for seg in info["segs"]).strip()
        return text or None
    return None


class Tags:
    def __init__(self, data_dir):
        self.path = os.path.join(data_dir, "tags.json")
        self.fixed = {}      # picked by hand: key -> label
        self.synced = {}     # worked out by the phone: key -> label
        self.pushed = {}     # hand picks already sent: key -> label
        self.on_change = None
        try:
            with open(self.path, encoding="utf-8") as f:
                d = json.load(f)
            self.fixed = d.get("corrections", {})
            self.synced = d.get("synced", {})
            self.pushed = d.get("pushed", {})
        except Exception:
            pass

    def _save(self):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"corrections": self.fixed, "synced": self.synced,
                       "pushed": self.pushed}, f)
        os.replace(tmp, self.path)

    # -- sync with the phone
    def pending(self):
        """Hand picks not yet sent: [(key, label)]."""
        return [(k, v) for k, v in self.fixed.items() if self.pushed.get(k) != v]

    def mark_pushed(self, items):
        for k, v in items:
            self.pushed[k] = v
        self._save()

    def reset(self):
        """Signed in to another account."""
        self.synced = {}
        self.pushed = {}
        self._save()

    def apply_remote(self, rows):
        changed = False
        for r in rows:
            k, lab = r.get("key"), r.get("label") or ""
            if not k:
                continue
            if r.get("fixed"):
                if self.fixed.get(k) != lab:
                    self.fixed[k] = lab
                    changed = True
                self.pushed[k] = lab
            elif self.synced.get(k) != lab:
                self.synced[k] = lab
                changed = True
        if rows:
            self._save()
        if changed and self.on_change:
            self.on_change()

    def label(self, text):
        k = key(text)
        if k in self.fixed:
            return self.fixed[k]
        if k in self.synced:
            return self.synced[k]
        words = set(re.sub(r"[^a-z0-9 ]", " ", k).split())
        for label, keys in KEYWORDS:
            if any(w in words for w in keys):
                return label
        return ""

    def correct(self, text, label):
        self.fixed[key(text)] = label
        self._save()

    def for_note(self, note):
        """[(task text, label)] for a note's tasks."""
        out = []
        for line in note.get("text", "").split("\n"):
            t = task_text(line)
            if t:
                out.append((t, self.label(t)))
        return out
