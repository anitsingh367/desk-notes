"""
Cloud sync for Desk Notes (Supabase).

Only the shared parts of a note travel: its text, colour, section, topic,
name, place in the list and creation time. Window places and sizes stay on each device.

Rules:
  * Every note has "updated" (milliseconds) = when its content last changed.
  * When the same note changed on two devices, the newest edit wins
    (the server also refuses an older edit over a newer one).
  * A deleted note is kept on the server as a small "deleted" marker so
    other devices delete it too.

The network work runs in a background thread; anything that touches the
notes runs on the GTK main thread.
"""

import hashlib
import json
import os
import re
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

from gi.repository import GLib

SUPABASE_URL = "https://wvykmlwcicikdizwujit.supabase.co"
SUPABASE_KEY = "sb_publishable_Lp9T_szMXq1vcgunu6A7nQ_rhvpKC3Y"
INTERVAL = 8  # seconds between syncs while signed in

# the order of Personal and Work travels as one more row among the labels
TAB_KEY = "::first tab::"

SHARED = ("text", "color", "section", "created")
# topic, own name, place in the list, waiting to be sorted: only sent when set
EXTRA = {"topic": str, "title": str, "rank": int, "inbox": bool}


def now_ms():
    return int(time.time() * 1000)


def shared_of(note):
    d = {
        "text": note.get("text", ""),
        "color": note.get("color", "yellow"),
        "section": note.get("section", "work"),
        "created": float(note.get("created") or 0),
    }
    d.update({k: kind(note[k]) for k, kind in EXTRA.items() if note.get(k)})
    return d


def fingerprint(note):
    s = json.dumps(shared_of(note), sort_keys=True, ensure_ascii=False)
    return hashlib.sha1(s.encode("utf-8")).hexdigest()


class SyncError(Exception):
    pass


def _set_password(password, token):
    try:
        _request("PUT", "/auth/v1/user", {"password": password}, token=token)
    except SyncError as e:
        if "different from the old" not in str(e):     # it already is the password: fine
            raise


def read_link(text):
    """What a pasted password email link holds: ("hash", token) from the link
    itself, or ("session", access, refresh) from the page it opens."""
    def part(name):
        m = re.search(r"(?:^|[?&#\s])" + name + r"=([^&#\s\"'<>]+)", text.replace("&amp;", "&"))
        return urllib.parse.unquote(m.group(1)) if m else ""
    if part("access_token") and part("refresh_token"):
        return "session", part("access_token"), part("refresh_token")
    token = part("token_hash") or part("token")
    return ("hash", token) if token else None


def _request(method, path, body=None, token=None, headers=None, timeout=20):
    req = urllib.request.Request(SUPABASE_URL + path, method=method)
    req.add_header("apikey", SUPABASE_KEY)
    req.add_header("Authorization", "Bearer " + (token or SUPABASE_KEY))
    req.add_header("Content-Type", "application/json")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    try:
        with urllib.request.urlopen(req, data=data, timeout=timeout) as r:
            raw = r.read()
            return json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        try:
            info = json.loads(e.read() or b"{}")
            msg = (info.get("msg") or info.get("error_description")
                   or info.get("message") or info.get("error") or str(e))
        except Exception:
            msg = str(e)
        raise SyncError(msg) from None
    except (urllib.error.URLError, OSError) as e:
        raise SyncError("No connection") from e


