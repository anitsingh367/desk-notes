# Desk Notes

Sticky notes for the Ubuntu desktop that stay exactly where you put them.

Built because other sticky-notes apps didn't work well on Ubuntu 26.04 (Wayland):
notes couldn't be moved, didn't remember their place, or looked broken.

## Features

- Notes remember their position, size, color and text across restarts
- **Always on top** and **Always on visible workspace** per note
- Rich text: bold, italic, strikethrough, headings, bullets, numbered lists and checkboxes
- Typing shortcuts: `- ` bullet, `[] ` checkbox, `1. ` numbered list, `# ` heading, `->` becomes →
- **Ctrl+Up / Ctrl+Down** moves a list item (with its sub-items)
- **Ctrl+V** turns Markdown (e.g. copied from Notion) into real formatting; **Ctrl+Shift+V** pastes plain text
- Undo / redo, clickable links (Ctrl+click), zoom (Ctrl + plus / minus)
- Copy a note as plain text with WhatsApp-style formatting
- **Notes Manager** with Work and Personal sections, search, show / hide and delete
- Follows Ubuntu's light / dark setting; starts automatically at login

## Install

```bash
./install.sh
```

Then open **Desk Notes** from the app menu. The installer may ask for your password
once to add small Ubuntu packages (GTK 3 for Python, SVG and cairo support).

## Uninstall

```bash
./uninstall.sh                # keeps your notes
./uninstall.sh --delete-notes # also deletes your notes
```

Notes are stored in `~/.local/share/desknotes/notes.json`.

## Keyboard shortcuts

| Action | Shortcut |
|---|---|
| New note | Ctrl+N |
| Bold / Italic / Strikethrough | Ctrl+B / Ctrl+I / Ctrl+D |
| Heading (big, small, off) | Ctrl+H |
| Checkbox | Ctrl+L |
| Move list item | Ctrl+Up / Ctrl+Down |
| Indent / outdent list item | Tab / Shift+Tab |
| Paste as plain text | Ctrl+Shift+V |
| Undo / Redo | Ctrl+Z / Ctrl+Shift+Z |
| Text size | Ctrl + plus / minus, Ctrl+0 to reset |

## Android app

The `android/` folder holds the phone version. Every change pushed to GitHub is built
automatically, and the app is published on the
[Releases page](https://github.com/anitsingh367/desk-notes/releases/tag/android-latest):
open it on your phone and tap **DeskNotes.apk** to install or update.

- **Notes Manager** with Work and Personal sections, search, move and delete
- **Editor** with checkboxes, bullets, numbered lists, headings, bold, italic and strikethrough;
  lists continue on Enter, and `->` becomes →
- **Home-screen widgets**: a paper sticky note (pin, folded corner) and a Nothing-style black widget;
  tick boxes right on the home screen, and choose where the note sits inside the widget
- **Edge drawer**: a thin yellow tab on the screen edge opens your notes over any app
- **Pinned notes**: keep a note floating on screen, drag it anywhere, shrink it to a dot
- Works as an Android 17 **Bubble** (long-press the app icon › Bubble)

## Finished points

- Ticked or struck-through points gather at the top of their list and are
  tucked away behind one line, **DONE 08**. Click it to show or hide them;
  each note remembers this on each device. In the phone's drawer they always
  start tucked away.
- While tucked away, a short brief says what was done, grouped by label.
  In an open note, click the brief to read all of it.
- A note's title is its topic when at least half of its open points are about
  one ("Business"), else its first open point. A heading or a plain first line
  of your own always wins.
- The brief and the title are made by simple rules from the labels and key
  words. They are only shown, never written into the note.

## Topics

Write anything into a new note and close it. Its points move to the notes they
belong to: Shopping, Money, Study, Business and so on.

- A topic without a note gets one. A note with your own header ("Lisbon trip")
  gets the points that mention it. Points it isn't sure about stay
  together with the rest when the note is mainly about one thing, else they go
  to "Other". Sub-points help to tell what a point is about.
- Each topic has one note in Personal and one in Work.
- Notes that just got points go to the top, the one that got the most first.
  Hold and drag a note (on the laptop: drag it) to arrange the list yourself.
- **UNDO** puts everything back, until one of those notes is changed again.
- Wrong place? Tap the small arrows next to the point and pick a topic. The
  point moves there and the app learns from it.
- Tap a topic note's name to rename it (on the laptop: right-click in the list).
- Notes from before stay as they are until you tap **[AI ON]** > **Sort old**.
  One that is already about one thing then stays whole.
- Running text and pinned notes are left alone.
- The phone does the sorting, with the words in `topics.txt` and a small model
  that compares meanings, all on the phone. A note you close on the laptop is
  sorted by the phone at its next sync.

## AI writer (Android, optional)

Tap **[AI OFF]** at the top of the phone app to download it once (384 MB; about
750 MB of storage in all). It then writes a short brief of what is done.

- It runs only on the phone. The model is LFM2.5-350M (Liquid AI), run with
  LiteRT-LM. Only the model file is downloaded; no note text is sent for it.
- It starts a few seconds after you change a note or open the app or drawer,
  and only when something new needs writing. It waits when the phone is saving
  battery or low on memory.
- Both AI models run in a separate process that ends when they finish, so all
  their memory goes back to the phone. On an emulator: up to 686 MB while
  writing, nothing after. The edge tab's own process used 79-89 MB.
- A brief may only use words from your own points. Anything that fails that
  check is shown in your own words after "Also done".
- Points that aren't in English are left alone.

## Sync between computer and phone

Press **Sync…** at the bottom of the Notes Manager (on both the computer and
the phone) and sign in with the same email and password. The first time, use
**Create account**, then tap the link in the email Supabase sends.

- Text, colour, Personal/Work and which of the two comes first (the up-down
  arrows next to the top one) sync. Window places and pinning stay per device.
- If the same note was changed on both, the newest edit wins.
- The computer syncs while Desk Notes is open; the phone every few seconds
  while the app is open, and about once a minute otherwise.
- Notes are stored in a Supabase database; each account can only see its own notes.

## How it works

Python + GTK 3. The app runs through XWayland on purpose, because that lets windows
choose their own position and stay on top, which Wayland apps can't do on GNOME.
