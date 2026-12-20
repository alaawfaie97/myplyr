"""Offline regression tests: fake HTTP streams/processes and temporary app state only."""
import http.client
import io
import json
import os
import tempfile
import threading
import unittest
import urllib.error
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest.mock import patch

from myplyr_downloads import create_downloader, _safe_name, _dpapi, _protect_url, _unprotect_url, _CredentialError


URL = "https://example.invalid/media.mp4"


class Job:
    def __init__(self, jid, url, name, audio_url="", height=0, series="", ep=""):
        self.id, self.url, self.name = jid, url, name
        self.audio_url, self.height, self.series, self.ep = audio_url, height, series, ep
        self.engine, self.proc, self.thread = "direct", None, None
        self.status, self.done, self.total, self.speed, self.error = "running", 0, 0, "", ""

    def filename(self):
        return self.name

    def to_dict(self):
        return {"id": self.id, "name": self.name, "status": self.status,
                "done": self.done, "total": self.total,
                "pct": round(self.done / self.total * 100, 1) if self.total else 0,
                "error": self.error, "height": self.height, "speed": self.speed,
                "file": self.filename() if self.status == "done" else ""}


class Base:
    def __init__(self):
        self.jobs, self._lock = {}, threading.Lock()
        self.responses, self.requests = [], []
        self.requests_lock = threading.Lock()

    def _open_stream(self, url, headers, timeout=30):
        with self.requests_lock:
            self.requests.append((url, dict(headers)))
            if not self.responses:
                raise OSError("offline fixture exhausted")
            response = self.responses.pop(0)
        if isinstance(response, Exception):
            raise response
        return response


class Response:
    def __init__(self, body=b"", status=200, headers=None, chunks=None):
        self.status = status
        self.headers = headers if headers is not None else {"Content-Length": str(len(body))}
        self.chunks = list(chunks) if chunks is not None else [body, b""]
        self.closed = False

    def read(self, _size=-1):
        if not self.chunks:
            return b""
        item = self.chunks.pop(0)
        if isinstance(item, Exception):
            raise item
        return item

    def close(self):
        self.closed = True


class BlockingResponse(Response):
    """Simulate an upstream read that does not immediately honor close()."""
    def __init__(self):
        super().__init__(headers={"Content-Length": "6", "ETag": '"same"'})
        self.entered, self.release = threading.Event(), threading.Event()
        self.reads = 0

    def read(self, _size=-1):
        self.reads += 1
        if self.reads == 1:
            return b"abc"
        self.entered.set()
        if not self.release.wait(5):
            raise OSError("fixture timed out")
        return b"def" if self.reads == 2 else b""


class Process:
    def __init__(self, lines="", rc=0):
        self.stdout = io.StringIO(lines)
        self.rc = rc
        self.pid = None

    def poll(self):
        return self.rc

    def wait(self, timeout=None):
        return self.rc

    def terminate(self):
        self.rc = -15

    def kill(self):
        self.rc = -9


class BlockingOutput:
    def __init__(self, owner):
        self.owner = owner

    def __iter__(self):
        yield '__MYPLYR_PROGRESS__{"downloaded_bytes":3,"total_bytes":6,"speed":1024}'
        self.owner.entered.set()
        self.owner.release.wait(5)

    def close(self):
        pass


class BlockingProcess(Process):
    def __init__(self):
        super().__init__(rc=None)
        self.entered, self.release = threading.Event(), threading.Event()
        self.stdout = BlockingOutput(self)

    def wait(self, timeout=None):
        self.release.wait(5 if timeout is None else timeout)
        return self.rc

    def terminate(self):
        self.rc = -15
        self.release.set()

    def kill(self):
        self.terminate()


class DownloadTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="myplyr-download-tests-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.state = self.root / "state"
        self.out = self.root / "downloads"
        self.state.mkdir()
        self.out.mkdir()
        self.notifications = []
        if os.name != "nt":
            # Test-only codec for offline non-Windows CI; production fails closed.
            codec = patch("myplyr_downloads._dpapi", side_effect=lambda data, protect: bytes(b ^ 165 for b in data))
            codec.start()
            self.addCleanup(codec.stop)
        self.context = {"APP_DIR": str(self.state), "get_downloads_dir": lambda: str(self.out),
                        "unwrap_local_url": lambda value: value,
                        "ytdlp_command": lambda: ["fake-yt-dlp"],
                        "notify_done": lambda name: self.notifications.append(name)}
        self.downloaders = []
        self.releases = []
        self.addCleanup(self.stop_workers)

    def stop_workers(self):
        for event in self.releases:
            event.set()
        for downloader in self.downloaders:
            for job in list(downloader.jobs.values()):
                if job.thread and job.thread.is_alive():
                    downloader.action(job.id, "cancel")
                    job.thread.join(5)

    def make(self):
        downloader = create_downloader(Base, Job, self.context)
        downloader.RETRY_DELAY = 0
        downloader.MAX_RETRIES = 4
        downloader.STOP_TIMEOUT = 0.02
        self.downloaders.append(downloader)
        return downloader

    def seed(self, partial=b"", engine="direct", status="paused", http=None, **values):
        record = {"id": "123456789", "url": URL, "name": "movie.mp4", "audio_url": "",
                  "height": 720 if engine == "ytdlp" else 0, "series": "", "ep": "",
                  "engine": engine, "status": status, "directory": str(self.out),
                  "done": len(partial), "total": 0, "http": http or {}}
        record.update(values)
        (self.state / "downloads.json").write_text(json.dumps({"version": 1, "jobs": [record]}), encoding="utf-8")
        downloader = self.make()
        job = downloader.jobs[record["id"]]
        if partial:
            Path(downloader.path_of(job)).write_bytes(partial)
        return downloader, job

    def wait(self, downloader, result):
        self.assertIn("id", result, result)
        job = downloader.jobs[result["id"]]
        job.thread.join(5)
        self.assertFalse(job.thread.is_alive(), "download worker did not finish")
        return job

    def resume(self, downloader, job):
        result = downloader.action(job.id, "resume")
        self.assertEqual(result, {"ok": True})
        return self.wait(downloader, {"id": job.id})

    def test_metadata_v2_encrypts_both_urls_and_restores_runtime_values(self):
        downloader, job = self.seed(partial=b"partial")
        job.url = "https://provider.example.invalid/movie/private-user/private-password/12.mp4?token=private-token"
        job.audio_url = "https://provider.example.invalid/audio?password=secret-audio"
        self.assertTrue(downloader._persist())
        raw = (self.state / "downloads.json").read_text(encoding="utf-8")
        stored = json.loads(raw)
        self.assertEqual(stored["version"], 2)
        for value in (job.url, job.audio_url, "private-user", "private-password", "private-token", "secret-audio"):
            self.assertNotIn(value, raw)
        for key in ("url", "audio_url"):
            self.assertEqual(stored["jobs"][0][key]["scheme"], "windows-dpapi-user-v1")
        restored = self.make()
        recovered = restored.jobs[job.id]
        self.assertEqual(recovered.url, job.url)
        self.assertEqual(recovered.audio_url, job.audio_url)
        self.assertEqual(recovered.status, "paused")
        self.assertFalse(restored.persistence_blocked)
        self.assertEqual(restored.requests, [])
        self.assertEqual(Path(restored.path_of(recovered)).read_bytes(), b"partial")

    def test_legacy_metadata_is_migrated_only_on_next_successful_save(self):
        downloader, job = self.seed(partial=b"abc")
        before = (self.state / "downloads.json").read_bytes()
        self.assertEqual(json.loads(before)["version"], 1)
        self.assertEqual(job.url, URL)
        self.assertEqual((self.state / "downloads.json").read_bytes(), before)
        self.assertTrue(downloader._persist())
        migrated = (self.state / "downloads.json").read_bytes()
        self.assertEqual(json.loads(migrated)["version"], 2)
        self.assertNotIn(URL.encode(), migrated)
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"abc")

    def test_decrypt_failure_blocks_all_writes_and_preserves_partial_and_metadata(self):
        downloader, job = self.seed(partial=b"keep partial")
        job.url = "https://provider.example.invalid/private-user/private-password/one.mp4"
        job.audio_url = "https://provider.example.invalid/audio?secret=do-not-expose"
        self.assertTrue(downloader._persist())
        file = self.state / "downloads.json"
        before = file.read_bytes()
        with patch("myplyr_downloads._dpapi", side_effect=OSError("wrong Windows user")):
            restored = self.make()
        self.assertTrue(restored.persistence_blocked)
        self.assertIn("Windows", restored.persistence_error)
        blocked = restored.jobs[job.id]
        self.assertEqual(blocked.url, "")
        self.assertEqual(blocked.audio_url, "")
        self.assertFalse(restored.listing()[0]["resumable"])
        self.assertIn(restored.path_of(blocked), restored.protected_paths())
        for action in ("resume", "cancel", "pause"):
            self.assertIn("error", restored.action(job.id, action))
        self.assertIn("error", restored.start(URL, "another"))
        self.assertFalse(restored._persist())
        restored.shutdown()
        self.assertEqual(file.read_bytes(), before)
        self.assertEqual(Path(restored.path_of(blocked)).read_bytes(), b"keep partial")
        self.assertFalse(list(self.state.glob("downloads.json.tmp.*")))
        self.assertFalse(restored.has_active_workers())
        visible = json.dumps({"items": restored.listing(), "error": restored.persistence_error})
        for secret in (job.url, job.audio_url, "private-user", "private-password", "do-not-expose"):
            self.assertNotIn(secret, visible)

    def test_encryption_failure_never_falls_back_to_plaintext_or_replaces_metadata(self):
        downloader, job = self.seed(partial=b"keep")
        before = (self.state / "downloads.json").read_bytes()
        with patch("myplyr_downloads._dpapi", side_effect=OSError("encryption unavailable")):
            self.assertFalse(downloader._persist())
            result = downloader.start(URL + "?password=new-secret", "new")
        self.assertIn("error", result)
        self.assertEqual((self.state / "downloads.json").read_bytes(), before)
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"keep")
        self.assertEqual(downloader.requests, [])
        self.assertFalse(list(self.state.glob("downloads.json.tmp.*")))

    def test_ciphertext_tampering_preserves_original_file_and_partial(self):
        downloader, job = self.seed(partial=b"keep")
        self.assertTrue(downloader._persist())
        file = self.state / "downloads.json"
        payload = json.loads(file.read_text(encoding="utf-8"))
        payload["jobs"][0]["url"]["data"] = "not-valid-base64!"
        file.write_text(json.dumps(payload), encoding="utf-8")
        before = file.read_bytes()
        restored = self.make()
        self.assertTrue(restored.persistence_blocked)
        restored.shutdown()
        self.assertEqual(file.read_bytes(), before)
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"keep")

    @unittest.skipUnless(os.name == "nt", "Requires real Windows per-user DPAPI")
    def test_real_windows_dpapi_roundtrip_is_randomized_and_tamper_resistant(self):
        secret = "https://example.invalid/مستخدم/secret-password/video.mp4?key=synthetic"
        one, two = _protect_url(secret), _protect_url(secret)
        self.assertNotEqual(one["data"], two["data"])
        self.assertEqual(_unprotect_url(one), secret)
        self.assertEqual(_unprotect_url(two), secret)
        import base64
        damaged = bytearray(base64.b64decode(one["data"]))
        damaged[-1] ^= 1
        with self.assertRaises(_CredentialError):
            _unprotect_url({"scheme": one["scheme"], "data": base64.b64encode(damaged).decode("ascii")})

    def test_nonwindows_production_helper_refuses_plaintext_fallback(self):
        with patch("myplyr_downloads.os.name", "posix"):
            with self.assertRaises(_CredentialError):
                _dpapi(b"synthetic secret", True)

    def test_persisted_running_jobs_restore_paused_without_opening_network(self):
        downloader, job = self.seed(status="running", partial=b"abc", http={"video": {"total": 9, "etag": '"a"'}})
        job.done, job.total = 3, 9
        self.assertTrue(downloader._persist())
        other = self.root / "different-folder"
        other.mkdir()
        self.context["get_downloads_dir"] = lambda: str(other)
        restored = self.make()
        recovered = restored.jobs[job.id]
        self.assertEqual(recovered.status, "paused")
        self.assertEqual(recovered.done, 3)
        self.assertEqual(recovered.http["video"]["etag"], '"a"')
        self.assertEqual(recovered.directory, os.path.realpath(self.out))
        self.assertIsNone(recovered.thread)
        self.assertEqual(restored.requests, [])
        self.assertFalse(restored.has_active_workers())

    def test_atomic_persistence_failure_preserves_previous_metadata(self):
        downloader, job = self.seed()
        before = (self.state / "downloads.json").read_bytes()
        job.done = 99
        with patch("myplyr_downloads.os.replace", side_effect=OSError("disk full")):
            self.assertFalse(downloader._persist())
        self.assertEqual((self.state / "downloads.json").read_bytes(), before)
        self.assertFalse(list(self.state.glob("downloads.json.tmp.*")))
        self.assertTrue(downloader.persistence_error)

    def test_start_fails_without_starting_worker_when_metadata_cannot_be_saved(self):
        downloader = self.make()
        with patch("myplyr_downloads.os.replace", side_effect=OSError("disk full")):
            result = downloader.start(URL, "movie")
        self.assertIn("error", result)
        self.assertEqual(downloader.jobs, {})
        self.assertEqual(downloader.requests, [])

    def test_corrupted_metadata_does_not_start_workers_or_get_overwritten(self):
        file = self.state / "downloads.json"
        file.write_text('{"version":1,"jobs":[', encoding="utf-8")
        before = file.read_bytes()
        downloader = self.make()
        self.assertEqual(downloader.jobs, {})
        self.assertTrue(downloader.persistence_error)
        self.assertEqual(file.read_bytes(), before)
        self.assertEqual(downloader.requests, [])

    def test_unsafe_restored_names_and_ids_are_rejected(self):
        records = [{"id": "../bad", "url": URL, "name": "movie.mp4", "directory": str(self.out)},
                   {"id": "123", "url": URL, "name": "../outside.mp4", "directory": str(self.out)}]
        (self.state / "downloads.json").write_text(json.dumps({"version": 1, "jobs": records}), encoding="utf-8")
        self.assertEqual(self.make().jobs, {})

    def test_safe_windows_names_keep_unicode_and_reject_reserved_components(self):
        for name in ("CON", "CON .mp4", "nul.mp4", "AUX.webm", "LPT1.mp4", "COM².mp4"):
            self.assertTrue(_safe_name(name, URL).startswith("_"), name)
        for name in ('../a<>:"/\\|?*\x00.mp4', "a" * 500 + ".mp4", "...", "name. "):
            safe = _safe_name(name, URL)
            self.assertNotIn("/", safe)
            self.assertNotIn("\\", safe)
            self.assertNotIn("\x00", safe)
            self.assertLessEqual(len(safe.encode("utf-16-le")), 320)
            self.assertEqual(safe, safe.rstrip(" ."))
        self.assertEqual(_safe_name("فيلم عربي.mp4", URL), "فيلم عربي.mp4")

    def test_concurrent_jobs_reserve_unique_names_ids_and_existing_files(self):
        existing = self.out / "movie.mp4"
        existing.write_bytes(b"leave me")
        downloader = self.make()
        release = threading.Event()
        self.releases.append(release)
        def hold(job):
            release.wait(5)
            downloader._check_stop(job)
            path = downloader.path_of(job)
            Path(path).write_bytes(b"new movie")
            return path
        downloader._run_direct = hold
        with ThreadPoolExecutor(max_workers=8) as pool:
            results = list(pool.map(lambda _: downloader.start(URL, "movie.mp4"), range(12)))
        self.assertEqual(len({result["id"] for result in results}), 12)
        self.assertEqual(len({result["name"].casefold() for result in results}), 12)
        self.assertNotIn("movie.mp4", {result["name"] for result in results})
        release.set()
        for result in results:
            job = self.wait(downloader, result)
            self.assertEqual(job.status, "done")
        self.assertEqual(existing.read_bytes(), b"leave me")

    def test_direct_resume_validates_content_range_and_sends_if_range(self):
        downloader, job = self.seed(partial=b"abc", http={"video": {"total": 6, "etag": '"same"'}})
        downloader.responses = [Response(b"def", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6", "ETag": '"same"'})]
        self.resume(downloader, job)
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")
        self.assertEqual(downloader.requests[0][1]["Range"], "bytes=3-")
        self.assertEqual(downloader.requests[0][1]["If-Range"], '"same"')

    def test_ignored_range_on_later_retry_restarts_instead_of_appending(self):
        downloader = self.make()
        downloader.responses = [Response(headers={"Content-Length": "6"}, chunks=[b"abc", OSError("reset")]),
                                Response(b"abcdef")]
        job = self.wait(downloader, downloader.start(URL, "movie"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")
        self.assertNotIn("Range", downloader.requests[0][1])
        self.assertEqual(downloader.requests[1][1]["Range"], "bytes=3-")

    def test_first_attempt_200_with_stray_content_range_completes(self):
        # Cloudflare-fronted IPTV panels answer a plain GET with 200 *and* a Content-Range
        # header. On the first attempt (no Range sent) that is a normal full body, not an
        # ignored range; treating it as a restart looped until MAX_RETRIES and failed the job.
        downloader = self.make()
        downloader.responses = [Response(b"abcdef", 200,
                                          {"Content-Length": "6", "Content-Range": "bytes 0-5/6"})]
        job = self.wait(downloader, downloader.start(URL, "movie"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")
        self.assertNotIn("Range", downloader.requests[0][1])
        self.assertEqual(len(downloader.requests), 1)
        self.assertEqual(job.total, 6)

    def test_wrong_range_on_later_retry_forces_clean_request(self):
        downloader = self.make()
        downloader.responses = [Response(headers={"Content-Length": "6"}, chunks=[b"abc", OSError("reset")]),
                                Response(b"wrong", 206, {"Content-Length": "5", "Content-Range": "bytes 1-5/6"}),
                                Response(b"abcdef")]
        job = self.wait(downloader, downloader.start(URL, "movie"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")
        self.assertNotIn("Range", downloader.requests[2][1])

    def test_changed_etag_cannot_mix_old_and_new_objects(self):
        downloader, job = self.seed(partial=b"old", http={"video": {"total": 6, "etag": '"old"'}})
        downloader.responses = [Response(b"NEW", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6", "ETag": '"new"'}),
                                Response(b"allNEW", headers={"Content-Length": "6", "ETag": '"new"'})]
        self.resume(downloader, job)
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"allNEW")
        self.assertNotIn("Range", downloader.requests[1][1])

    def test_malformed_range_never_destroys_good_partial_or_marks_done(self):
        downloader, job = self.seed(partial=b"abc")
        downloader.responses = [Response(b"def", 206, {"Content-Length": "99", "Content-Range": "bytes 3-5/6"})
                                for _ in range(downloader.MAX_RETRIES)]
        self.resume(downloader, job)
        self.assertEqual(job.status, "error")
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"abc")
        self.assertFalse(Path(downloader.final_path(job)).exists())

    def test_416_does_not_falsely_complete_or_keep_stale_range(self):
        downloader, job = self.seed(partial=b"old")
        downloader.responses = [urllib.error.HTTPError(URL, 416, "range", {}, None), Response(b"fresh")]
        self.resume(downloader, job)
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"fresh")
        self.assertNotIn("Range", downloader.requests[1][1])

    def test_last_missing_byte_is_downloaded_before_completion(self):
        downloader = self.make()
        downloader.responses = [Response(b"a" * 999, headers={"Content-Length": "1000"}),
                                Response(b"z", 206, {"Content-Length": "1", "Content-Range": "bytes 999-999/1000"})]
        job = self.wait(downloader, downloader.start(URL, "exact"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"a" * 999 + b"z")
        self.assertEqual(len(downloader.requests), 2)

    def test_html_and_oversized_body_never_become_completed_media(self):
        for response in (Response(b"<html>no</html>", headers={"Content-Type": "text/html"}),
                         Response(b"toolong", headers={"Content-Length": "3"})):
            downloader = self.make()
            downloader.MAX_RETRIES = 1
            downloader.responses = [response]
            job = self.wait(downloader, downloader.start(URL, "bad"))
            self.assertEqual(job.status, "error")
            self.assertFalse(Path(downloader.final_path(job)).exists())
            downloader.action(job.id, "cancel")

    def test_pause_prevents_overlapping_resume_and_can_continue_after_drain(self):
        downloader = self.make()
        response = BlockingResponse()
        self.releases.append(response.release)
        downloader.responses = [response]
        result = downloader.start(URL, "pause")
        self.assertTrue(response.entered.wait(3))
        job = downloader.jobs[result["id"]]
        paused = downloader.action(job.id, "pause")
        self.assertTrue(paused.get("pending"))
        self.assertTrue(downloader.has_active_workers())
        self.assertIn("error", downloader.action(job.id, "resume"))
        self.assertEqual(len(downloader.requests), 1)
        response.release.set()
        job.thread.join(3)
        self.assertEqual(job.status, "paused")
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"abc")
        downloader.responses = [Response(b"def", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6", "ETag": '"same"'})]
        self.resume(downloader, job)
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")
        self.assertFalse(downloader.has_active_workers())

    def test_cancel_waits_for_writer_then_removes_only_owned_intermediates(self):
        downloader = self.make()
        response = BlockingResponse()
        self.releases.append(response.release)
        downloader.responses = [response]
        result = downloader.start(URL, "cancel")
        self.assertTrue(response.entered.wait(3))
        job = downloader.jobs[result["id"]]
        unrelated = self.out / (".myplyr-" + job.id + "0.part")
        unrelated.write_bytes(b"other job")
        cancelled = downloader.action(job.id, "cancel")
        self.assertTrue(cancelled.get("pending"))
        self.assertTrue(Path(downloader.path_of(job)).exists())
        self.assertIn("error", downloader.action(job.id, "resume"))
        response.release.set()
        job.thread.join(3)
        self.assertNotIn(job.id, downloader.jobs)
        self.assertFalse(Path(downloader.path_of(job)).exists())
        self.assertFalse(Path(downloader.final_path(job)).exists())
        self.assertEqual(unrelated.read_bytes(), b"other job")
        self.assertEqual(json.loads((self.state / "downloads.json").read_text(encoding="utf-8"))["jobs"], [])

    def test_protected_paths_is_reentrant_and_includes_error_parts_and_ytdlp_state(self):
        downloader, job = self.seed(engine="ytdlp")
        job.status = "error"
        part = self.out / (downloader._prefix(job) + "f137.mp4.part")
        state = self.out / (downloader._prefix(job) + "f137.mp4.ytdl")
        part.write_bytes(b"video")
        state.write_text("{}", encoding="utf-8")
        with downloader._lock:
            protected = downloader.protected_paths()
        self.assertIn(str(part), protected)
        self.assertIn(str(state), protected)
        self.assertIn(downloader.final_path(job), protected)

    def test_ytdlp_pause_preserves_parts_and_restart_reuses_exact_output_template(self):
        downloader = self.make()
        process = BlockingProcess()
        self.releases.append(process.release)
        templates = []
        def first(command, **_kwargs):
            template = command[command.index("-o") + 1]
            templates.append(template)
            Path(template.replace("%(ext)s", "mp4.part")).write_bytes(b"abc")
            Path(template.replace("%(ext)s", "mp4.ytdl")).write_text("{}", encoding="utf-8")
            return process
        with patch("myplyr_downloads.subprocess.Popen", side_effect=first):
            result = downloader.start(URL, "yt", height=720)
            self.assertTrue(process.entered.wait(3))
            job = downloader.jobs[result["id"]]
            self.assertEqual(downloader.action(job.id, "pause"), {"ok": True})
            job.thread.join(3)
        self.assertEqual(job.status, "paused")
        self.assertEqual(Path(templates[0].replace("%(ext)s", "mp4.part")).read_bytes(), b"abc")
        restored = self.make()
        recovered = restored.jobs[job.id]
        commands = []
        def second(command, **_kwargs):
            commands.append(command)
            template = command[command.index("-o") + 1]
            self.assertEqual(template, templates[0])
            part = Path(template.replace("%(ext)s", "mp4.part"))
            self.assertEqual(part.read_bytes(), b"abc")
            part.write_bytes(part.read_bytes() + b"def")
            final = Path(template.replace("%(ext)s", "mp4"))
            part.rename(final)
            return Process("__MYPLYR_FILE__" + json.dumps(str(final)) + "\n")
        with patch("myplyr_downloads.subprocess.Popen", side_effect=second):
            self.resume(restored, recovered)
        self.assertIn("--continue", commands[0])
        self.assertIn("--part", commands[0])
        self.assertNotIn("--no-part", commands[0])
        self.assertEqual(recovered.status, "done")
        self.assertEqual(Path(restored.final_path(recovered)).read_bytes(), b"abcdef")
        self.assertFalse(restored.work_paths(recovered))

    def test_ytdlp_never_promotes_format_fragment_without_after_move_result(self):
        downloader = self.make()
        def fake(command, **_kwargs):
            template = command[command.index("-o") + 1]
            Path(template.replace("%(ext)s", "f137.mp4")).write_bytes(b"video only")
            Path(template.replace("%(ext)s", "mp4.part")).write_bytes(b"partial")
            return Process("")
        with patch("myplyr_downloads.subprocess.Popen", side_effect=fake):
            job = self.wait(downloader, downloader.start(URL, "yt", height=1080))
        self.assertEqual(job.status, "error")
        self.assertFalse(Path(downloader.final_path(job)).exists())
        self.assertEqual(len(downloader.work_paths(job)), 2)

    def test_incomplete_read_exception_retries_from_last_written_byte(self):
        downloader = self.make()
        downloader.responses = [Response(headers={"Content-Length": "6"}, chunks=[b"abc", http.client.IncompleteRead(b"", 3)]),
                                Response(b"def", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6"})]
        job = self.wait(downloader, downloader.start(URL, "incomplete"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"abcdef")

    def test_fresh_restart_resumes_again_after_another_disconnect(self):
        downloader, job = self.seed(partial=b"old", http={"video": {"total": 6, "etag": '"old"'}})
        downloader.responses = [Response(b"NEW", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6", "ETag": '"new"'}),
                                Response(headers={"Content-Length": "6", "ETag": '"new"'}, chunks=[b"123", OSError("reset")]),
                                Response(b"456", 206, {"Content-Length": "3", "Content-Range": "bytes 3-5/6", "ETag": '"new"'})]
        self.resume(downloader, job)
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"123456")
        self.assertNotIn("Range", downloader.requests[1][1])
        self.assertEqual(downloader.requests[2][1]["Range"], "bytes=3-")

    def test_active_guard_includes_finished_worker_still_running_state_callback(self):
        entered, release = threading.Event(), threading.Event()
        self.releases.append(release)
        def callback(_name):
            entered.set()
            release.wait(5)
        self.context["notify_done"] = callback
        downloader = self.make()
        downloader.responses = [Response(b"media")]
        result = downloader.start(URL, "callback")
        self.assertTrue(entered.wait(3))
        job = downloader.jobs[result["id"]]
        self.assertTrue(job._worker_done.is_set())
        self.assertEqual(job.status, "done")
        self.assertTrue(downloader.has_active_workers())
        release.set()
        job.thread.join(3)
        self.assertFalse(downloader.has_active_workers())

    def test_direct_audio_retry_validates_range_before_merge(self):
        self.context["FFMPEG"] = "fake-ffmpeg"
        downloader = self.make()
        downloader.responses = [Response(b"VIDEO"),
                                Response(headers={"Content-Length": "5"}, chunks=[b"A", OSError("reset")]),
                                Response(b"AUDIO")]
        def merge(command, **_kwargs):
            inputs = [command[i + 1] for i, value in enumerate(command) if value == "-i"]
            self.assertEqual([Path(path).read_bytes() for path in inputs], [b"VIDEO", b"AUDIO"])
            Path(command[-1]).write_bytes(b"MERGED")
            return Process()
        with patch("myplyr_downloads.subprocess.Popen", side_effect=merge):
            job = self.wait(downloader, downloader.start(URL, "audio", audio_url=URL + ".audio"))
        self.assertEqual(job.status, "done")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"MERGED")
        self.assertEqual(downloader.requests[2][1]["Range"], "bytes=1-")
        self.assertFalse(downloader.work_paths(job))

    def test_merge_failure_retains_both_sources_for_resume(self):
        self.context["FFMPEG"] = "fake-ffmpeg"
        downloader = self.make()
        downloader.responses = [Response(b"VIDEO"), Response(b"AUDIO")]
        with patch("myplyr_downloads.subprocess.Popen", return_value=Process(rc=1)):
            job = self.wait(downloader, downloader.start(URL, "bad-merge", audio_url=URL + ".audio"))
        self.assertEqual(job.status, "error")
        self.assertEqual(Path(downloader.path_of(job)).read_bytes(), b"VIDEO")
        self.assertEqual(Path(downloader._audio_path(job)).read_bytes(), b"AUDIO")
        self.assertFalse(Path(downloader.final_path(job)).exists())

    def test_ytdlp_preserves_actual_final_container_extension(self):
        downloader = self.make()
        def fake(command, **_kwargs):
            path = Path(command[command.index("-o") + 1].replace("%(ext)s", "webm"))
            path.write_bytes(b"webm-data")
            return Process("__MYPLYR_FILE__" + json.dumps(str(path)) + "\n")
        with patch("myplyr_downloads.subprocess.Popen", side_effect=fake):
            job = self.wait(downloader, downloader.start(URL, "container.mp4", height=720))
        self.assertEqual(job.status, "done")
        self.assertEqual(job.name, "container.webm")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"webm-data")

    def test_completed_output_cannot_be_deleted_with_cancel_action(self):
        downloader = self.make()
        downloader.responses = [Response(b"completed")]
        job = self.wait(downloader, downloader.start(URL, "done"))
        self.assertEqual(job.status, "done")
        self.assertIn("error", downloader.action(job.id, "cancel"))
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"completed")
        restored = self.make()
        self.assertEqual(restored.jobs[job.id].status, "done")

    def test_final_name_conflict_created_mid_download_is_never_overwritten(self):
        downloader = self.make()
        def direct(job):
            Path(downloader.final_path(job)).write_bytes(b"external file")
            partial = Path(downloader.path_of(job))
            partial.write_bytes(b"download")
            return str(partial)
        downloader._run_direct = direct
        job = self.wait(downloader, downloader.start(URL, "race.mp4"))
        self.assertEqual(job.status, "done")
        self.assertEqual((self.out / "race.mp4").read_bytes(), b"external file")
        self.assertEqual(job.name, "race (2).mp4")
        self.assertEqual(Path(downloader.final_path(job)).read_bytes(), b"download")


if __name__ == "__main__":
    unittest.main()