class Sync:
    def __init__(self, store, data_dir):
        self.store = store
        self.path = os.path.join(data_dir, "sync.json")
        self.state = {"email": None, "user_id": None, "refresh": None,
                      "cursor": None, "labels_cursor": None, "synced": {}, "deletes": {}}
        self._token = None
        self._recovered = None
        self._token_until = 0
        self._busy = False
        self._again = False
        self._timer = None
        self._gen = 0  # bumped on sign in/out so old results are dropped
        self.status = "Not signed in"
        self.on_status = None  # called on the main thread when status changes
        self.tags = None       # task labels (tags.Tags), set by the app
        self._load()

    # ------------------------------------------------------------ state --
    def _load(self):
        try:
            with open(self.path, encoding="utf-8") as f:
                self.state.update(json.load(f))
        except FileNotFoundError:
            pass
        except Exception:
            pass
        if self.signed_in:
            self.status = "Signed in as " + (self.state["email"] or "")

    def _save(self):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self.state, f)
        os.chmod(tmp, 0o600)
        os.replace(tmp, self.path)

    @property
    def signed_in(self):
        return bool(self.state.get("refresh"))

    @property
    def email(self):
        return self.state.get("email")

    def _set_status(self, text):
        self.status = text
        if self.on_status:
            self.on_status()

    # ------------------------------------------------------------ hooks --
    def note_deleted(self, nid, note):
        """The user deleted a note here: tell the other devices."""
        if self.signed_in and (nid in self.state["synced"] or note.get("text")):
            self.state["deletes"][nid] = now_ms()
            self._save()
            self.kick()

    # ------------------------------------------------------- sign in/out --
    def sign_in(self, email, password, create, done):
        """Runs in the background; done(error_or_None) on the main thread."""
        def work():
            try:
                if create:
                    r = _request("POST", "/auth/v1/signup",
                                 {"email": email, "password": password})
                    if not (r or {}).get("access_token"):
                        return ("Account made. Open the email from Supabase, "
                                "tap the link, then sign in here.")
                r = _request("POST", "/auth/v1/token?grant_type=password",
                             {"email": email, "password": password})
                GLib.idle_add(self._signed_in, r, email)
                return None
            except SyncError as e:
                return str(e)

        def run():
            err = work()
            GLib.idle_add(lambda: (done(err), False)[1])
        threading.Thread(target=run, daemon=True).start()

    # -- forgotten or new password
    def _in_background(self, work, done):
        def run():
            try:
                err = work()
            except SyncError as e:
                err = str(e)
            GLib.idle_add(lambda: (done(err), False)[1])
        threading.Thread(target=run, daemon=True).start()

    def forgot(self, email, done):
        """Sends the email with the reset link."""
        def work():
            _request("POST", "/auth/v1/recover", {"email": email})
        self._in_background(work, done)

    def reset(self, link, password, done):
        """Sets a new password with the link from that email, and signs in."""
        def work():
            r = self._recovered      # the link works once: keep what it gave for a second try
            if r is None:
                got = read_link(link)
                if got is None:
                    return "That isn't the link. Copy the whole link from the email."
                if got[0] == "hash":
                    r = _request("POST", "/auth/v1/verify", {"type": "recovery", "token_hash": got[1]})
                else:
                    r = {"access_token": got[1], "refresh_token": got[2],
                         "user": _request("GET", "/auth/v1/user", token=got[1])}
                self._recovered = r
            _set_password(password, r["access_token"])
            self._recovered = None
            GLib.idle_add(self._signed_in, r, r["user"]["email"])
        self._in_background(work, done)

    def change_password(self, password, done):
        """A new password while signed in."""
        def work():
            for _ in range(40):          # let a running sync finish first
                if not self._busy:
                    break
                time.sleep(0.25)
            job = {"refresh": self.state["refresh"]}
            token = self._auth(job)
            if job.get("new_refresh"):
                self.state["refresh"] = job["new_refresh"]
                self._save()
            _set_password(password, token)
        self._in_background(work, done)

    def _signed_in(self, r, email):
        self.state.update({"email": email, "user_id": r["user"]["id"],
                           "refresh": r["refresh_token"], "cursor": None,
                           "labels_cursor": None, "synced": {}, "deletes": {}})
        if self.tags:
            self.tags.reset()
        self._gen += 1
        self._token = r["access_token"]
        self._token_until = time.time() + int(r.get("expires_in", 3600)) - 60
        self._save()
        self._set_status("Signed in as " + email)
        self.start()
        return False

    def sign_out(self):
        self.state.update({"email": None, "user_id": None, "refresh": None,
                           "cursor": None, "synced": {}, "deletes": {}})
        self._gen += 1
        self._token = None
        self._save()
        if self._timer:
            GLib.source_remove(self._timer)
            self._timer = None
        self._set_status("Not signed in")

    # ------------------------------------------------------------ loop --
    def start(self):
        if not self.signed_in:
            return
        if not self._timer:
            self._timer = GLib.timeout_add_seconds(INTERVAL, self._tick)
        self.kick()

    def _tick(self):
        if not self.signed_in:
            self._timer = None
            return False
        self.kick()
        return True

    def kick(self):
        """Start a sync now (or right after the one that is running)."""
        if not self.signed_in:
            return
        if self._busy:
            self._again = True
            return
        self._busy = True
        job = self._make_job()
        threading.Thread(target=self._thread, args=(job,), daemon=True).start()

    def flush_blocking(self):
        """On quit: send unsent edits right away (waits a few seconds at most)."""
        if not self.signed_in or self._busy:
            return
        job = self._make_job()
        if not job["push"]:
            return
        self._busy = True
        self._finish(job, self._work(job, timeout=5))

    def _make_job(self):
        notes = self.store.notes
        synced = self.state["synced"]
        push = []
        for nid, n in notes.items():
            fp = fingerprint(n)
            if synced.get(nid) == fp:
                continue
            if not n.get("text") and nid not in synced:
                continue  # brand-new empty note: wait until it has text
            push.append({"id": nid, "updated": int(n.get("updated") or now_ms()),
                         "deleted": False, "data": dict(shared_of(n), v=2), "_fp": fp})
        for nid, when in self.state["deletes"].items():
            push.append({"id": nid, "updated": int(when), "deleted": True,
                         "data": {}, "_fp": None})
        return {"gen": self._gen, "refresh": self.state["refresh"],
                "user_id": self.state["user_id"],
                "cursor": self.state["cursor"], "push": push,
                "labels": self.tags.pending() if self.tags else [],
                "tab": self.store.tab_to_send(),
                "labels_cursor": self.state.get("labels_cursor")}

    def _thread(self, job):
        result = self._work(job)
        GLib.idle_add(self._finish, job, result)

    def _auth(self, job, timeout=20):
        if self._token and time.time() < self._token_until:
            return self._token
        r = _request("POST", "/auth/v1/token?grant_type=refresh_token",
                     {"refresh_token": job["refresh"]}, timeout=timeout)
        self._token = r["access_token"]
        self._token_until = time.time() + int(r.get("expires_in", 3600)) - 60
        job["new_refresh"] = r["refresh_token"]
        return self._token

    def _work(self, job, timeout=20):
        result = {"rows": [], "pushed": [], "error": None}
        try:
            token = self._auth(job, timeout)
            # 1. what changed on the server since last time
            q = "/rest/v1/notes?select=id,updated,deleted,data,changed_at&order=changed_at.asc"
            if job["cursor"]:
                q += "&changed_at=gt." + urllib.request.quote(job["cursor"])
            result["rows"] = _request("GET", q, token=token, timeout=timeout) or []
            # 2. send our changes
            if job["push"]:
                body = [{"user_id": job["user_id"], "id": p["id"],
                         "updated": p["updated"], "deleted": p["deleted"],
                         "data": p["data"]} for p in job["push"]]
                back = _request(
                    "POST", "/rest/v1/notes?on_conflict=user_id,id", body,
                    token=token, timeout=timeout,
                    headers={"Prefer": "resolution=merge-duplicates,return=representation"}) or []
                accepted = {r["id"] for r in back}
                result["pushed"] = [p for p in job["push"] if p["id"] in accepted]
                # refused (a newer edit is on the server): fetch that one
                refused = [p["id"] for p in job["push"] if p["id"] not in accepted]
                if refused:
                    ids = ",".join('"%s"' % i for i in refused)
                    more = _request(
                        "GET", "/rest/v1/notes?select=id,updated,deleted,data,changed_at&id=in.("
                        + urllib.request.quote(ids) + ")", token=token, timeout=timeout) or []
                    result["rows"] += more
            # 3. task labels: send hand picks, get the phone's labels
            up = job["labels"] + ([(TAB_KEY, job["tab"])] if job.get("tab") else [])
            if up:
                now = now_ms()
                _request("POST", "/rest/v1/task_labels?on_conflict=user_id,key",
                         [{"user_id": job["user_id"], "key": k, "label": v,
                           "fixed": True, "updated": now} for k, v in up],
                         token=token, timeout=timeout,
                         headers={"Prefer": "resolution=merge-duplicates,return=minimal"})
                result["labels_pushed"] = job["labels"]
                result["tab_pushed"] = job.get("tab")
            lq = "/rest/v1/task_labels?select=key,label,fixed,changed_at&order=changed_at.asc"
            if job["labels_cursor"]:
                lq += "&changed_at=gt." + urllib.request.quote(job["labels_cursor"])
            result["label_rows"] = _request("GET", lq, token=token, timeout=timeout) or []
        except SyncError as e:
            result["error"] = str(e)
        except Exception as e:  # never let the thread die silently
            result["error"] = "Sync problem: %s" % e
        return result

    # ------------------------------------------------- back on main thread --
    def _finish(self, job, result):
        try:
            self._apply(job, result)
        finally:
            self._busy = False
        if self._again and self.signed_in:
            self._again = False
            GLib.timeout_add(300, lambda: (self.kick(), False)[1])
        return False

    def _apply(self, job, result):
        if not self.signed_in or job["gen"] != self._gen:
            return False  # signed out (or in again) meanwhile
        if job.get("new_refresh"):
            self.state["refresh"] = job["new_refresh"]
        if result["error"]:
            if "refresh" in result["error"].lower() and "token" in result["error"].lower():
                self.sign_out()
                self._set_status("Signed out - please sign in again")
                return False
            self._set_status("Offline - will retry")
            self._save()
            return False

        synced = self.state["synced"]
        deletes = self.state["deletes"]
        notes = self.store.notes
        changed = False
        removed = []
        cursor = self.state["cursor"]

        # Server rows first (they use the old "synced" marks to see what is
        # still unsent here).
        for row in result["rows"]:
            nid = row["id"]
            if row.get("changed_at") and (cursor is None or row["changed_at"] > cursor):
                cursor = row["changed_at"]
            if nid in notes:
                self.store.before_remote(nid)  # finish any half-typed edit first
            n = notes.get(nid)
            dirty = n is not None and synced.get(nid) != fingerprint(n)
            if row["deleted"]:
                if n is not None and (not dirty or int(n.get("updated") or 0) <= row["updated"]):
                    removed.append(nid)
                synced.pop(nid, None)
                if nid in deletes and deletes[nid] <= row["updated"]:
                    deletes.pop(nid, None)
                continue
            if nid in deletes:
                if deletes[nid] >= row["updated"]:
                    continue
                deletes.pop(nid, None)  # edited elsewhere after we deleted it
            if n is not None and dirty and int(n.get("updated") or 0) > row["updated"]:
                continue  # our unsent edit is newer
            data = row.get("data") or {}
            if n is None:
                n = self.store.add_synced_note(nid, data)
            else:
                for k in SHARED:
                    if k in data:
                        n[k] = data[k]
                n["format"] = "md"
            if "v" in data:      # an older app leaves these out: then keep ours
                for k in EXTRA:
                    if data.get(k):
                        n[k] = data[k]
                    else:
                        n.pop(k, None)
            n["updated"] = row["updated"]
            synced[nid] = fingerprint(n)
            self.store.remote_updated(nid)
            changed = True

        for p in result["pushed"]:
            if p["deleted"]:
                if deletes.get(p["id"]) == p["updated"]:
                    deletes.pop(p["id"], None)
                synced.pop(p["id"], None)
            else:
                synced[p["id"]] = p["_fp"]

        for nid in removed:
            self.store.remote_deleted(nid)
            changed = True

        self.state["cursor"] = cursor

        if self.tags:
            if result.get("labels_pushed"):
                self.tags.mark_pushed(result["labels_pushed"])
            rows = result.get("label_rows") or []
            for r in rows:
                at = r.get("changed_at")
                if at and (not self.state.get("labels_cursor") or at > self.state["labels_cursor"]):
                    self.state["labels_cursor"] = at
            if result.get("tab_pushed"):
                self.store.tab_sent(result["tab_pushed"])
            for r in rows:
                if r.get("key") == TAB_KEY:
                    self.store.tab_from_sync(r.get("label"))
            self.tags.apply_remote([r for r in rows if r.get("key") != TAB_KEY])
        self._save()
        if changed:
            self.store.changed(from_sync=True)
        self._set_status("Synced " + time.strftime("%H:%M"))
