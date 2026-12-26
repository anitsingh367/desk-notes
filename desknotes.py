#!/usr/bin/env python3
"""
Desk Notes - a small sticky-notes app for Ubuntu.

It runs through XWayland ("old mode") on purpose, so that notes can
remember exactly where they were on the screen and stay on top.

Windows:
  * Notes Manager - lists every note; show/hide/delete them. Closing it
    only hides it (Desk Notes leaves the dock), open notes stay on screen.
  * Note windows  - the sticky notes themselves. Their x button hides the
    note; it is not deleted.
"""

import os

# Must happen before GTK loads: ask for the X11 (XWayland) backend.
os.environ["GDK_BACKEND"] = "x11"

import json
import sys
import time
import uuid

import gi

gi.require_version("Gtk", "3.0")
gi.require_version("Gdk", "3.0")
gi.require_version("PangoCairo", "1.0")
from gi.repository import Gdk, GLib, Gio, Gtk, Pango, PangoCairo  # noqa: E402

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from richtext import RichEditor, md_to_plain, plain_to_md  # noqa: E402
from icons import icon_image  # noqa: E402
from sync import Sync, fingerprint, now_ms  # noqa: E402
from tags import Tags, CATEGORIES, task_text  # noqa: E402
from brief import brief_line, done_brief, first_open, note_title  # noqa: E402
import topics  # noqa: E402

APP_ID = "io.anit.DeskNotes"
DATA_DIR = os.path.join(GLib.get_user_data_dir(), "desknotes")
DATA_FILE = os.path.join(DATA_DIR, "notes.json")

# Notes keep a "color" field (shared with the phone), but the Nothing look
# draws every note the same way.
DEFAULT_COLOR = "yellow"

SECTIONS = [("personal", "Personal", "🏠"), ("work", "Work", "💼")]
SECTION_NAMES = {k: name for k, name, _ in SECTIONS}

# The Nothing look: black and white, one red for "look here", flat surfaces
# with thin borders. Fonts: Doto (dots), Space Grotesk (text), Space Mono
# (capital labels) - free look-alikes of Nothing's own fonts.
PALETTES = {
    "dark": {"bg": "#000000", "surface": "#111111", "raised": "#1a1a1a",
             "border": "#222222", "strong": "#333333", "disabled": "#666666",
             "secondary": "#999999", "primary": "#e8e8e8", "display": "#ffffff",
             "ondisplay": "#000000", "red": "#d71921"},
    "light": {"bg": "#ffffff", "surface": "#f5f5f5", "raised": "#ebebeb",
              "border": "#e8e8e8", "strong": "#cccccc", "disabled": "#999999",
              "secondary": "#666666", "primary": "#1a1a1a", "display": "#000000",
              "ondisplay": "#ffffff", "red": "#d71921"},
}

MONO = '"Space Mono", monospace'
TEXT = '"Space Grotesk", sans-serif'
DOT = '"Doto", monospace'

THEME_CSS = """
/* ---- note windows */
.dn-sticky, .dn-sticky .dn-body, .dn-sticky scrolledwindow, .dn-sticky viewport,
.dn-sticky .dn-text, .dn-sticky .dn-text text, .dn-sticky .dn-text border {{
    background: {bg}; background-color: {bg}; }}
.dn-sticky .dn-frame {{ border: 1px solid {strong}; }}
.dn-header {{ padding: 3px 6px; background: {bg}; border-bottom: 1px solid {border}; }}
.dn-header button, .dn-toolbar button {{
    padding: 0px 4px; min-height: 24px; min-width: 24px; border-radius: 999px;
    border: none; background: transparent; background-image: none; box-shadow: none; }}
.dn-header button:hover, .dn-toolbar button:hover {{ background: {raised}; }}
.dn-header label, .dn-toolbar label {{ color: {primary}; font-family: MONO; font-size: 9pt; }}
.dn-header .dn-tag {{ color: {secondary}; font-family: MONO; font-size: 8pt; letter-spacing: 1px; }}
.dn-toolbar {{ padding: 2px 6px; background: {bg}; border-bottom: 1px solid {border}; }}
.dn-done {{ padding: 5px 10px; min-height: 0; border: none; border-radius: 0; background: {bg};
    background-image: none; box-shadow: none; border-bottom: 1px solid {border}; }}
.dn-done:hover {{ background: {raised}; }}
.dn-done.dn-joined {{ border-bottom: none; padding-bottom: 1px; }}
.dn-done .dn-brief {{ color: {primary}; font-family: TEXT; font-size: 9.5pt; }}
.dn-done label {{ color: {secondary}; font-family: MONO; font-size: 8pt; }}
.dn-text, .dn-text text {{ color: {primary}; caret-color: {display}; font-family: TEXT; }}
.dn-text text selection {{ background: {display}; color: {ondisplay}; }}
.dn-grip {{ color: {disabled}; padding: 0 3px 2px 0; }}

/* ---- popovers and dialogs */
popover.dn-pop entry {{ color: {display}; background: {bg}; background-image: none; border: 1px solid {strong};
    border-radius: 6px; box-shadow: none; outline: none; caret-color: {display}; }}
popover.dn-pop entry:focus {{ border-color: {display}; box-shadow: none; }}
popover.dn-pop entry selection {{ background: {display}; color: {ondisplay}; }}
popover.dn-pop {{ background: {surface}; border: 1px solid {strong}; border-radius: 12px; box-shadow: none; }}
popover.dn-pop label, popover.dn-pop check {{ color: {primary}; }}
popover.dn-pop label {{ font-family: MONO; font-size: 9pt; }}
popover.dn-pop modelbutton:hover {{ background: {raised}; }}
.dn-dialog, .dn-dialog .dialog-vbox, .dn-dialog .dialog-action-area, .dn-dialog headerbar {{
    background: {surface}; color: {primary}; box-shadow: none; }}
.dn-dialog label {{ color: {primary}; font-family: TEXT; }}
.dn-dialog .dn-muted {{ color: {secondary}; }}
.dn-dialog .dn-label {{ color: {secondary}; font-family: MONO; font-size: 8pt; letter-spacing: 1px; }}
.dn-dialog entry {{
    background: transparent; color: {primary}; border: none; border-bottom: 1px solid {strong};
    border-radius: 0; box-shadow: none; font-family: TEXT; padding: 6px 0; }}
.dn-dialog entry:focus {{ border-bottom-color: {display}; }}

/* ---- buttons (pills) */
.dn-pill {{
    background: transparent; background-image: none; box-shadow: none; text-shadow: none;
    border: 1px solid {strong}; border-radius: 999px; padding: 6px 16px; min-height: 22px; }}
.dn-pill label {{ color: {primary}; font-family: MONO; font-size: 9pt; letter-spacing: 1px; }}
.dn-pill:hover {{ background: {raised}; }}
.dn-pill.dn-primary {{ background: {display}; border-color: {display}; }}
.dn-pill.dn-primary label {{ color: {ondisplay}; }}
.dn-pill.dn-primary:hover {{ background: {primary}; }}
.dn-pill.dn-danger {{ border-color: {red}; }}
.dn-pill.dn-danger label {{ color: {red}; }}

/* ---- notes manager */
.dn-mgr, .dn-mgr .dn-mgr-body {{ background: {bg}; color: {primary}; }}
.dn-mgr label {{ color: {primary}; font-family: TEXT; }}
.dn-mgr .dn-label {{ color: {secondary}; font-family: MONO; font-size: 8pt; letter-spacing: 1px; }}
.dn-mgr .dn-label-strong {{ color: {primary}; }}
.dn-mgr .dn-count {{ color: {display}; font-family: DOT; font-size: 52pt; font-weight: 700; }}
.dn-mgr .dn-reddot {{ min-width: 6px; min-height: 6px; border-radius: 3px; background: {red}; }}
.dn-mgr .dn-status {{ border: none; background: transparent; background-image: none; box-shadow: none;
    padding: 2px 6px; border-radius: 999px; }}
.dn-mgr .dn-status:hover {{ background: {raised}; }}
.dn-mgr entry.dn-search {{
    background: transparent; color: {primary}; box-shadow: none; border: none;
    border-bottom: 1px solid {strong}; border-radius: 0; padding: 6px 2px; min-height: 30px;
    font-family: TEXT; }}
.dn-mgr entry.dn-search:focus {{ border-bottom-color: {display}; }}
.dn-mgr entry.dn-search image {{ color: {secondary}; }}
.dn-mgr list {{ background: transparent; }}
.dn-mgr list row {{ padding: 0; background: transparent; border: none; box-shadow: none; }}
.dn-mgr list row:hover {{ background: {surface}; }}
.dn-mgr .dn-drop-top {{ box-shadow: inset 0 2px {display}; }}
.dn-mgr .dn-drop-bottom {{ box-shadow: inset 0 -2px {display}; }}
.dn-mgr .dn-sec {{ padding: 14px 4px 6px 4px; }}
.dn-mgr .dn-row {{ padding: 9px 4px; border-top: 1px solid {border}; }}
.dn-mgr .dn-note-title {{ color: {display}; font-size: 11pt; }}
.dn-mgr .dn-note-sub {{ color: {secondary}; font-size: 9.5pt; }}
.dn-mgr .dn-tasks {{ color: {secondary}; font-family: MONO; font-size: 8.5pt; }}
.dn-mgr .dn-icon-btn {{
    background: transparent; background-image: none; border: none; box-shadow: none;
    padding: 4px; min-height: 0; min-width: 0; border-radius: 999px; opacity: 0.55; }}
.dn-mgr .dn-icon-btn:hover {{ opacity: 1; background: {raised}; }}
.dn-mgr .dn-hint {{ color: {disabled}; font-family: MONO; font-size: 7.5pt; letter-spacing: 1px;
    padding: 10px; border-top: 1px solid {border}; }}
.dn-mgr .dn-hidden-note .dn-note-title {{ color: {disabled}; }}
.dn-mgr .dn-empty-title {{ color: {secondary}; font-size: 12pt; }}
""".replace("MONO", MONO).replace("TEXT", TEXT).replace("DOT", DOT)


