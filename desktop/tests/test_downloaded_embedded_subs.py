"""End-to-end tests for embedded and sidecar subtitles on downloaded PC media."""
import ast
import http.client
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import types
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from myplyr_downloads import create_downloader  # noqa: E402


def _ffmpeg_path() -> str:
    bundled = ROOT / "ffmpeg.exe"
    if bundled.is_file():
        return str(bundled)
    return shutil.which("ffmpeg") or ""


class _FakeDownloadResponse:
    def __init__(self, body: bytes):
        self.status = 200
        self.headers = {"Content-Length": str(len(body)), "Content-Type": "video/mp4"}
        self._chunks = [body, b""]

    def read(self, _size=-1):
        return self._chunks.pop(0) if self._chunks else b""

    def close(self):
        pass


class _FakeJob:
    def __init__(self, jid, url, name, audio_url="", height=0, series="", ep=""):
        self.id, self.url, self.name = jid, url, name
        self.audio_url, self.height, self.series, self.ep = audio_url, height, series, ep
        self.engine, self.proc, self.thread = "direct", None, None
        self.status, self.done, self.total, self.speed, self.error = "running", 0, 0, "", ""

    def filename(self):
        return self.name

    def to_dict(self):
        return {
            "id": self.id,
            "name": self.name,
            "status": self.status,
            "done": self.done,
            "total": self.total,
            "pct": round(self.done / self.total * 100, 1) if self.total else 0,
            "error": self.error,
            "height": self.height,
            "speed": self.speed,
            "series": self.series,
            "ep": self.ep,
            "file": self.filename() if self.status == "done" else "",
        }


class _FakeDownloaderBase:
    def __init__(self):
        self.jobs = {}
        self._lock = threading.Lock()
        self.responses = []

    def _open_stream(self, url, headers, timeout=30):
        if not self.responses:
            raise OSError("exhausted")
        return self.responses.pop(0)


class _FakeProcess:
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


class DownloadedEmbeddedSubsTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ffmpeg = _ffmpeg_path()
        if not cls.ffmpeg:
            raise unittest.SkipTest("ffmpeg executable not found for media fixture synthesis")
        cls.temp = tempfile.TemporaryDirectory(prefix="myplyr-dl-subs-")
        cls.previous_state = os.environ.get("MYPLYR_STATE_DIR")
        os.environ["MYPLYR_STATE_DIR"] = cls.temp.name
        previous_hook, previous_thread_hook = sys.excepthook, threading.excepthook
        spec = importlib.util.spec_from_file_location("_myplyr_dl_subs_app", ROOT / "app.py")
        cls.app = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.app)
        sys.excepthook, threading.excepthook = previous_hook, previous_thread_hook
        cls.app.FFMPEG = cls.ffmpeg
        cls.server = cls.app.QuietThreadingHTTPServer(("127.0.0.1", 0), cls.app.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

        cls.dl_dir = Path(cls.app.get_downloads_dir())
        cls.dl_dir.mkdir(parents=True, exist_ok=True)
        synth_mkv = Path(cls.temp.name) / "synth_ep.mkv"
        cls.en_srt = Path(cls.temp.name) / "eng.srt"
        cls.ar_srt = Path(cls.temp.name) / "ara.srt"
        cls.en_srt.write_text("1\n00:00:00,000 --> 00:00:01,500\nHello world\n", encoding="utf-8")
        cls.ar_srt.write_text("1\n00:00:00,000 --> 00:00:01,500\nمرحباً بالجميع\n", encoding="utf-8")

        cmd = [
            cls.ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "color=c=black:s=320x180:d=2",
            "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo:d=2",
            "-i", str(cls.en_srt),
            "-i", str(cls.ar_srt),
            "-map", "0:v:0", "-map", "1:a:0", "-map", "2:0", "-map", "3:0",
            "-c:v", "libx264", "-t", "2",
            "-c:a", "aac", "-shortest",
            "-c:s", "srt",
            "-metadata:s:s:0", "language=eng", "-metadata:s:s:0", "title=English",
            "-metadata:s:s:1", "language=ara", "-metadata:s:s:1", "title=Arabic",
            str(synth_mkv),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=60)
        if res.returncode != 0 or not synth_mkv.is_file():
            raise RuntimeError(f"Failed to synthesize MKV fixture: {res.stderr}")

        mkv_bytes = synth_mkv.read_bytes()
        with patch.object(cls.app.downloader, "_open_stream", return_value=_FakeDownloadResponse(mkv_bytes)), \
             patch.object(cls.app, "notify_done"):
            dl_res = cls.app.downloader.start(
                "https://cdn.invalid/show_s01e01.mkv",
                "Episode_S01E01.mkv",
                series="TestShow",
                ep="1",
            )
            cls.job_id = dl_res["id"]
            cls.app.downloader.jobs[cls.job_id].thread.join(timeout=10)
        cls.mkv_path = Path(cls.app.downloader.final_path(cls.app.downloader.jobs[cls.job_id]))

    @classmethod
    def tearDownClass(cls):
        try:
            with cls.app._remux_procs_lock:
                for ent in list(cls.app.REMUX_HLS_PROCS.values()):
                    pr = ent.get("proc")
                    if pr and pr.poll() is None:
                        pr.kill()
                        pr.wait(timeout=3)
                    if ent.get("log"):
                        try:
                            ent["log"].close()
                        except Exception:
                            pass
                cls.app.REMUX_HLS_PROCS.clear()
        except Exception:
            pass
        try:
            cls.app.LAN_SYNC_HOST.stop()
        except Exception:
            pass
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=3)
        cls.app.downloader.shutdown()
        cls.app.STREMIO_TORRENT.shutdown()
        for handler in list(cls.app.logger.handlers):
            handler.close()
            cls.app.logger.removeHandler(handler)
        if cls.previous_state is None:
            os.environ.pop("MYPLYR_STATE_DIR", None)
        else:
            os.environ["MYPLYR_STATE_DIR"] = cls.previous_state
        cls.temp.cleanup()

    def post_json(self, path, body):
        client = http.client.HTTPConnection("127.0.0.1", self.server.server_address[1], timeout=30)
        headers = {"Content-Type": "application/json", "X-MyPlyr-Token": self.app.API_TOKEN}
        client.request("POST", path, body=json.dumps(body).encode("utf-8"), headers=headers)
        resp = client.getresponse()
        data = resp.read()
        client.close()
        return resp.status, json.loads(data.decode("utf-8"))

    def test_resolve_local_media_ref_guards_traversal_and_resolves_jobs(self):
        resolved = self.app._resolve_local_media_ref(f"/file?job={self.job_id}")
        self.assertEqual(resolved, os.path.abspath(str(self.mkv_path)))

        resolved_by_name = self.app._resolve_local_media_ref(f"/file?name={self.mkv_path.name}")
        self.assertEqual(resolved_by_name, os.path.abspath(str(self.mkv_path)))

        resolved_loopback = self.app._resolve_local_media_ref(f"http://127.0.0.1:8080/file?job={self.job_id}")
        self.assertEqual(resolved_loopback, os.path.abspath(str(self.mkv_path)))

        self.assertIsNone(self.app._resolve_local_media_ref("/file?job=bad-id"))
        self.assertIsNone(self.app._resolve_local_media_ref("/file?name=../app.py"))
        self.assertIsNone(self.app._resolve_local_media_ref("/episode?key=../../../etc/passwd"))

    def test_stream_info_and_subs_extract_for_downloaded_mkv_and_sidecar(self):
        ref = f"/file?job={self.job_id}"
        with patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
            st, info = self.post_json("/api/stream_info", {"url": ref})
        self.assertEqual(st, 200)
        self.assertTrue(info["ok"], info)
        self.assertEqual(len(info["subs"]), 2)
        ar_track = next((s for s in info["subs"] if s.get("lang") == "ara"), None)
        self.assertIsNotNone(ar_track)
        self.assertEqual(ar_track.get("title"), "Arabic")
        self.assertFalse(ar_track.get("bitmap"))

        with patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
            st2, ext_res = self.post_json("/api/subs_extract", {"url": ref, "index": ar_track["index"]})
        self.assertEqual(st2, 200)
        self.assertTrue(ext_res["ok"], ext_res)
        self.assertFalse(ext_res.get("pending", False))
        self.assertIn("WEBVTT", ext_res["vtt"])
        self.assertIn("مرحباً بالجميع", ext_res["vtt"])

        # Sidecar SRT next to downloaded file is detected and extracted at index -3
        sidecar_srt = self.mkv_path.with_suffix(".srt")
        try:
            sidecar_srt.write_text("1\n00:00:00,000 --> 00:00:01,500\nترجمة مرفقة خارجية\n", encoding="utf-8")
            self.app._PROBE_CACHE.clear()
            with patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
                st_sc, info_sc = self.post_json("/api/stream_info", {"url": ref})
                self.assertEqual(st_sc, 200)
                self.assertEqual(info_sc.get("sidecar"), sidecar_srt.name)
                st_sx, sx_res = self.post_json("/api/subs_extract", {"url": ref, "index": -3})
                self.assertEqual(st_sx, 200)
                self.assertTrue(sx_res["ok"], sx_res)
                self.assertIn("ترجمة مرفقة خارجية", sx_res["vtt"])
        finally:
            if sidecar_srt.exists():
                sidecar_srt.unlink()
            self.app._PROBE_CACHE.clear()

    def test_media_probe_and_remote_hls_and_sub_merge_work_for_downloaded_job(self):
        ref = f"/file?job={self.job_id}"
        st_mp, mp_res = self.post_json("/api/media_probe", {"url": ref})
        self.assertEqual(st_mp, 200)
        self.assertTrue(mp_res["ok"], mp_res)
        self.assertEqual(mp_res["scheme"], "file")
        self.assertEqual(mp_res["size"], self.mkv_path.stat().st_size)

        with patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
            hls_res = self.app.start_remote_hls(ref)
        self.assertIn("playlist", hls_res, hls_res)
        key = hls_res["key"]
        subs_vtt = Path(self.app._remotehls_dir()) / key / "subs.vtt"
        deadline = time.time() + 15
        while time.time() < deadline and not (subs_vtt.is_file() and "مرحباً بالجميع" in subs_vtt.read_text(encoding="utf-8", errors="replace")):
            time.sleep(0.2)
        self.assertTrue(subs_vtt.is_file())
        self.assertIn("مرحباً بالجميع", subs_vtt.read_text(encoding="utf-8", errors="replace"))

        # sub_merge accepts /file?job=... and preserves existing MKV subtitle tracks alongside new Arabic track
        st_mg, mg_res = self.post_json(
            "/api/sub_merge",
            {"url": ref, "vtt": "WEBVTT\n\n00:00:00.000 --> 00:00:01.000\nترجمة مدمجة جديدة\n"},
        )
        self.assertEqual(st_mg, 200)
        self.assertTrue(mg_res["ok"], mg_res)
        merged_file = Path(mg_res["out_path"])
        try:
            self.assertTrue(merged_file.is_file())
            self.app._PROBE_CACHE.clear()
            with patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
                merged_probe = self.app._ffmpeg_probe(str(merged_file))
            self.assertTrue(merged_probe["ok"])
            self.assertGreaterEqual(len(merged_probe["subs"]), 2)
        finally:
            if merged_file.exists():
                merged_file.unlink()
            srt_side = self.mkv_path.with_suffix(".srt")
            if srt_side.exists():
                srt_side.unlink()

    def test_start_episode_download_preserves_embedded_subtitle_in_play_mp4(self):
        mkv_bytes = self.mkv_path.read_bytes()
        total_len = len(mkv_bytes)

        class _RangeReader:
            def __init__(self, data):
                self.data = data
                self.headers = {
                    "Content-Length": str(len(data)),
                    "Content-Range": f"bytes 0-{max(0, len(data) - 1)}/{total_len}",
                }

            def read(self):
                return self.data

            def __enter__(self):
                return self

            def __exit__(self, *_a):
                return False

        def fake_urlopen(req, timeout=25):
            rng = req.get_header("Range") or ""
            if rng == "bytes=0-0":
                return _RangeReader(mkv_bytes[:1])
            if rng.startswith("bytes="):
                spec = rng.split("=", 1)[1]
                start_s, end_s = spec.split("-", 1)
                a = int(start_s)
                b = int(end_s) if end_s else total_len - 1
                return _RangeReader(mkv_bytes[a:b + 1])
            return _RangeReader(mkv_bytes)

        test_url = f"https://cdn.invalid/ep_preserve_{time.time_ns()}.mkv"
        with patch.object(self.app.urllib.request, "urlopen", side_effect=fake_urlopen), \
             patch.object(self.app, "find_ffmpeg", return_value=self.ffmpeg):
            ent = self.app.start_episode_download(test_url, threads=2)
            ent["t"].join(timeout=30)
            self.assertEqual(ent.get("phase"), "ready", ent)
            play_path = ent.get("play_path")
            self.assertTrue(play_path and os.path.isfile(play_path), ent)
            self.app._PROBE_CACHE.clear()
            probe = self.app._ffmpeg_probe(f"/episode?key={ent['key']}")
            self.assertTrue(probe["ok"], probe)
            self.assertGreaterEqual(len(probe["subs"]), 1)
            ext_sub = self.app.extract_subtitle(f"/episode?key={ent['key']}", probe["subs"][-1]["index"])
            self.assertTrue(ext_sub["ok"], ext_sub)
            self.assertIn("مرحباً بالجميع", ext_sub["vtt"])
            if os.path.isfile(play_path):
                os.remove(play_path)

    def test_myplyr_downloads_preserves_subs_on_direct_merge_and_embeds_on_ytdlp(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            state_dir = root / "state"
            out_dir = root / "dl"
            state_dir.mkdir()
            out_dir.mkdir()
            fake_ff = root / "ffmpeg.exe"
            fake_ff.write_bytes(b"exe")
            ctx = {
                "APP_DIR": str(state_dir),
                "get_downloads_dir": lambda: str(out_dir),
                "unwrap_local_url": lambda v: v,
                "ytdlp_command": lambda: ["fake-yt-dlp"],
                "FFMPEG": str(fake_ff),
            }
            dl = create_downloader(_FakeDownloaderBase, _FakeJob, ctx)

            # 1) Direct video+audio merge passes -map 0:s? first and falls back cleanly if needed
            dl.responses = [_FakeDownloadResponse(b"VID"), _FakeDownloadResponse(b"AUD")]
            seen_cmds = []

            def fake_popen(cmd, **_kw):
                seen_cmds.append(list(cmd))
                if len(seen_cmds) == 1:
                    return _FakeProcess(rc=1)
                Path(cmd[-1]).write_bytes(b"MERGED_OK")
                return _FakeProcess(rc=0)

            with patch("myplyr_downloads.subprocess.Popen", side_effect=fake_popen):
                res = dl.start("https://cdn.invalid/v.mkv", "ep1.mkv", audio_url="https://cdn.invalid/a.m4a", series="S", ep="1")
                dl.jobs[res["id"]].thread.join(5)
            self.assertEqual(dl.jobs[res["id"]].status, "done")
            self.assertIn("0:s?", seen_cmds[0])
            self.assertNotIn("0:s?", seen_cmds[1])
            self.assertEqual(dl.listing()[0]["series"], "S")
            self.assertEqual(dl.listing()[0]["ep"], "1")

            # 2) yt-dlp download passes --embed-subs and retries without it if yt-dlp fails
            yt_cmds = []

            def fake_yt(cmd, **_kw):
                yt_cmds.append(list(cmd))
                if len(yt_cmds) == 1:
                    return _FakeProcess(rc=1)
                out_tpl = cmd[cmd.index("-o") + 1]
                final = Path(out_tpl.replace("%(ext)s", "mp4"))
                final.write_bytes(b"YT_MP4")
                return _FakeProcess("__MYPLYR_FILE__" + json.dumps(str(final)) + "\n", rc=0)

            with patch("myplyr_downloads.subprocess.Popen", side_effect=fake_yt):
                res2 = dl.start("https://example.invalid/watch?v=1", "yt_ep", height=720)
                dl.jobs[res2["id"]].thread.join(5)
            self.assertEqual(dl.jobs[res2["id"]].status, "done")
            self.assertIn("--embed-subs", yt_cmds[0])
            self.assertNotIn("--embed-subs", yt_cmds[1])

    def test_page_js_syntax_and_local_probe_and_embedded_mode(self):
        node = shutil.which("node")
        self.assertIsNotNone(node)
        parsed = ast.parse((ROOT / "app.py").read_text(encoding="utf-8"))
        page_html = ast.literal_eval(
            next(
                n.value
                for n in parsed.body
                if isinstance(n, ast.Assign)
                and any(isinstance(t, ast.Name) and t.id == "PAGE" for t in n.targets)
            )
        )
        script_body = page_html.split("<script>")[1].split("</script>")[0]

        with tempfile.NamedTemporaryFile("w", suffix=".js", encoding="utf-8", delete=False) as tf:
            tf.write(script_body)
            js_path = tf.name
        try:
            chk = subprocess.run([node, "--check", js_path], capture_output=True, text=True, timeout=10)
            self.assertEqual(chk.returncode, 0, chk.stderr)
        finally:
            os.remove(js_path)

        chk_sub = subprocess.run([node, "--check", str(ROOT / "assets" / "stremio_subtitles.js")],
                                 capture_output=True, text=True, timeout=10)
        self.assertEqual(chk_sub.returncode, 0, chk_sub.stderr)

        # Verify mediaUrlForProbe() and applyVttText(..., 'embedded') behavior in Node VM
        fn_probe = script_body[script_body.index("function mediaUrlForProbe(){"):script_body.index("async function ensureStreamInfo(")]
        fn_apply = script_body[script_body.index("function applyVttText("):script_body.index("function nudgeSubs(")]
        vm_js = f"""
const assert = require('assert');
global.window = global;
global.location = {{ origin: 'http://127.0.0.1:9999' }};
global.current = {{ src: '/file?job=123' }};
let elems = {{ vid: {{ currentTime: 0, duration: 100, paused: true, ended: false }}, subOverlay: {{ style: {{}}, textContent: '' }}, subsMenu: {{ style: {{}} }}, ccDot: {{ style: {{}} }} }};
global.$ = (id) => elems[id] || null;
global.curVttText = '';
global.curVttLabel = '';
global.subsOffByUser = false;
global.subCues = [];
global._lastSubText = '';
global.parseVttCues = () => [{{ s: 0, e: 2, t: 'hi' }}];
global.attachVidHooks = () => true;
global.applyBarPref = () => {{}};
global.overlayStyle = () => {{}};
global.renderSubs = () => {{}};
global.startSubFrameLoop = () => {{}};
global.toast = () => {{}};
global.fmtTime = (x) => String(x);
window._stremioSubState = {{ activeSubMode: 'embedded', activeSubTrackIndex: 2, activeStremioSubUrl: '', activeSubLabel: '' }};
{fn_probe}
assert.strictEqual(mediaUrlForProbe(), '/file?job=123');
global.current = {{ src: '/episode?key=abcdef012345' }};
assert.strictEqual(mediaUrlForProbe(), '/episode?key=abcdef012345');
{fn_apply}
applyVttText('WEBVTT\\n\\n00:00:00.000 --> 00:00:02.000\\nhi', 'العربية (مدمجة #1)', false, 'embedded');
assert.strictEqual(window._stremioSubState.activeSubMode, 'embedded');
assert.strictEqual(window._stremioSubState.activeSubTrackIndex, 2);
console.log('JS_OK');
"""
        vm_res = subprocess.run([node, "-e", vm_js], capture_output=True, text=True, timeout=10)
        self.assertEqual(vm_res.returncode, 0, vm_res.stderr)
        self.assertIn("JS_OK", vm_res.stdout)


if __name__ == "__main__":
    unittest.main()
