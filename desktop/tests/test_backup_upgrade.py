"""Offline backup tests. All state, passwords and provider names are fixtures."""
import base64
import copy
import json
from pathlib import Path
import tempfile
import threading
import types
import unittest
from unittest.mock import patch

import myplyr_backup as backup

PASSWORD = "fixture-pass-123"


def fixture(host="alpha.invalid", user="fixture-user", name="اشتراك تجريبي"):
    scope = host + "|" + user
    return {"iptv_subs": [{"name": name, "host": host, "user": user, "pass": "fixture-secret"}],
        "iptv_active": 0, "scoped_v1_done": True,
        "scoped": {scope: {"favorites": {"vod_1": {"id": 1, "kind": "movies", "name": name}},
            "positions": {"iptv:vod:1": {"key": "iptv:vod:1", "title": name, "pos": 70, "dur": 100, "ts": 20}}}},
        "favorites": {}, "positions": {},
        "history": [{"url": "https://media.invalid/movie.mp4", "title": "fixture history", "ts": 20}],
        "playlist": [{"id": 1, "kind": "movies", "type": "fav", "title": "fixture list"}],
        "settings": {"theme": "dark"}, "downloads_dir": "C:/fixture-downloads",
        "api_token": "fixture-session-only", "sync_secret": "fixture-sync-only",
        "update_source": "https://trust.invalid", "update_public_key": "fixture-trust-only",
        "ffmpeg_path": "C:/fixture-tools/ffmpeg.exe", "ytdlp_version": "fixture-tool-cache"}


class Store:
    def __init__(self, folder, state=None):
        self.folder = Path(folder)
        self.lock = threading.RLock()
        self.state = copy.deepcopy(state if state is not None else fixture())
        self.writes, self.invalidations = 0, 0
        self.state_file = self.folder / "fixture-state.json"
        self.state_file.write_text(json.dumps(self.state), encoding="utf-8")
        self.ctx = {"APP_DIR": str(self.folder), "_state_lock": self.lock,
            "load_state": self.load, "save_state": self.save,
            "invalidate_after_restore": self.invalidate}

    def load(self):
        with self.lock:
            state = copy.deepcopy(self.state)
            subs = state.get("iptv_subs") or []
            idx = state.get("iptv_active", 0)
            scope = backup._scope(subs[idx]) if subs else "default"
            state["_scope"] = scope
            for field in ("favorites", "positions"):
                state[field] = copy.deepcopy(state.get("scoped", {}).get(scope, {}).get(field, {}))
            return state

    def save(self, state):
        assert self.lock._is_owned(), "restore must hold the state transaction lock"
        new = copy.deepcopy(state)
        scope = new.pop("_scope")
        bucket = new.setdefault("scoped", {}).setdefault(scope, {})
        for field in ("favorites", "positions"):
            bucket[field] = new.pop(field, {})
            new[field] = {}
        tmp = self.folder / "fixture-state.tmp"
        tmp.write_text(json.dumps(new), encoding="utf-8")
        tmp.replace(self.state_file)
        self.state = new
        self.writes += 1

    def invalidate(self):
        self.invalidations += 1


class BackupTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.store = Store(self.temp.name)
        backup._PREVIEWS.clear()

    def test_negative_bass_roundtrips_and_audio_bounds_match_player(self):
        setting = {"myplyr_audio_boost": json.dumps({"enabled": True, "mode": "boost", "gain": 2, "bass": -12})}
        data = self.export(browser_settings=setting)
        preview = self.preview(data)
        restored = self.restore(preview)
        self.assertEqual(json.loads(restored["browser_settings"]["myplyr_audio_boost"])["bass"], -12)
        for invalid in ({"gain": 0}, {"gain": 4}, {"bass": -13}, {"bass": 16}):
            result = self.call("export", {"password": PASSWORD, "browser_settings": {"myplyr_audio_boost": json.dumps(invalid)}})
            self.assertFalse(result["ok"])

    def call(self, route, body=None, ctx=None):
        return backup.handle_api("/api/backup_" + route, body or {}, ctx or self.store.ctx)

    def export(self, state=None, **kwargs):
        if state is not None:
            return base64.b64encode(backup._seal(state, PASSWORD)).decode("ascii")
        result = self.call("export", {"password": PASSWORD, **kwargs})
        self.assertTrue(result["ok"], result)
        return result["data"]

    def preview(self, data=None, **kwargs):
        result = self.call("preview", {"password": PASSWORD, "data": data or self.export(), **kwargs})
        self.assertTrue(result["ok"], result)
        return result

    def restore(self, preview, mode="merge", **kwargs):
        return self.call("restore", {"token": preview["token"], "mode": mode, **kwargs})

    def assert_unchanged(self, before):
        self.assertEqual(self.store.state, before)
        self.assertEqual(self.store.writes, 0)
        self.assertEqual(self.store.invalidations, 0)
        self.assertFalse((self.store.folder / "backups").exists())

    def test_unknown_route_is_unhandled(self):
        self.assertIsNone(backup.handle_api("/api/other", {}, self.store.ctx))

    def test_roundtrip_encrypted_envelope_excludes_runtime_secrets_and_trust(self):
        data = self.export(browser_settings={"myplyr_autoplay": "false", "api_token": "ignore"})
        raw = base64.b64decode(data)
        self.assertNotIn(b"fixture-secret", raw)
        self.assertNotIn(b"fixture-user", raw)
        envelope = json.loads(raw)
        self.assertEqual(envelope["cipher"], "AES-256-GCM")
        state, created = backup._open(data, PASSWORD)
        self.assertTrue(created)
        self.assertEqual(state["iptv_subs"][0]["pass"], "fixture-secret")
        for key in ("api_token", "sync_secret", "update_source", "update_public_key", "ffmpeg_path", "downloads_dir", "ytdlp_version"):
            self.assertNotIn(key, state)
        self.assertEqual(state["browser_settings"], {"myplyr_autoplay": "false"})
        self.assertEqual(self.store.writes, 0)

    def test_each_export_has_fresh_random_salt_and_nonce(self):
        first, second = self.export(), self.export()
        a, b = json.loads(base64.b64decode(first)), json.loads(base64.b64decode(second))
        self.assertNotEqual(a["nonce"], b["nonce"])
        self.assertNotEqual(a["kdf"]["salt"], b["kdf"]["salt"])
        self.assertNotEqual(first, second)

    def test_wrong_password_changes_nothing(self):
        before = copy.deepcopy(self.store.state)
        data = self.export()
        result = self.call("preview", {"password": "wrong-fixture-password", "data": data})
        self.assertFalse(result["ok"])
        self.assertEqual(result["code"], "authentication_failed")
        self.assert_unchanged(before)

    def test_ciphertext_tampering_changes_nothing(self):
        before = copy.deepcopy(self.store.state)
        envelope = json.loads(base64.b64decode(self.export()))
        cipher = bytearray(base64.b64decode(envelope["ciphertext"]))
        cipher[10] ^= 1
        envelope["ciphertext"] = base64.b64encode(cipher).decode("ascii")
        result = self.call("preview", {"password": PASSWORD, "data": base64.b64encode(json.dumps(envelope).encode()).decode()})
        self.assertEqual(result["code"], "authentication_failed")
        self.assert_unchanged(before)

    def test_kdf_parameter_bomb_is_rejected_before_derivation(self):
        envelope = json.loads(base64.b64decode(self.export()))
        envelope["kdf"]["n"] = 2**30
        with patch.object(backup, "_crypto", return_value=(None, unittest.mock.Mock(side_effect=AssertionError("must not derive")), Exception)):
            result = self.call("preview", {"password": PASSWORD, "data": base64.b64encode(json.dumps(envelope).encode()).decode()})
        self.assertFalse(result["ok"])
        self.assertEqual(result["code"], "invalid_backup")

    def test_malformed_and_truncated_envelopes_change_nothing(self):
        before = copy.deepcopy(self.store.state)
        for raw in (b"", b"null", b"[]", b"{}", b'{"version":1,"version":2}', b'{"ciphertext":"unfinished'):
            with self.subTest(raw=raw):
                result = self.call("preview", {"password": PASSWORD, "data": base64.b64encode(raw).decode()})
                self.assertFalse(result["ok"])
        self.assert_unchanged(before)

    def test_oversized_transport_is_rejected_without_decrypting(self):
        before = copy.deepcopy(self.store.state)
        result = self.call("preview", {"password": PASSWORD, "data": "A" * (backup.MAX_DATA_CHARS + 4)})
        self.assertEqual(result["code"], "too_large")
        self.assert_unchanged(before)

    def test_invalid_decrypted_state_does_not_create_preview(self):
        before = copy.deepcopy(self.store.state)
        for state in ({"iptv_subs": "broken"}, {"scoped": {"a": []}}, {"positions": {"x": "wrong"}}, {"iptv_subs": [], "iptv_active": True}):
            with self.subTest(state=state):
                result = self.call("preview", {"password": PASSWORD, "data": self.export(state)})
                self.assertFalse(result["ok"])
        self.assertEqual(backup._PREVIEWS, {})
        self.assert_unchanged(before)

    def test_preview_reports_counts_without_mutating_state(self):
        before = copy.deepcopy(self.store.state)
        preview = self.preview()
        self.assertEqual(preview["summary"]["subscriptions"], 1)
        self.assertEqual(preview["summary"]["favorites"], 1)
        self.assertEqual(preview["summary"]["positions"], 1)
        self.assertEqual(preview["summary"]["playlist"], 1)
        self.assertEqual(preview["expires_in"], 300)
        self.assertNotIn("fixture-user", json.dumps(preview))
        self.assert_unchanged(before)

    def test_replace_preserves_local_trust_and_creates_encrypted_recoverable_snapshot(self):
        original = copy.deepcopy(self.store.state)
        incoming = fixture("beta.invalid", "other-user", "اشتراك آخر")
        incoming["downloads_dir"] = "Z:/do-not-import"
        incoming["update_source"] = "https://attacker.invalid"
        result = self.restore(self.preview(self.export(incoming)), "replace")
        self.assertTrue(result["ok"], result)
        self.assertEqual(self.store.state["iptv_subs"][0]["host"], "beta.invalid")
        for key in ("downloads_dir", "api_token", "sync_secret", "update_source", "update_public_key", "ffmpeg_path"):
            self.assertEqual(self.store.state[key], original[key])
        self.assertEqual(self.store.invalidations, 1)
        snapshot = self.store.folder / "backups" / result["snapshot"]
        self.assertTrue(snapshot.exists())
        raw = snapshot.read_bytes()
        self.assertNotIn(b"fixture-secret", raw)
        previous, _ = backup._open(base64.b64encode(raw).decode(), PASSWORD)
        self.assertEqual(previous["iptv_subs"][0]["host"], "alpha.invalid")
        self.assertEqual(previous["scoped"]["alpha.invalid|fixture-user"]["positions"]["iptv:vod:1"]["pos"], 70)

    def test_merge_preserves_scope_isolation_for_colliding_ids(self):
        incoming = fixture("beta.invalid", "other-user", "other media")
        incoming["scoped"]["beta.invalid|other-user"]["positions"]["iptv:vod:1"]["pos"] = 12
        result = self.restore(self.preview(self.export(incoming)))
        self.assertTrue(result["ok"], result)
        state = self.store.state
        self.assertEqual(len(state["iptv_subs"]), 2)
        self.assertEqual(state["iptv_active"], 0)
        self.assertEqual(state["scoped"]["alpha.invalid|fixture-user"]["positions"]["iptv:vod:1"]["pos"], 70)
        self.assertEqual(state["scoped"]["beta.invalid|other-user"]["positions"]["iptv:vod:1"]["pos"], 12)
        self.assertEqual(self.store.load()["favorites"]["vod_1"]["name"], "اشتراك تجريبي")

    def test_merge_same_account_preserves_current_credentials_and_uses_latest_position(self):
        incoming = fixture()
        incoming["iptv_subs"][0]["pass"] = "incoming-old-password"
        incoming["scoped"]["alpha.invalid|fixture-user"]["positions"]["iptv:vod:1"].update(pos=25, ts=30)
        result = self.restore(self.preview(self.export(incoming)))
        self.assertTrue(result["ok"], result)
        self.assertEqual(len(self.store.state["iptv_subs"]), 1)
        self.assertEqual(self.store.state["iptv_subs"][0]["pass"], "fixture-secret")
        self.assertEqual(self.store.load()["positions"]["iptv:vod:1"]["pos"], 25)

    def test_preview_token_is_one_use(self):
        preview = self.preview()
        self.assertTrue(self.restore(preview)["ok"])
        self.assertEqual(self.restore(preview)["code"], "invalid_token")
        self.assertEqual(self.store.writes, 1)

    def test_expired_preview_changes_nothing(self):
        before = copy.deepcopy(self.store.state)
        preview = self.preview()
        backup._PREVIEWS[preview["token"]]["expires"] = 0
        self.assertEqual(self.restore(preview)["code"], "invalid_token")
        self.assert_unchanged(before)

    def test_token_cannot_be_used_in_another_state_directory(self):
        preview = self.preview()
        other = dict(self.store.ctx, APP_DIR=str(self.store.folder / "other"))
        result = self.call("restore", {"token": preview["token"], "mode": "replace"}, other)
        self.assertEqual(result["code"], "invalid_token")
        self.assertEqual(self.store.writes, 0)

    def test_running_and_paused_draining_workers_block_restore_without_consuming_token(self):
        before = copy.deepcopy(self.store.state)
        preview = self.preview()
        downloader = types.SimpleNamespace(_lock=threading.RLock(), jobs={},
            listing=lambda: [{"status": "paused"}], has_active_workers=lambda: True)
        self.store.ctx["downloader"] = downloader
        self.assertEqual(self.restore(preview)["code"], "downloads_active")
        self.assert_unchanged(before)
        downloader.has_active_workers = lambda: False
        self.assertTrue(self.restore(preview)["ok"])

    def test_subprocess_still_running_blocks_restore(self):
        preview = self.preview()
        downloader = types.SimpleNamespace(_lock=threading.RLock(), listing=lambda: [],
            jobs={"j": types.SimpleNamespace(proc=types.SimpleNamespace(poll=lambda: None))})
        self.store.ctx["downloader"] = downloader
        self.assertEqual(self.restore(preview)["code"], "downloads_active")
        self.assertEqual(self.store.writes, 0)

    def test_snapshot_io_failure_does_not_save_or_invalidate(self):
        before = copy.deepcopy(self.store.state)
        preview = self.preview()
        with patch.object(backup, "_snapshot", side_effect=OSError("fixture-secret-in-error")):
            result = self.restore(preview)
        self.assertFalse(result["ok"])
        self.assertNotIn("fixture-secret", json.dumps(result))
        self.assert_unchanged(before)

    def test_atomic_save_failure_preserves_original_file_and_snapshot(self):
        preview = self.preview()
        original = self.store.state_file.read_bytes()
        self.store.ctx["save_state"] = unittest.mock.Mock(side_effect=OSError("disk fixture"))
        self.assertFalse(self.restore(preview)["ok"])
        self.assertEqual(self.store.state_file.read_bytes(), original)
        self.assertEqual(len(list((self.store.folder / "backups").glob("*.myplyrbak"))), 1)
        self.assertEqual(self.store.invalidations, 0)

    def test_restore_makes_no_provider_requests(self):
        import urllib.request
        import socket
        preview = self.preview()
        with patch.object(urllib.request, "urlopen", side_effect=AssertionError("network forbidden")), patch.object(socket, "create_connection", side_effect=AssertionError("network forbidden")):
            self.assertTrue(self.restore(preview)["ok"])

    def test_browser_settings_sanitize_and_merge_preserve_current_choices(self):
        source = fixture("beta.invalid", "other")
        source["browser_settings"] = {"myplyr_autoplay": "true", "myplyr_sub_style": '{"size":"huge","shadow":false,"token":"drop"}', "evil": "drop"}
        result = self.restore(self.preview(self.export(source)), browser_settings={"myplyr_autoplay": "false"})
        self.assertTrue(result["ok"], result)
        self.assertEqual(result["browser_settings"]["myplyr_autoplay"], "false")
        self.assertEqual(json.loads(result["browser_settings"]["myplyr_sub_style"]), {"size": "huge", "shadow": False})
        self.assertNotIn("evil", result["browser_settings"])

    def test_reminders_merge_by_id_within_scope_and_strip_unknown_fields(self):
        original = {"id": "fixture-id", "stream_id": "8", "title": "program", "channel": "fixture", "start": 100, "end": 200}
        self.store.state["epg_reminders"] = {"scope-hash": [original]}
        source = fixture()
        source["epg_reminders"] = {"scope-hash": [{**original, "token": "excluded"}], "other-scope": [{**original, "title": "other"}]}
        result = self.restore(self.preview(self.export(source)))
        self.assertTrue(result["ok"], result)
        reminders = self.store.state["epg_reminders"]
        self.assertEqual(len(reminders["scope-hash"]), 1)
        self.assertEqual(len(reminders["other-scope"]), 1)
        self.assertNotIn("token", reminders["other-scope"][0])

    def test_invalid_cover_urls_cannot_smuggle_markup_or_schemes(self):
        before = copy.deepcopy(self.store.state)
        for cover in ("javascript:alert(1)", "data:image/svg+xml,test", "https://logo.invalid/x' onerror='alert(1)",
                      "//logo.invalid/x", "https://logo.invalid/" + chr(10), "/assets/../secret"):
            with self.subTest(cover=cover):
                state = fixture()
                state["scoped"]["alpha.invalid|fixture-user"]["favorites"]["vod_1"]["cover"] = cover
                result = self.call("preview", {"password": PASSWORD, "data": self.export(state)})
                self.assertFalse(result["ok"])
        self.assert_unchanged(before)

    def test_valid_covers_and_plain_display_angle_brackets_are_preserved(self):
        state = fixture()
        rec = state["scoped"]["alpha.invalid|fixture-user"]["favorites"]["vod_1"]
        rec.update(name="فيلم <نسخة خاصة>", cover="https://logo.invalid/cover.png")
        portable, _ = backup._open(self.export(state), PASSWORD)
        self.assertEqual(portable["scoped"]["alpha.invalid|fixture-user"]["favorites"]["vod_1"]["name"], "فيلم <نسخة خاصة>")
        rec["cover"] = "/assets/poster.png"
        self.assertTrue(self.preview(self.export(state))["ok"])

    def test_malformed_numeric_progress_cannot_be_restored(self):
        before = copy.deepcopy(self.store.state)
        for position in ("not-a-number", -1, True):
            state = fixture()
            state["scoped"]["alpha.invalid|fixture-user"]["positions"]["iptv:vod:1"]["pos"] = position
            result = self.call("preview", {"password": PASSWORD, "data": self.export(state)})
            self.assertFalse(result["ok"])
        self.assert_unchanged(before)

    def test_password_bounds_and_invalid_mode(self):
        for password in (None, "short", "x" * 1025):
            self.assertEqual(self.call("export", {"password": password})["code"], "invalid_password")
        preview = self.preview()
        self.assertEqual(self.restore(preview, "delete")["code"], "invalid_mode")
        self.assertEqual(self.store.writes, 0)


if __name__ == "__main__":
    unittest.main()