def note_plain(note):
    """The note's text without formatting marks."""
    text = note.get("text", "")
    return md_to_plain(text) if note.get("format") == "md" else text


def note_heads(note, label_of):
    """(title, line under it) for a note; see brief.py."""
    text = note.get("text", "")
    if note.get("format") != "md":
        text = plain_to_md(text)
    if (note.get("title") or "").strip():
        return note["title"].strip(), first_open(text)
    if note.get("topic"):
        return topics.title(note["topic"]), first_open(text)
    return note_title(text, label_of)


def note_order(note):
    """Where a note stands in the list: higher = nearer the top."""
    return int(note.get("rank") or 0) or int(float(note.get("created") or 0) * 1000) * 1000


def flat_button(label, tip):
    """A small borderless text button (Space Mono)."""
    b = Gtk.Button(label=label)
    b.set_relief(Gtk.ReliefStyle.NONE)
    b.set_tooltip_text(tip)
    b.set_can_focus(False)
    return b


def pill(label, primary=False, danger=False):
    """A Nothing-style pill button with a capital label."""
    b = Gtk.Button(label=label.upper())
    b.get_style_context().add_class("dn-pill")
    if primary:
        b.get_style_context().add_class("dn-primary")
    if danger:
        b.get_style_context().add_class("dn-danger")
    return b


def task_count(note):
    """(done, total) tick boxes in a note."""
    done = total = 0
    for line in note.get("text", "").split("\n"):
        t = line.lstrip()
        if t.startswith("- [ ] "):
            total += 1
        elif t.startswith("- [x] ") or t.startswith("- [X] "):
            total += 1
            done += 1
    return done, total


def system_prefers_dark():
    try:
        s = Gio.Settings.new("org.gnome.desktop.interface")
        if s.get_string("color-scheme") == "prefer-dark":
            return True
        if "dark" in s.get_string("gtk-theme").lower():
            return True
    except Exception:
        pass
    return "dark" in os.environ.get("GTK_THEME", "").lower()


def palette():
    return PALETTES["dark" if system_prefers_dark() else "light"]


# ---------------------------------------------------------------- storage --

class Store:
    def __init__(self):
        self.notes = {}           # id -> note dict (kept in creation order)
        self.ui = {"collapsed": []}   # manager settings (collapsed sections)
        self._save_pending = None
        self.on_change = None     # called after any change (manager refresh)
        self.on_edit = None       # called after a change made here (starts a sync)
        self.on_remote_update = None   # (id) a note changed on another device
        self.on_remote_delete = None   # (id) a note was deleted on another device
        self.load()
        # what each note looked like last time, to notice real edits
        self._fps = {nid: fingerprint(n) for nid, n in self.notes.items()}

    def load(self):
        try:
            with open(DATA_FILE, encoding="utf-8") as f:
                data = json.load(f)
            self.ui.update(data.get("ui", {}))
            for n in data.get("notes", []):
                n.setdefault("hidden", False)
                n.setdefault("all_workspaces", False)
                n.setdefault("created", time.time())
                if n.get("section") not in SECTION_NAMES:
                    n["section"] = "work"
                self.notes[n["id"]] = n
        except FileNotFoundError:
            pass
        except Exception as e:  # damaged file: keep a copy, start fresh
            print("Could not read notes:", e, file=sys.stderr)
            try:
                os.replace(DATA_FILE, DATA_FILE + f".broken-{int(time.time())}")
            except OSError:
                pass

    def save_now(self):
        if self._save_pending:
            GLib.source_remove(self._save_pending)
            self._save_pending = None
        os.makedirs(DATA_DIR, exist_ok=True)
        tmp = DATA_FILE + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump({"version": 3, "ui": self.ui,
                       "notes": list(self.notes.values())}, f,
                      indent=2, ensure_ascii=False)
        os.replace(tmp, DATA_FILE)  # never leaves a half-written file
        return False

    def changed(self, from_sync=False):
        """Something changed: save a moment later and tell the manager."""
        for nid, n in self.notes.items():
            fp = fingerprint(n)
            if self._fps.get(nid) != fp:
                self._fps[nid] = fp
                if not from_sync:
                    n["updated"] = now_ms()   # when its content last changed
        if not from_sync and self.on_edit:
            self.on_edit()
        if self._save_pending:
            GLib.source_remove(self._save_pending)
        self._save_pending = GLib.timeout_add(600, self._timer_save)
        if self.on_change:
            self.on_change()

    def _timer_save(self):
        self._save_pending = None
        self.save_now()
        return False

    # -- Personal and Work, in the order you chose (here or on the phone)
    def sections(self):
        return sorted(SECTIONS, key=lambda s: s[0] != self.ui.get("first_tab", SECTIONS[0][0]))

    def set_first_tab(self, key):
        self.ui.update({"first_tab": key, "tab_unsent": True})
        self.changed()

    def tab_to_send(self):
        return self.sections()[0][0] if self.ui.get("tab_unsent") else None

    def tab_sent(self, key):
        if self.tab_to_send() == key:
            self.ui["tab_unsent"] = False
            self.changed(from_sync=True)

    def tab_from_sync(self, key):
        if not self.ui.get("tab_unsent") and key in SECTION_NAMES and key != self.sections()[0][0]:
            self.ui["first_tab"] = key
            self.changed(from_sync=True)

    def new_note(self, x=None, y=None, color=DEFAULT_COLOR, section="work"):
        nid = uuid.uuid4().hex[:12]
        note = {"id": nid, "text": "", "color": color,
                "x": x, "y": y, "w": 260, "h": 240,
                "on_top": False, "all_workspaces": False,
                "hidden": False, "created": time.time(),
                "format": "md", "zoom": 1.0, "toolbar": True,
                "section": section, "updated": now_ms(),
                "rank": now_ms() * 1000,
                "fresh": True}       # to be sorted by the phone once it is closed
        self.notes[nid] = note
        self.changed()
        return note

    def to_top(self, nid):
        """You just worked on it: up it goes."""
        self.notes[nid]["rank"] = now_ms() * 1000
        self.changed()

    def arrange(self, ids, moved):
        """You dragged `moved` to its place in `ids` (one section, top to bottom)."""
        i = ids.index(moved)
        above = note_order(self.notes[ids[i - 1]]) if i else None
        below = note_order(self.notes[ids[i + 1]]) if i + 1 < len(ids) else None
        if above is None:
            rank = max(now_ms() * 1000, (below or 0) + 1000)
        elif below is None:
            rank = above - 1000
        else:
            rank = below + (above - below) // 2
        if (above is None or rank < above) and (below is None or rank > below):
            self.notes[moved]["rank"] = rank
        else:       # no room between the two: number the whole section again
            top = now_ms() * 1000
            for k, nid in enumerate(ids):
                self.notes[nid]["rank"] = top - k * 1000
        self.changed()

    def delete(self, nid):
        note = self.notes.pop(nid, None)
        self._fps.pop(nid, None)
        if note is not None and self.on_delete:
            self.on_delete(nid, note)
        self.changed()
        self.save_now()

    # -- used by sync
    on_delete = None

    def add_synced_note(self, nid, data):
        """A note that was made on another device."""
        note = {"id": nid, "text": "", "color": DEFAULT_COLOR,
                "x": None, "y": None, "w": 260, "h": 240,
                "on_top": False, "all_workspaces": False,
                "hidden": True, "created": time.time(),
                "format": "md", "zoom": 1.0, "toolbar": True,
                "section": "work"}
        note.update({k: data[k] for k in ("text", "color", "section", "created") if k in data})
        if note["section"] not in SECTION_NAMES:
            note["section"] = "work"
        self.notes[nid] = note
        return note

    before_remote = lambda self, nid: None   # replaced by the app

    def remote_updated(self, nid):
        if self.on_remote_update:
            self.on_remote_update(nid)

    def remote_deleted(self, nid):
        if nid in self.notes and self.on_remote_delete:
            self.on_remote_delete(nid)
        self.notes.pop(nid, None)
        self._fps.pop(nid, None)


