"""
Task labels (CAREER, BUSINESS, ...) for the desktop app.

Same labels and clear words as the phone app. On the laptop there is no AI
model yet: a task gets a label when it contains one of the clear words, or
when you picked one by hand (it remembers that). Everything stays on this
computer.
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
        self.fixed = {}
        try:
            with open(self.path, encoding="utf-8") as f:
                self.fixed = json.load(f).get("corrections", {})
        except Exception:
            pass

    def label(self, text):
        k = key(text)
        if k in self.fixed:
            return self.fixed[k]
        words = set(re.sub(r"[^a-z0-9 ]", " ", k).split())
        for label, keys in KEYWORDS:
            if any(w in words for w in keys):
                return label
        return ""

    def correct(self, text, label):
        self.fixed[key(text)] = label
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"corrections": self.fixed}, f)
        os.replace(tmp, self.path)

    def for_note(self, note):
        """[(task text, label)] for a note's tasks."""
        out = []
        for line in note.get("text", "").split("\n"):
            t = task_text(line)
            if t:
                out.append((t, self.label(t)))
        return out