# ------------------------------------------------------------- note window --

class NoteWindow(Gtk.Window):
    def __init__(self, app, note):
        super().__init__()
        self.app = app
        self.note = note

        self._update_title()
        self.set_icon_name("desknotes")
        self.set_decorated(False)            # we draw our own small header
        # Notes are normal windows: they show in Alt+Tab, the overview
        # and under the Desk Notes icon in the dock.
        self.set_skip_taskbar_hint(False)
        self.set_skip_pager_hint(False)
        self.set_default_size(note["w"], note["h"])
        self.restore_place()
        self.apply_pin_settings()

        self.get_style_context().add_class("dn-sticky")
        self._icons = []   # (button, icon name, size) - redrawn when the theme changes

        outer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        outer.get_style_context().add_class("dn-frame")
        self.add(outer)

        # ---- header strip (drag handle + buttons)
        header_ev = Gtk.EventBox()
        header_ev.connect("button-press-event", self._on_header_press)
        header = Gtk.Box(spacing=2)
        header.get_style_context().add_class("dn-header")
        header_ev.add(header)
        outer.pack_start(header_ev, False, False, 0)

        add_btn = self._icon_button("plus", "New note  (Ctrl+N)")
        add_btn.connect("clicked", lambda *_: self.app.create_note(near=self))
        header.pack_start(add_btn, False, False, 0)

        self.pin_btn = self._icon_button("pin", "Always on top / on every workspace")
        self.pin_btn.connect("clicked", self._show_pin_popover)
        header.pack_start(self.pin_btn, False, False, 0)
        self._update_pin_look()

        fmt_btn = flat_button("Aa", "Show / hide the formatting bar")
        fmt_btn.connect("clicked", self._toggle_toolbar)
        header.pack_start(fmt_btn, False, False, 0)

        hide_btn = self._icon_button("x", "Hide this note (it stays in the Notes Manager)")
        hide_btn.connect("clicked", lambda *_: self.app.hide_note(self.note["id"]))
        header.pack_end(hide_btn, False, False, 0)

        mgr_btn = self._icon_button("menu", "Open Notes Manager")
        mgr_btn.connect("clicked", lambda *_: self.app.show_manager())
        header.pack_end(mgr_btn, False, False, 0)

        self.tag = Gtk.Label()
        self.tag.get_style_context().add_class("dn-tag")
        header.pack_end(self.tag, False, False, 6)
        self._update_tag()

        # ---- formatting bar
        self.toolbar = Gtk.Box(spacing=0)
        self.toolbar.get_style_context().add_class("dn-toolbar")
        outer.pack_start(self.toolbar, False, False, 0)

        # ---- text area
        body = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        body.get_style_context().add_class("dn-body")
        outer.pack_start(body, True, True, 0)

        # ---- "DONE" fold: finished points tucked away behind one line
        self._done_look = None
        self.done_btn = Gtk.Button()
        self.done_btn.set_relief(Gtk.ReliefStyle.NONE)
        self.done_btn.set_can_focus(False)
        self.done_btn.set_no_show_all(True)
        self.done_btn.get_style_context().add_class("dn-done")
        self.done_btn.connect("clicked", self._toggle_done)
        body.pack_start(self.done_btn, False, False, 0)
        # what was done, in short; a click shows all of it
        self._brief_full = False
        self.brief_btn = Gtk.Button()
        self.brief_btn.set_relief(Gtk.ReliefStyle.NONE)
        self.brief_btn.set_can_focus(False)
        self.brief_btn.set_no_show_all(True)
        self.brief_btn.get_style_context().add_class("dn-done")
        self.brief_btn.connect("clicked", self._toggle_brief)
        self.brief_box = Gtk.ScrolledWindow()      # long ones scroll, the window keeps its size
        self.brief_box.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        self.brief_box.set_propagate_natural_height(True)
        self.brief_box.set_max_content_height(170)
        self.brief_box.set_no_show_all(True)
        self.brief_btn.show()
        self.brief_box.add(self.brief_btn)
        body.pack_start(self.brief_box, False, False, 0)

        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        self.overlay = Gtk.Overlay()
        self.overlay.add(scroller)
        body.pack_start(self.overlay, True, True, 0)

        self.textview = Gtk.TextView()
        self.textview.set_wrap_mode(Gtk.WrapMode.WORD_CHAR)
        self.textview.get_style_context().add_class("dn-text")
        scroller.add(self.textview)
        md = note.get("text", "")
        if note.get("format") != "md":
            md = plain_to_md(md)          # older plain-text note
        self.editor = RichEditor(self.textview, md, self._on_commit,
                                 zoom=note.get("zoom", 1.0),
                                 fold_done=not note.get("done_open", False))
        self.editor.on_done_count = lambda _n: self._update_done_bar()
        self._update_done_bar()
        self.editor.set_palette(palette())
        self._build_toolbar()
        self._setup_tags()

        # ---- resize grip, floating in the bottom-right corner
        grip_ev = Gtk.EventBox()
        grip_ev.set_visible_window(False)
        grip_ev.set_halign(Gtk.Align.END)
        grip_ev.set_valign(Gtk.Align.END)
        grip_ev.set_tooltip_text("Drag to resize")
        grip_lbl = Gtk.Label(label="◢")
        grip_lbl.set_opacity(0.45)
        grip_lbl.get_style_context().add_class("dn-grip")
        grip_ev.add(grip_lbl)
        grip_ev.connect("button-press-event", self._on_grip_press)
        grip_ev.connect("realize", lambda w: w.get_window().set_cursor(
            Gdk.Cursor.new_from_name(w.get_display(), "se-resize")))
        self.overlay.add_overlay(grip_ev)
        # inner spacing (set here, not in CSS: CSS padding leaves an
        # unpainted strip on the left with dark themes)
        self.textview.set_left_margin(8)
        self.textview.set_right_margin(8)
        self.textview.set_top_margin(6)
        self.textview.set_bottom_margin(14)   # last line never hides under the grip

        self.connect("configure-event", self._on_configure)
        self.connect("key-press-event", self._on_key)
        self._seen_text = note.get("text", "")
        self.connect("focus-out-event", self._on_leave)
        # Alt+F4 or similar: hide instead of destroying
        self.connect("delete-event", self._on_delete_event)

        outer.show_all()

    # -- placement and pin settings (re-applied every time it is shown)
    def restore_place(self):
        if self.note.get("x") is not None and self.note.get("y") is not None:
            self.move(self.note["x"], self.note["y"])  # works because of XWayland

    def apply_pin_settings(self):
        self.set_keep_above(bool(self.note.get("on_top")))
        if self.note.get("all_workspaces"):
            self.stick()
        else:
            self.unstick()

    def reveal(self):
        self.restore_place()
        self.apply_pin_settings()
        self.show()
        self.present()

    # -- helpers
    def _icon_button(self, name, tip, size=15):
        b = Gtk.Button()
        b.set_relief(Gtk.ReliefStyle.NONE)
        b.set_can_focus(False)
        b.set_tooltip_text(tip)
        self._icons.append((b, name, size))
        self._draw_icon(b, name, size)
        return b

    def _draw_icon(self, b, name, size):
        child = b.get_child()
        if child is not None:
            b.remove(child)
        img = icon_image(name, palette()["primary"], size, max(1, self.get_scale_factor()))
        img.show()
        b.add(img)

    def apply_theme(self):
        """Light / dark changed: redraw the icons and text colours."""
        for b, name, size in self._icons:
            self._draw_icon(b, name, size)
        self._update_done_bar()
        self.editor.set_palette(palette())

    # -- the "DONE" fold
    def _update_done_bar(self):
        """One line "DONE 08"; while folded, also a brief of what was done."""
        n, folded = self.editor.done_count, self.editor.fold_done
        topic = self.note.get("topic")
        brief = done_brief(self.editor.to_markdown(), (lambda t: topic) if topic
                           else self.app.tags.label) if n and folded else []
        full = self._brief_full
        look = (n, folded, brief, full, palette()["secondary"])
        if look == self._done_look:
            return
        self._done_look = look
        for b in (self.done_btn, self.brief_btn):
            if b.get_child() is not None:
                b.remove(b.get_child())
        col = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
        row = Gtk.Box(spacing=6)
        row.pack_start(icon_image("chevron-right" if folded else "chevron-down",
                                  palette()["secondary"], 12,
                                  max(1, self.get_scale_factor())), False, False, 0)
        row.pack_start(Gtk.Label(label=f"DONE {n:02d}"), False, False, 0)
        for label, count, words in brief if full else brief[:2]:
            line = Gtk.Box(spacing=8)
            line.set_margin_start(18)
            tag = Gtk.Label(label=f"{label} {count}", xalign=0)
            tag.set_valign(Gtk.Align.START if full else Gtk.Align.CENTER)
            tag.set_margin_top(3 if full else 0)
            line.pack_start(tag, False, False, 0)
            txt = Gtk.Label(label=brief_line(words, len(words) if full else 3), xalign=0)
            txt.get_style_context().add_class("dn-brief")
            if full:
                txt.set_line_wrap(True)
            else:
                txt.set_ellipsize(3)
            line.pack_start(txt, True, True, 0)
            col.pack_start(line, False, False, 0)
        if len(brief) > 2 and not full:
            more = Gtk.Label(label=" · ".join(f"{g} {c}" for g, c, _ in brief[2:]), xalign=0)
            more.set_margin_start(18)
            more.set_ellipsize(3)
            col.pack_start(more, False, False, 0)
        col.show_all()
        row.show_all()
        self.done_btn.add(row)
        self.brief_btn.add(col)
        self.brief_btn.set_tooltip_text("Show less" if full else "Show all of it")
        self.brief_box.set_visible(bool(brief))
        look = self.done_btn.get_style_context()
        (look.add_class if brief else look.remove_class)("dn-joined")
        self.done_btn.set_tooltip_text(
            "Show the finished points" if folded else "Tuck the finished points away")
        self.done_btn.set_visible(n > 0)

    def _toggle_brief(self, *_):
        self._brief_full = not self._brief_full
        self._update_done_bar()

    def _toggle_done(self, *_):
        self._brief_full = False
        fold = not self.editor.fold_done
        self.editor.set_fold_done(fold)
        self.note["done_open"] = not fold    # remembered per note, on this computer
        self._update_done_bar()
        self.app.store.changed()
        self.textview.grab_focus()

    # -- task labels (CAREER, MONEY...) drawn at the right end of each task;
    #    they are only painted, never part of the note's text
    def _setup_tags(self):
        self._pills = []        # [(buffer rect x, y, w, h, task text)]
        self._hover_line = -1
        tv = self.textview
        tv.connect_after("draw", self._draw_tags)
        tv.connect("button-press-event", self._on_tag_click)
        tv.connect("motion-notify-event", self._on_tag_motion)
        tv.connect("leave-notify-event", lambda *_: self._set_hover(-1))

    def _set_hover(self, line):
        if line != self._hover_line:
            self._hover_line = line
            self.textview.queue_draw()

    def _on_tag_motion(self, tv, ev):
        if ev.window != tv.get_window(Gtk.TextWindowType.TEXT):
            return False
        bx, by = tv.window_to_buffer_coords(Gtk.TextWindowType.TEXT, int(ev.x), int(ev.y))
        it = tv.get_line_at_y(by)[0]
        self._set_hover(it.get_line())
        return False

    def _draw_tags(self, tv, cr):
        tags = self.app.tags
        pal = palette()
        buf = tv.get_buffer()
        lines = self.editor.visible_markdown()
        if len(lines) != buf.get_line_count():
            return False
        self._pills = []
        width = tv.get_allocated_width()
        for i, md in enumerate(lines):
            text = task_text(md)
            if not text:
                continue
            topic = self.note.get("topic") or ""
            label = topic or tags.label(text)
            # a topic note says it in its name: there the label only shows on hover
            if (topic or not label) and i != self._hover_line:
                continue
            shown = label or "+"
            start = buf.get_iter_at_line(i)
            end = start.copy()
            if not end.ends_line():
                end.forward_to_line_end()
            end_loc = tv.get_iter_location(end)
            layout = tv.create_pango_layout(shown)
            layout.set_font_description(Pango.FontDescription.from_string("Space Mono 7"))
            tw, th = layout.get_pixel_size()
            pw, ph = tw + 12, th + 4
            # right edge, on the row where the task's text ends
            bx_right, _ = tv.window_to_buffer_coords(Gtk.TextWindowType.WIDGET, width - 10, 0)
            bx = bx_right - pw
            by = end_loc.y + max(0, (end_loc.height - ph) // 2)
            if end_loc.x + 10 > bx:
                continue                      # no room: the text reaches the edge
            wx, wy = tv.buffer_to_window_coords(Gtk.TextWindowType.WIDGET, bx, by)
            r = ph / 2
            cr.new_sub_path()
            cr.arc(wx + pw - r, wy + r, r, -1.5708, 1.5708)
            cr.arc(wx + r, wy + r, r, 1.5708, 4.7124)
            cr.close_path()
            rgba = Gdk.RGBA()
            rgba.parse(pal["strong"] if label else pal["border"])
            cr.set_source_rgba(rgba.red, rgba.green, rgba.blue, 1)
            cr.set_line_width(1)
            cr.stroke()
            rgba.parse(pal["secondary"] if label else pal["disabled"])
            cr.set_source_rgba(rgba.red, rgba.green, rgba.blue, 1)
            cr.move_to(wx + 6, wy + 2)
            PangoCairo.show_layout(cr, layout)
            self._pills.append((bx, by, pw, ph, text, label))
        return False

    def _on_tag_click(self, tv, ev):
        if ev.button != 1 or ev.window != tv.get_window(Gtk.TextWindowType.TEXT):
            return False
        bx, by = tv.window_to_buffer_coords(Gtk.TextWindowType.TEXT, int(ev.x), int(ev.y))
        for x, y, w, h, text, label in self._pills:
            if x <= bx <= x + w and y <= by <= y + h:
                self._tag_menu(text, label, x, y, w, h)
                return True
        return False

    def _tag_menu(self, text, current, x, y, w, h):
        tv = self.textview
        wx, wy = tv.buffer_to_window_coords(Gtk.TextWindowType.WIDGET, x, y)
        pop = Gtk.Popover.new(tv)
        pop.get_style_context().add_class("dn-pop")
        rect = Gdk.Rectangle()
        rect.x, rect.y, rect.width, rect.height = wx, wy, w, h
        pop.set_pointing_to(rect)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        box.set_border_width(4)
        for c in CATEGORIES + [topics.OTHER if self.note.get("topic") else ""]:
            b = Gtk.ModelButton(text=(c or "NO LABEL") + ("  ✓" if c == current else ""))
            b.connect("clicked", lambda _b, c=c: self.app.set_task_label(text, c, self.note))
            box.pack_start(b, False, False, 0)
        pop.add(box)
        pop.show_all()
        pop.popup()

    def _update_tag(self):
        name = (self.note.get("title") or "").strip() or self.note.get("topic") \
            or SECTION_NAMES.get(self.note.get("section"), "Work")
        self.tag.set_text(name.upper()[:24])

    def _update_pin_look(self):
        on = self.note.get("on_top") or self.note.get("all_workspaces")
        self.pin_btn.set_opacity(1.0 if on else 0.4)

    # -- events
    def _on_header_press(self, widget, event):
        if event.button == 1 and event.type == Gdk.EventType.BUTTON_PRESS:
            self.begin_move_drag(event.button, int(event.x_root),
                                 int(event.y_root), event.time)
            return True
        return False

    def _on_grip_press(self, widget, event):
        if event.button == 1:
            self.begin_resize_drag(Gdk.WindowEdge.SOUTH_EAST, event.button,
                                   int(event.x_root), int(event.y_root), event.time)
            return True
        return False

    def _on_configure(self, widget, event):
        if not self.get_visible():
            return False
        x, y = self.get_position()
        w, h = self.get_size()
        if (self.note.get("x"), self.note.get("y"),
                self.note.get("w"), self.note.get("h")) != (x, y, w, h):
            self.note.update({"x": x, "y": y, "w": w, "h": h})
            self.app.store.changed()
        return False

    def _update_title(self):
        """Name the window after what the note is about, so notes are
        easy to tell apart in Alt+Tab."""
        first, _ = note_heads(self.note, self.app.tags.label)
        if len(first) > 40:
            first = first[:40] + "…"
        self.set_title(first)

    def load_remote(self):
        """The note was changed on another device: show the new version."""
        ed = self.editor
        md = self.note.get("text", "")
        if ed.to_markdown() != md:
            pos = ed._cursor().get_offset()
            ed.load(md)
            buf = self.textview.get_buffer()
            buf.place_cursor(buf.get_iter_at_offset(min(pos, buf.get_char_count())))
            ed._snapshot()
        self._seen_text = md
        self._update_tag()
        self._update_title()
        self.textview.queue_draw()

    def _on_commit(self, md):
        changed = (self.note.get("text") != md or self.note.get("format") != "md"
                   or self.note.get("zoom") != self.editor.zoom)
        self.note["text"] = md
        self.note["format"] = "md"
        self.note["zoom"] = self.editor.zoom
        self._update_title()
        self._update_done_bar()
        if changed:
            self.app.store.changed()

    def _build_toolbar(self):
        ed = self.editor

        def btn(markup, tip, cb):
            b = Gtk.Button()
            lbl = Gtk.Label()
            lbl.set_markup(markup)
            b.add(lbl)
            b.set_relief(Gtk.ReliefStyle.NONE)
            b.set_tooltip_text(tip)
            b.set_can_focus(False)          # keep the cursor/selection in the note
            b.connect("clicked", lambda *_: (cb(), self.textview.grab_focus()))
            self.toolbar.pack_start(b, False, False, 0)
            return b

        btn("<b>B</b>", "Bold  (Ctrl+B)", lambda: ed.toggle_inline("bold"))
        btn("<i>I</i>", "Italic  (Ctrl+I)", lambda: ed.toggle_inline("italic"))
        btn("<s>S</s>", "Strikethrough  (Ctrl+D)", lambda: ed.toggle_inline("strike"))
        btn("<b>H</b>", "Heading: big, small, off  (Ctrl+H, or type # )",
            ed.cycle_heading)
        btn("•", "Bullet list  (type - then space)", lambda: ed.toggle_list("bullet"))
        btn("☐", "Checkbox  (Ctrl+L, or type [] then space)",
            lambda: ed.toggle_list("check"))
        btn("1.", "Numbered list  (type 1. then space)", lambda: ed.toggle_list("num"))
        self.copy_btn = btn("COPY", "Copy note as plain text (keeps WhatsApp formatting)",
                            self._copy_plain)
        self.toolbar.show_all()
        self.toolbar.set_no_show_all(True)
        self.toolbar.set_visible(self.note.get("toolbar", True))

    def _toggle_toolbar(self, *_):
        self.note["toolbar"] = not self.note.get("toolbar", True)
        self.toolbar.set_visible(self.note["toolbar"])
        self.app.store.changed()

    def _copy_plain(self):
        text = self.editor.plain_text(whatsapp=True)
        Gtk.Clipboard.get(Gdk.SELECTION_CLIPBOARD).set_text(text, -1)
        lbl = self.copy_btn.get_child()
        lbl.set_text("[COPIED]")
        GLib.timeout_add(1200, lambda: (lbl.set_text("COPY"), False)[1])

    def _show_pin_popover(self, btn):
        pop = Gtk.Popover.new(btn)
        pop.get_style_context().add_class("dn-pop")
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        box.set_border_width(10)

        top = Gtk.CheckButton(label="ALWAYS ON TOP")
        top.set_active(bool(self.note.get("on_top")))
        top.connect("toggled", self._set_on_top)
        box.pack_start(top, False, False, 0)

        allws = Gtk.CheckButton(label="ON EVERY WORKSPACE")
        allws.set_tooltip_text("Show this note on every workspace")
        allws.set_active(bool(self.note.get("all_workspaces")))
        allws.connect("toggled", self._set_all_workspaces)
        box.pack_start(allws, False, False, 0)

        pop.add(box)
        pop.show_all()
        pop.popup()

    def _set_on_top(self, check):
        self.note["on_top"] = check.get_active()
        self.set_keep_above(self.note["on_top"])
        self._update_pin_look()
        self.app.store.changed()

    def _set_all_workspaces(self, check):
        self.note["all_workspaces"] = check.get_active()
        if self.note["all_workspaces"]:
            self.stick()
        else:
            self.unstick()
        self._update_pin_look()
        self.app.store.changed()

    def _on_key(self, widget, event):
        ctrl = event.state & Gdk.ModifierType.CONTROL_MASK
        if ctrl and event.keyval in (Gdk.KEY_n, Gdk.KEY_N):
            self.app.create_note(near=self)
            return True
        return False

    def _on_leave(self, *_):
        """Done typing here: a changed note goes to the top of the list."""
        self.editor.flush()
        if self.note.get("text", "") != self._seen_text and self.note["id"] in self.app.store.notes:
            self._seen_text = self.note.get("text", "")
            self.app.store.to_top(self.note["id"])
        return False

    def _on_delete_event(self, *_):
        self.app.hide_note(self.note["id"])
        return True  # don't destroy


# ------------------------------------------------------------ notes manager --

SECTION_ICONS = {"work": "briefcase", "personal": "home"}


class ManagerWindow(Gtk.ApplicationWindow):
    def __init__(self, app):
        super().__init__(application=app)
        self.app = app
        self.set_title("Notes Manager")
        self.set_icon_name("desknotes")
        self.set_default_size(420, 600)
        self.set_position(Gtk.WindowPosition.CENTER)
        self.get_style_context().add_class("dn-mgr")

        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        box.get_style_context().add_class("dn-mgr-body")
        self.add(box)

        # ---- top line: name, and sync state (click to open sync)
        top = Gtk.Box(spacing=8)
        top.set_margin_start(18); top.set_margin_end(12); top.set_margin_top(12)
        name = Gtk.Label(label="DESK NOTES", xalign=0)
        name.get_style_context().add_class("dn-label")
        top.pack_start(name, True, True, 0)
        self.sync_btn = Gtk.Button()
        self.sync_btn.get_style_context().add_class("dn-status")
        self.sync_btn.set_tooltip_text("Sync with your phone")
        self.sync_label = Gtk.Label()
        self.sync_label.get_style_context().add_class("dn-label")
        self.sync_btn.add(self.sync_label)
        self.sync_btn.connect("clicked", lambda *_: self._sync_dialog())
        top.pack_end(self.sync_btn, False, False, 0)
        box.pack_start(top, False, False, 0)

        # ---- big dotted count
        hero = Gtk.Box(spacing=14)
        hero.set_margin_start(18); hero.set_margin_top(6)
        self.count = Gtk.Label(xalign=0)
        self.count.get_style_context().add_class("dn-count")
        hero.pack_start(self.count, False, False, 0)
        side = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        side.set_valign(Gtk.Align.END)
        side.set_margin_bottom(12)
        lbl = Gtk.Label(label="NOTES", xalign=0)
        lbl.get_style_context().add_class("dn-label")
        side.pack_start(lbl, False, False, 0)
        tasks = Gtk.Box(spacing=6)
        self.red = Gtk.Box()
        self.red.get_style_context().add_class("dn-reddot")
        self.red.set_valign(Gtk.Align.CENTER)
        self.red.set_no_show_all(True)
        tasks.pack_start(self.red, False, False, 0)
        self.open_label = Gtk.Label(xalign=0)
        self.open_label.get_style_context().add_class("dn-label")
        self.open_label.get_style_context().add_class("dn-label-strong")
        tasks.pack_start(self.open_label, False, False, 0)
        side.pack_start(tasks, False, False, 0)
        hero.pack_start(side, False, False, 0)
        box.pack_start(hero, False, False, 0)

        # ---- buttons
        bar = Gtk.Box(spacing=8)
        bar.set_margin_start(18); bar.set_margin_end(18)
        bar.set_margin_top(14); bar.set_margin_bottom(6)
        for label, cb, primary in (("+ New note", self._new_note_menu, True),
                                   ("Show all", lambda *_: self.app.show_all_notes(), False),
                                   ("Hide all", lambda *_: self.app.hide_all_notes(), False)):
            b = pill(label, primary=primary)
            b.connect("clicked", cb)
            bar.pack_start(b, primary, True, 0)
        box.pack_start(bar, False, False, 0)

        # ---- search (underlined)
        self.search = Gtk.SearchEntry()
        self.search.set_placeholder_text("Search")
        self.search.get_style_context().add_class("dn-search")
        self.search.set_margin_start(18); self.search.set_margin_end(18)
        self.search.set_margin_top(8); self.search.set_margin_bottom(4)
        self.search.connect("search-changed", lambda *_: self.refresh())
        box.pack_start(self.search, False, False, 0)

        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        box.pack_start(scroller, True, True, 0)

        self.listbox = Gtk.ListBox()
        self.listbox.set_selection_mode(Gtk.SelectionMode.NONE)
        self.listbox.set_margin_start(14); self.listbox.set_margin_end(14)
        self.listbox.connect("row-activated", self._on_row_activated)
        empty = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        empty.set_margin_top(48)
        e1 = Gtk.Label(label="Nothing found.")
        e1.get_style_context().add_class("dn-empty-title")
        e2 = Gtk.Label(label="[NO NOTE MATCHES]")
        e2.get_style_context().add_class("dn-label")
        empty.pack_start(e1, False, False, 0)
        empty.pack_start(e2, False, False, 0)
        empty.show_all()
        self.listbox.set_placeholder(empty)
        scroller.add(self.listbox)

        hint = Gtk.Label(label="CLOSING THIS WINDOW KEEPS YOUR NOTES ON SCREEN")
        hint.get_style_context().add_class("dn-hint")
        box.pack_start(hint, False, False, 0)

        app.sync.on_status = self._show_sync_status
        self._show_sync_status()

        self.connect("delete-event", self._on_close)   # closing only hides
        self._refresh_pending = None
        self._dragging = False        # a note is being dragged or renamed: keep the rows
        self.refresh()
        box.show_all()

    # ---------------------------------------------------------- styling --
    def _icon(self, name, size=16, color=None):
        return icon_image(name, color or palette()["primary"], size,
                          max(1, self.get_scale_factor()))

    def _icon_button(self, name, tip, cb, *args):
        b = Gtk.Button()
        b.set_relief(Gtk.ReliefStyle.NONE)
        b.set_can_focus(False)
        b.set_tooltip_text(tip)
        b.add(self._icon(name))
        b.get_style_context().add_class("dn-icon-btn")
        b.set_valign(Gtk.Align.CENTER)
        b.connect("clicked", cb, *args)
        return b

    # ----------------------------------------------------------- basics --
    def _on_close(self, *_):
        self.app.hide_manager()
        return True

    def schedule_refresh(self):
        if self._refresh_pending:
            return
        self._refresh_pending = GLib.timeout_add(250, self._do_refresh)

    def _do_refresh(self):
        self._refresh_pending = None
        self.refresh()
        return False

    def refresh(self):
        if self._dragging:
            return self.schedule_refresh()
        notes_all = sorted(self.app.store.notes.values(), key=note_order, reverse=True)
        self.count.set_text(f"{len(notes_all):02d}")
        open_tasks = sum(t - d for d, t in map(task_count, notes_all))
        self.open_label.set_text("1 OPEN TASK" if open_tasks == 1 else f"{open_tasks} OPEN TASKS")
        self.red.set_visible(open_tasks > 0)

        for child in self.listbox.get_children():
            self.listbox.remove(child)
        query = self.search.get_text().strip().lower() if hasattr(self, "search") else ""
        collapsed = self.app.store.ui["collapsed"]
        sections = self.app.store.sections()
        for key, name, _emoji in sections:
            notes = [n for n in notes_all
                     if n.get("section") == key
                     and (not query or query in note_plain(n).lower())]
            if query and not notes:
                continue                     # searching: hide empty sections
            is_open = bool(query) or key not in collapsed
            self.listbox.add(self._make_section_row(key, name, len(notes), is_open,
                                                    other=sections[1] if key == sections[0][0] and not query else None))
            if is_open:
                for note in notes:
                    self.listbox.add(self._make_row(note))
        self.listbox.show_all()

    # -------------------------------------------------------------- rows --
    def _make_section_row(self, key, name, count, is_open, other):
        row = Gtk.ListBoxRow()
        row.note_id = None
        row.section = key
        row.set_tooltip_text("Click to fold or open")
        h = Gtk.Box(spacing=8)
        h.get_style_context().add_class("dn-sec")
        row.add(h)
        h.pack_start(self._icon("chevron-down" if is_open else "chevron-right", 13),
                     False, False, 0)
        lbl = Gtk.Label(label=name.upper())
        lbl.get_style_context().add_class("dn-label")
        lbl.get_style_context().add_class("dn-label-strong")
        h.pack_start(lbl, False, False, 0)
        c = Gtk.Label(label=f"{count:02d}")
        c.get_style_context().add_class("dn-label")
        h.pack_start(c, False, False, 0)
        add = self._icon_button("plus", f"New {name.lower()} note",
                                lambda *_: self.app.create_note(section=key))
        h.pack_end(add, False, False, 0)
        if other:                            # on the top one: swap the two
            h.pack_end(self._icon_button("order", f"Put {other[1]} first (on your phone too)",
                                         lambda *_: self._first_tab(other[0])), False, False, 0)
        return row

    def _first_tab(self, key):
        self.app.store.set_first_tab(key)
        self.refresh()

    def _make_row(self, note):
        row = Gtk.ListBoxRow()
        row.note_id = note["id"]
        row.set_tooltip_text("Click to show · drag to arrange · right-click to rename")
        # a list row gets no mouse events of its own, so the note sits in a box that does
        ev = Gtk.EventBox()
        ev.connect("button-press-event", self._on_row_press, note["id"])
        if not self.search.get_text().strip():
            self._make_draggable(ev, note["id"])
        row.add(ev)
        if note.get("hidden"):
            row.get_style_context().add_class("dn-hidden-note")
        h = Gtk.Box(spacing=8)
        h.get_style_context().add_class("dn-row")
        ev.add(h)

        title, sub = note_heads(note, self.app.tags.label)
        texts = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        texts.set_valign(Gtk.Align.CENTER)
        t = Gtk.Label(label=title, xalign=0)
        t.set_ellipsize(3)  # Pango.EllipsizeMode.END
        t.get_style_context().add_class("dn-note-title")
        texts.pack_start(t, False, False, 0)
        if sub:
            s = Gtk.Label(label=sub, xalign=0)
            s.set_ellipsize(3)
            s.get_style_context().add_class("dn-note-sub")
            texts.pack_start(s, False, False, 0)
        h.pack_start(texts, True, True, 0)

        done, total = task_count(note)
        if total:
            tc = Gtk.Label(label=f"{done}/{total}")
            tc.get_style_context().add_class("dn-tasks")
            h.pack_start(tc, False, False, 4)

        hidden = note.get("hidden")
        h.pack_start(self._icon_button(
            "eye-off" if hidden else "eye",
            "Hidden. Click to show" if hidden else "On screen. Click to hide",
            self._on_toggle_visible, note["id"]), False, False, 0)
        other = "personal" if note.get("section") == "work" else "work"
        h.pack_start(self._icon_button("arrows-exchange", f"Move to {SECTION_NAMES[other]}",
                                       self._on_move, note["id"], other), False, False, 0)
        h.pack_start(self._icon_button("trash", "Delete this note",
                                       self._on_delete, note["id"]), False, False, 0)
        return row

    # -- drag a note to another place in its section
    _TARGET = [Gtk.TargetEntry.new("application/x-desknote", Gtk.TargetFlags.SAME_APP, 0)]

    def _make_draggable(self, row, nid):
        row.drag_source_set(Gdk.ModifierType.BUTTON1_MASK, self._TARGET, Gdk.DragAction.MOVE)
        row.drag_dest_set(Gtk.DestDefaults.MOTION | Gtk.DestDefaults.DROP, self._TARGET, Gdk.DragAction.MOVE)
        row.connect("drag-motion", self._show_drop)       # a line where it would land
        row.connect("drag-leave", lambda r, *_: self._show_drop(r, None, 0, None, 0))
        row.connect("drag-begin", self._on_drag_begin)
        row.connect("drag-end", self._on_drag_end)
        row.connect("drag-data-get", lambda _r, _c, data, _i, _t: data.set(data.get_target(), 8, nid.encode()))
        row.connect("drag-data-received", lambda r, _c, _x, y, data, _i, _t: self._dropped(
            data.get_data().decode(), nid, y > r.get_allocated_height() / 2))

    def _show_drop(self, row, ctx, _x, y, _t):
        look = row.get_child().get_style_context()
        below = y is not None and y > row.get_allocated_height() / 2
        for name, on in (("dn-drop-top", y is not None and not below), ("dn-drop-bottom", below)):
            (look.add_class if on else look.remove_class)(name)
        return False

    def _on_drag_begin(self, row, ctx):
        """The note itself hangs on the pointer while it is dragged."""
        self._dragging = True
        try:
            import cairo
        except ImportError:
            return                      # then the usual drag picture
        a = row.get_allocation()
        img = cairo.ImageSurface(cairo.FORMAT_ARGB32, a.width, a.height)
        cr = cairo.Context(img)
        cr.set_source_rgb(*(int(palette()["surface"][i:i + 2], 16) / 255 for i in (1, 3, 5)))
        cr.paint()
        row.draw(cr)
        img.set_device_offset(-24, -a.height / 2)
        Gtk.drag_set_icon_surface(ctx, img)

    def _on_drag_end(self, *_):
        self._dragging = False
        self.schedule_refresh()

    def _dropped(self, moved, onto, after):
        notes = self.app.store.notes
        if moved == onto or moved not in notes or onto not in notes:
            return
        section = notes[onto].get("section")
        notes[moved]["section"] = section        # dropped in the other section: it moves there
        ids = [n["id"] for n in sorted(notes.values(), key=note_order, reverse=True)
               if n.get("section") == section and n["id"] != moved]
        ids.insert(ids.index(onto) + (1 if after else 0), moved)
        self.app.store.arrange(ids, moved)

    # -- right-click: give a note another name
    def _on_row_press(self, row, ev, nid):
        note = self.app.store.notes.get(nid)
        if ev.button != 3 or note is None:
            return False
        pop = Gtk.Popover.new(row)
        pop.get_style_context().add_class("dn-pop")
        e = Gtk.Entry()
        e.set_text(note_heads(note, self.app.tags.label)[0])
        e.set_width_chars(26)

        def done(*_):
            name = e.get_text().strip()
            if name == topics.title(note.get("topic") or ""):
                name = ""                        # the topic's own name needs no keeping
            pop.popdown()
            self.app.rename_note(nid, name)
        e.connect("activate", done)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        box.set_border_width(10)
        box.pack_start(Gtk.Label(label="NAME (ENTER TO KEEP)", xalign=0), False, False, 0)
        box.pack_start(e, False, False, 0)
        pop.add(box)
        self._dragging = True            # a refresh now would take the row away

        def closed(*_):
            self._dragging = False
            self.schedule_refresh()
        pop.connect("closed", closed)
        pop.show_all()
        pop.popup()
        e.grab_focus()
        return True

    def _new_note_menu(self, btn):
        pop = Gtk.Popover.new(btn)
        pop.get_style_context().add_class("dn-pop")
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=2)
        box.set_border_width(6)
        for key, name, _emoji in self.app.store.sections():
            b = Gtk.ModelButton(text=f"{name.upper()} NOTE")
            b.connect("clicked", lambda _b, k=key: self.app.create_note(section=k))
            box.pack_start(b, False, False, 0)
        pop.add(box)
        pop.show_all()
        pop.popup()

    # -------------------------------------------------------------- sync --
    def _show_sync_status(self):
        self.sync_label.set_text("[" + self.app.sync.status.upper() + "]")

    def _dialog(self, title):
        dlg = Gtk.Dialog(title=title, transient_for=self, modal=True)
        dlg.get_style_context().add_class("dn-dialog")
        dlg.set_default_size(360, -1)
        area = dlg.get_content_area()
        area.set_spacing(10)
        area.set_border_width(18)
        return dlg, area

    @staticmethod
    def _dialog_button(dlg, label, resp, primary=False, danger=False):
        b = dlg.add_button(label.upper(), resp)
        b.get_style_context().add_class("dn-pill")
        if primary:
            b.get_style_context().add_class("dn-primary")
        if danger:
            b.get_style_context().add_class("dn-danger")
        return b

    def _sync_dialog(self):
        sync = self.app.sync
        dlg, area = self._dialog("Sync")

        if sync.signed_in:
            area.pack_start(Gtk.Label(label="Signed in as " + (sync.email or ""), xalign=0),
                            False, False, 0)
            st = Gtk.Label(label="[" + sync.status.upper() + "]", xalign=0)
            st.get_style_context().add_class("dn-label")
            area.pack_start(st, False, False, 0)
            self._dialog_button(dlg, "Sign out", 1)
            self._dialog_button(dlg, "New password", 3)
            self._dialog_button(dlg, "Close", Gtk.ResponseType.CLOSE)
            self._dialog_button(dlg, "Sync now", 2, primary=True)
            dlg.show_all()
            resp = dlg.run()
            dlg.destroy()
            if resp == 1:
                sync.sign_out()
            elif resp == 2:
                sync.kick()
            elif resp == 3:
                self._password_dialog(sync.email or "", signed_in=True)
            return

        info = Gtk.Label(xalign=0)
        info.set_line_wrap(True)
        info.set_max_width_chars(42)
        info.get_style_context().add_class("dn-muted")
        info.set_text("Use the same email and password on your phone. "
                      "First time? Type them and press Create account.")
        area.pack_start(info, False, False, 0)
        for text, attr in (("EMAIL", "email"), ("PASSWORD", "pw")):
            l = Gtk.Label(label=text, xalign=0)
            l.get_style_context().add_class("dn-label")
            area.pack_start(l, False, False, 0)
            e = Gtk.Entry()
            if attr == "pw":
                e.set_visibility(False)
                e.set_activates_default(True)
                pw = e
            else:
                email = e
            area.pack_start(e, False, False, 0)
        forgot = Gtk.Button(label="Forgot password?")
        forgot.set_relief(Gtk.ReliefStyle.NONE)
        forgot.set_halign(Gtk.Align.START)
        forgot.connect("clicked", lambda *_: (self._password_dialog(email.get_text().strip()), dlg.destroy()))
        area.pack_start(forgot, False, False, 0)
        msg = Gtk.Label(xalign=0)
        msg.set_line_wrap(True)
        msg.set_max_width_chars(42)
        area.pack_start(msg, False, False, 0)
        self._dialog_button(dlg, "Cancel", Gtk.ResponseType.CANCEL)
        create = self._dialog_button(dlg, "Create account", 1)
        signin = self._dialog_button(dlg, "Sign in", 2, primary=True)
        signin.set_can_default(True)
        signin.grab_default()
        dlg.show_all()

        def on_response(_d, resp):
            if resp not in (1, 2):
                dlg.destroy()
                return
            e, p = email.get_text().strip(), pw.get_text()
            if not e or len(p) < 6:
                msg.set_text("Type your email and a password of 6 or more characters.")
                return
            msg.set_text("[WORKING…]")
            create.set_sensitive(False)
            signin.set_sensitive(False)

            def done(err):
                create.set_sensitive(True)
                signin.set_sensitive(True)
                if err:
                    msg.set_text(err)
                else:
                    dlg.destroy()
            sync.sign_in(e, p, resp == 1, done)
        dlg.connect("response", on_response)

    def _password_dialog(self, email, signed_in=False):
        """A new password: at once while signed in, else with an emailed link."""
        sync = self.app.sync
        dlg, area = self._dialog("New password")

        def text(s, muted=True):
            l = Gtk.Label(label=s, xalign=0)
            l.set_line_wrap(True)
            l.set_max_width_chars(42)
            if muted:
                l.get_style_context().add_class("dn-muted")
            area.pack_start(l, False, False, 0)
            return l

        def field(name, value=""):
            l = Gtk.Label(label=name, xalign=0)
            l.get_style_context().add_class("dn-label")
            e = Gtk.Entry()
            e.set_text(value)
            e.set_width_chars(36)
            area.pack_start(l, False, False, 0)
            area.pack_start(e, False, False, 0)
            return e

        mail = link = None
        if signed_in:
            text("For " + email + ". Your other devices then need the new password too.")
        else:
            text("1. Get an email with a link. 2. Don't open the link: right-click it, copy it "
                 "and paste it below. 3. Choose a new password.")
            mail = field("EMAIL", email)
            send = Gtk.Button(label="SEND EMAIL")
            send.get_style_context().add_class("dn-pill")
            send.set_halign(Gtk.Align.START)
            area.pack_start(send, False, False, 0)
            link = field("LINK FROM THE EMAIL")
        pw = field("NEW PASSWORD (6 OR MORE CHARACTERS)")
        msg = text("", muted=False)
        self._dialog_button(dlg, "Cancel", Gtk.ResponseType.CANCEL)
        save = self._dialog_button(dlg, "Save password", 1, primary=True)
        alive = [True]
        dlg.connect("destroy", lambda *_: alive.__setitem__(0, False))

        if not signed_in:
            def sent(err):
                if alive[0]:
                    send.set_sensitive(True)
                    msg.set_text(err or "If that email has an account, the link is on its way. Check spam too.")

            def on_send(*_):
                e = mail.get_text().strip()
                if "@" not in e:
                    msg.set_text("Type your email first.")
                    return
                send.set_sensitive(False)
                msg.set_text("[SENDING…]")
                sync.forgot(e, sent)
            send.connect("clicked", on_send)

        def on_response(_d, resp):
            if resp != 1:
                dlg.destroy()
                return
            p = pw.get_text()
            if len(p) < 6:
                msg.set_text("The new password needs 6 or more characters.")
                return
            save.set_sensitive(False)
            msg.set_text("[WORKING…]")

            def done(err):
                if not alive[0]:
                    return
                save.set_sensitive(True)
                if err:
                    msg.set_text(err)
                else:
                    dlg.destroy()
            if signed_in:
                sync.change_password(p, done)
            else:
                sync.reset(link.get_text(), p, done)
        dlg.connect("response", on_response)
        dlg.show_all()

    # ----------------------------------------------------------- actions --
    def _on_row_activated(self, listbox, row):
        if row.note_id is None:              # section header: collapse/expand
            if self.search.get_text().strip():
                return
            col = self.app.store.ui["collapsed"]
            if row.section in col:
                col.remove(row.section)
            else:
                col.append(row.section)
            self.app.store.changed()
            self.refresh()
            return
        self.app.show_note(row.note_id)

    def _on_toggle_visible(self, _btn, nid):
        note = self.app.store.notes.get(nid)
        if note is None:
            return
        if note.get("hidden"):
            self.app.show_note(nid, focus=False)
        else:
            self.app.hide_note(nid)
        self.refresh()

    def _on_move(self, _btn, nid, section):
        note = self.app.store.notes.get(nid)
        if note is not None:
            note["section"] = section
            self.app.store.changed()
            self.refresh()

    def _on_delete(self, _btn, nid):
        note = self.app.store.notes.get(nid)
        if note is None:
            return
        if note.get("text", "").strip():
            dlg, area = self._dialog("Delete")
            t = Gtk.Label(label="Delete this note?", xalign=0)
            area.pack_start(t, False, False, 0)
            sub = Gtk.Label(label="It goes from this computer and your phone. This can't be undone.",
                            xalign=0)
            sub.set_line_wrap(True)
            sub.set_max_width_chars(42)
            sub.get_style_context().add_class("dn-muted")
            area.pack_start(sub, False, False, 0)
            self._dialog_button(dlg, "Cancel", Gtk.ResponseType.CANCEL)
            self._dialog_button(dlg, "Delete", Gtk.ResponseType.OK, danger=True)
            dlg.show_all()
            resp = dlg.run()
            dlg.destroy()
            if resp != Gtk.ResponseType.OK:
                return
        self.app.delete_note(nid)


# ------------------------------------------------------------- application --

class DeskNotesApp(Gtk.Application):
    def __init__(self):
        super().__init__(application_id=APP_ID,
                         flags=Gio.ApplicationFlags.HANDLES_COMMAND_LINE)
        self.store = None
        self.windows = {}     # note id -> NoteWindow (created when first shown)
        self.manager = None
        self._started = False
        self._quitting = False

    def do_startup(self):
        Gtk.Application.do_startup(self)
        self._theme = Gtk.CssProvider()
        Gtk.StyleContext.add_provider_for_screen(
            Gdk.Screen.get_default(), self._theme,
            Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        self._theme.load_from_data(THEME_CSS.format(**palette()).encode())
        try:   # follow Ubuntu when it switches between light and dark
            self._iface = Gio.Settings.new("org.gnome.desktop.interface")
            self._iface.connect("changed::color-scheme", lambda *_: self.apply_theme())
            self._iface.connect("changed::gtk-theme", lambda *_: self.apply_theme())
        except Exception:
            self._iface = None
        self.store = Store()
        self.store.on_change = self._store_changed
        self.sync = Sync(self.store, DATA_DIR)
        self.tags = Tags(DATA_DIR)
        self.sync.tags = self.tags
        self.tags.on_change = self._labels_changed
        self._sync_soon = None
        self.store.on_edit = self._edited
        self.store.on_delete = self.sync.note_deleted
        self.store.before_remote = self._flush_editor
        self.store.on_remote_update = self._remote_update
        self.store.on_remote_delete = self._remote_delete
        self.sync.start()
        # Keep running while notes are on screen, even with no manager.
        self.hold()

    def do_command_line(self, cmdline):
        args = cmdline.get_arguments()[1:]
        background = "--background" in args   # used when starting at login
        new_note = "--new-note" in args        # dock right-click: New Note
        show_all = "--show-all" in args        # dock right-click: Show All Notes

        if not self._started:
            self._started = True
            for note in list(self.store.notes.values()):
                if not note.get("hidden"):
                    self._window_for(note["id"]).reveal()
            if new_note:
                self.create_note()
            elif show_all:
                self.show_all_notes()
            elif not background or not self.store.notes:
                self.show_manager()
            if background:
                self.maybe_quit()
        elif new_note:
            self.create_note()
        elif show_all:
            self.show_all_notes(raise_them=True)
        else:
            # Opened again from the app menu while running: show the manager.
            self.show_manager()
        return 0

    def do_activate(self):
        self.show_manager()

    def rename_note(self, nid, name):
        note = self.store.notes.get(nid)
        if note is None or (note.get("title") or "") == name:
            return
        note["title"] = name
        if nid in self.windows:
            self.windows[nid]._update_title()
            self.windows[nid]._update_tag()
        self.store.changed()

    def set_task_label(self, text, label, note=None):
        """You picked a label by hand: remember it, tell the phone, redraw. In
        a topic note the point also moves to the note for that topic."""
        if label != topics.OTHER:
            self.tags.correct(text, label)
        if note is not None and note.get("topic") and label != note["topic"]:
            self.move_point(note, text, label)
        self._labels_changed()
        self._edited()

    def move_point(self, note, text, topic):
        self._flush_editor(note["id"])
        lines = note.get("text", "").split("\n")
        at = next((i for i, l in enumerate(lines) if task_text(l) == text), -1)
        got = topics.take(note.get("text", ""), at)
        if not got:
            return
        rest, block = got
        others = sorted((n for n in self.store.notes.values() if n is not note), key=note_order, reverse=True)
        to = topics.home(others, note.get("section"), topic)
        if to is None:
            to = self.store.new_note(section=note.get("section", "work"))
            to.pop("fresh", None)
            to.update({"topic": topic, "hidden": True})
        self._flush_editor(to["id"])
        to["text"] = topics.add(to.get("text", ""), [block])
        to["rank"] = now_ms() * 1000
        note["text"] = rest
        for n in (to, note):
            if n["id"] in self.windows:
                self.windows[n["id"]].load_remote()
        self.store.changed()
        if not rest.strip():
            self.delete_note(note["id"])

    def _labels_changed(self):
        for w in self.windows.values():
            w.textview.queue_draw()
            w._update_title()
            w._update_done_bar()
        if self.manager is not None:
            self.manager.schedule_refresh()

    def apply_theme(self):
        self._theme.load_from_data(THEME_CSS.format(**palette()).encode())
        for w in self.windows.values():
            w.apply_theme()
        if self.manager is not None:
            self.manager.refresh()

    # -- windows
    def _window_for(self, nid):
        win = self.windows.get(nid)
        if win is None:
            win = NoteWindow(self, self.store.notes[nid])
            self.windows[nid] = win
        return win

    def _store_changed(self):
        if self.manager is not None:
            self.manager.schedule_refresh()

    # -- sync
    def _edited(self):
        """A change made on this computer: sync it shortly."""
        if not self.sync.signed_in:
            return
        if self._sync_soon:
            GLib.source_remove(self._sync_soon)
        self._sync_soon = GLib.timeout_add(1500, self._sync_now)

    def _sync_now(self):
        self._sync_soon = None
        self.sync.kick()
        return False

    def _flush_editor(self, nid):
        win = self.windows.get(nid)
        if win is not None:
            win.editor.flush()

    def _remote_update(self, nid):
        win = self.windows.get(nid)
        if win is not None:
            win.load_remote()

    def _remote_delete(self, nid):
        win = self.windows.pop(nid, None)
        if win is not None:
            win.destroy()

    def show_manager(self):
        if self.manager is None:
            self.manager = ManagerWindow(self)
        self.manager.refresh()
        self.manager.show()
        self.manager.present()

    def hide_manager(self):
        if self.manager is not None:
            self.manager.hide()
        self.maybe_quit()

    def create_note(self, near=None, section="work"):
        x = y = None
        color = DEFAULT_COLOR
        if near is not None:
            nx, ny = near.get_position()
            x, y = nx + 30, ny + 30
            color = near.note.get("color", DEFAULT_COLOR)
            section = near.note.get("section", section)
        note = self.store.new_note(x, y, color, section)
        if section in self.store.ui["collapsed"]:      # make sure it's visible
            self.store.ui["collapsed"].remove(section)
            self.store.changed()
        win = self._window_for(note["id"])
        win.reveal()
        win.textview.grab_focus()

    def show_note(self, nid, focus=True):
        note = self.store.notes.get(nid)
        if note is None:
            return
        note["hidden"] = False
        note.pop("inbox", None)          # open again: not to be sorted yet
        win = self._window_for(nid)
        if focus or not win.get_visible():
            win.reveal()
        self.store.changed()

    def hide_note(self, nid):
        note = self.store.notes.get(nid)
        if note is None:
            return
        self._closed(note)
        win = self.windows.get(nid)
        if win is not None:
            win.hide()
        self.store.changed()
        self.maybe_quit()

    def _closed(self, note):
        """Off the screen. A new note now waits for the phone to sort it."""
        self._flush_editor(note["id"])
        note["hidden"] = True
        if note.pop("fresh", None) and note.get("text", "").strip() and self.sync.signed_in \
                and not note.get("topic") and not note.get("title"):
            note["inbox"] = True

    def show_all_notes(self, raise_them=False):
        for nid in list(self.store.notes):
            self.show_note(nid, focus=raise_them)

    def hide_all_notes(self):
        for nid in list(self.store.notes):
            self._closed(self.store.notes[nid])
            win = self.windows.get(nid)
            if win is not None:
                win.hide()
        self.store.changed()
        self.maybe_quit()

    def delete_note(self, nid):
        win = self.windows.pop(nid, None)
        if win is not None:
            win.destroy()
        self.store.delete(nid)
        self.maybe_quit()

    def maybe_quit(self):
        """Stop running only when nothing at all is on screen."""
        manager_open = self.manager is not None and self.manager.get_visible()
        notes_open = any(w.get_visible() for w in self.windows.values())
        if not manager_open and not notes_open and not self._quitting:
            self._quitting = True
            self.store.save_now()
            self.sync.flush_blocking()
            self.store.save_now()
            self.release()
            self.quit()

    def do_shutdown(self):
        for w in self.windows.values():
            w.editor.flush()
        if self.store:
            self.store.save_now()
        Gtk.Application.do_shutdown(self)


def main():
    Gdk.set_allowed_backends("x11")
    GLib.set_prgname("desknotes")          # lets the dock match our icon
    GLib.set_application_name("Desk Notes")
    app = DeskNotesApp()
    return app.run(sys.argv)


if __name__ == "__main__":
    sys.exit(main())
