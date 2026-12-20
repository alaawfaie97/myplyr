import ast
import http.client
import http.server
import importlib.util
import json
import math
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import threading
import unittest
import wave


ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))
FFMPEG = str(ROOT / "ffmpeg.exe")


def _find_beeps_in_wav(wav_path: str) -> list:
    with wave.open(wav_path, "rb") as w:
        nch = w.getnchannels()
        sr = w.getframerate()
        raw = w.readframes(w.getnframes())
    samples = struct.unpack(f"<{len(raw) // 2}h", raw)[::nch]
    beeps = []
    in_beep = False
    win = int(sr * 0.005)
    step = max(1, win // 5)
    for i in range(0, len(samples) - win, step):
        peak = max(abs(x) for x in samples[i:i + win])
        if peak > 3000 and not in_beep:
            for j in range(max(0, i - win), min(len(samples), i + win)):
                if abs(samples[j]) > 2000:
                    beeps.append(j / float(sr))
                    break
            in_beep = True
        elif peak < 500 and in_beep:
            in_beep = False
    return beeps


def _parse_vtt_starts(vtt_text: str) -> list:
    out = []
    for m in re.finditer(r"(\d{2}):(\d{2}):(\d{2})[.,](\d{1,3})\s*-->", vtt_text):
        out.append(int(m.group(1)) * 3600 + int(m.group(2)) * 60 + int(m.group(3)) + float("0." + m.group(4)))
    if not out:
        for m in re.finditer(r"(\d{2}):(\d{2})[.,](\d{1,3})\s*-->", vtt_text):
            out.append(int(m.group(1)) * 60 + int(m.group(2)) + float("0." + m.group(3)))
    return out


def _make_synthetic_mkv(
    tmpdir: str,
    name: str,
    vcodec: str = "libx264",
    bframes: int = 2,
    acodec: str = "ac3",
    input_offset: float = 0.0,
    with_subs: bool = True,
) -> str:
    sr = 48000
    dur = 16.0
    beep_times = [2.0, 5.0, 9.5, 10.5, 12.5, 14.5]
    wav_path = os.path.join(tmpdir, f"{name}.wav")
    n = int(sr * dur)
    buf = bytearray(n * 2)
    for bt in beep_times:
        i0 = int(bt * sr)
        i1 = min(n, int((bt + 0.15) * sr))
        for i in range(i0, i1):
            val = int(16000 * math.sin(2.0 * math.pi * 1000.0 * (i - i0) / sr))
            struct.pack_into("<h", buf, i * 2, val)
    with wave.open(wav_path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes(bytes(buf))

    srt_path = os.path.join(tmpdir, f"{name}.srt")
    if with_subs:
        with open(srt_path, "w", encoding="utf-8") as f:
            for idx, bt in enumerate(beep_times, 1):
                t0 = bt + input_offset
                t1 = t0 + 0.8

                def _fmt(t):
                    h = int(t // 3600)
                    m = int((t % 3600) // 60)
                    s = int(t % 60)
                    ms = int(round((t - int(t)) * 1000))
                    return f"{h:02d}:{m:02d}:{s:02d},{ms:03d}"

                f.write(f"{idx}\n{_fmt(t0)} --> {_fmt(t1)}\nBEEP {bt:.1f}\n\n")

    mkv = os.path.join(tmpdir, f"{name}.mkv")
    cmd = [FFMPEG, "-y", "-loglevel", "error"]
    if input_offset > 0:
        cmd += ["-itsoffset", str(input_offset)]
    cmd += ["-f", "lavfi", "-i", f"testsrc2=size=160x90:rate=24000/1001:duration={dur}"]
    if input_offset > 0:
        cmd += ["-itsoffset", str(input_offset)]
    cmd += ["-i", wav_path]
    if with_subs:
        cmd += ["-i", srt_path, "-map", "0:v:0", "-map", "1:a:0", "-map", "2:s:0"]
    else:
        cmd += ["-map", "0:v:0", "-map", "1:a:0"]

    if vcodec == "libx265":
        cmd += [
            "-c:v", "libx265", "-preset", "ultrafast",
            "-x265-params", f"keyint=96:min-keyint=96:scenecut=0:bframes={bframes}:log-level=error",
        ]
    else:
        cmd += [
            "-c:v", "libx264", "-preset", "ultrafast",
            "-g", "96", "-keyint_min", "96", "-sc_threshold", "0", "-bf", str(bframes),
        ]
    cmd += ["-c:a", acodec, "-b:a", "192k"]
    if with_subs:
        cmd += ["-c:s", "subrip"]
    cmd.append(mkv)
    subprocess.run(cmd, check=True)
    return mkv


class _QuietStaticHandler(http.server.SimpleHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def _serve_range(self, head_only: bool = False):
        path = self.translate_path(self.path)
        if not os.path.isfile(path):
            self.send_error(404)
            return
        size = os.path.getsize(path)
        rng = self.headers.get("Range")
        if rng and rng.startswith("bytes="):
            spec = rng[6:].split(",")[0].strip()
            s_part, _, e_part = spec.partition("-")
            if s_part:
                start = int(s_part)
                end = int(e_part) if e_part else size - 1
            else:
                suffix = int(e_part)
                start = max(0, size - suffix)
                end = size - 1
            if start >= size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.end_headers()
                return
            end = min(end, size - 1)
            length = end - start + 1
            self.send_response(206)
            self.send_header("Content-Type", "video/x-matroska")
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
            self.send_header("Content-Length", str(length))
            self.end_headers()
            if not head_only:
                try:
                    with open(path, "rb") as f:
                        f.seek(start)
                        rem = length
                        while rem > 0:
                            chunk = f.read(min(65536, rem))
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                            rem -= len(chunk)
                except (ConnectionResetError, BrokenPipeError, ConnectionAbortedError):
                    pass
            return
        self.send_response(200)
        self.send_header("Content-Type", "video/x-matroska")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(size))
        self.end_headers()
        if not head_only:
            try:
                with open(path, "rb") as f:
                    shutil.copyfileobj(f, self.wfile)
            except (ConnectionResetError, BrokenPipeError, ConnectionAbortedError):
                pass

    def do_GET(self):
        self._serve_range(head_only=False)

    def do_HEAD(self):
        self._serve_range(head_only=True)


class SubtitleTimingTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.media_dir = Path(cls.temp.name) / "media"
        cls.media_dir.mkdir(exist_ok=True)
        cls.state_dir = Path(cls.temp.name) / "state"
        cls.state_dir.mkdir(exist_ok=True)

        cls.previous_state = os.environ.get("MYPLYR_STATE_DIR")
        os.environ["MYPLYR_STATE_DIR"] = str(cls.state_dir)
        previous_hook, previous_thread_hook = sys.excepthook, threading.excepthook
        spec = importlib.util.spec_from_file_location("_myplyr_subfix_app", ROOT / "app.py")
        cls.app = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.app)
        sys.excepthook, threading.excepthook = previous_hook, previous_thread_hook

        cls.server = cls.app.QuietThreadingHTTPServer(("127.0.0.1", 0), cls.app.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

        # Static HTTP server serving synthetic MKVs so start_remote_hls exercises full remote path (including _probe_subs)
        media_dir_str = str(cls.media_dir)

        class _MediaHandler(_QuietStaticHandler):
            def __init__(self, *args, **kwargs):
                super().__init__(*args, directory=media_dir_str, **kwargs)

        cls.media_srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), _MediaHandler)
        cls.media_thread = threading.Thread(target=cls.media_srv.serve_forever, daemon=True)
        cls.media_thread.start()
        cls.media_base_url = f"http://127.0.0.1:{cls.media_srv.server_address[1]}"

    @classmethod
    def tearDownClass(cls):
        # Terminate any ffmpeg process still tracked by REMUX_HLS_PROCS
        with cls.app._remux_procs_lock:
            for ent in list(cls.app.REMUX_HLS_PROCS.values()):
                try:
                    if ent.get("proc") and ent["proc"].poll() is None:
                        ent["proc"].terminate()
                        ent["proc"].wait(timeout=2.0)
                except Exception:
                    pass
                try:
                    if ent.get("log"):
                        ent["log"].close()
                except Exception:
                    pass
            cls.app.REMUX_HLS_PROCS.clear()
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=3)
        cls.media_srv.shutdown()
        cls.media_srv.server_close()
        cls.media_thread.join(timeout=3)
        cls.app.downloader.shutdown()
        for handler in list(cls.app.logger.handlers):
            handler.close()
            cls.app.logger.removeHandler(handler)
        if cls.previous_state is None:
            os.environ.pop("MYPLYR_STATE_DIR", None)
        else:
            os.environ["MYPLYR_STATE_DIR"] = cls.previous_state
        cls.temp.cleanup()

    def _api(self, path: str, body: dict):
        conn = http.client.HTTPConnection("127.0.0.1", self.server.server_address[1], timeout=30)
        headers = {"Content-Type": "application/json", "X-MyPlyr-Token": self.app.API_TOKEN}
        conn.request("POST", path, body=json.dumps(body).encode("utf-8"), headers=headers)
        resp = conn.getresponse()
        raw = resp.read()
        conn.close()
        return resp.status, json.loads(raw.decode("utf-8"))

    def _wait_hls_done(self, key: str, timeout: float = 15.0):
        ent = self.app.REMUX_HLS_PROCS.get(key)
        if ent and ent.get("proc"):
            ent["proc"].wait(timeout=timeout)

    def _measure_ts_residual_ms(self, key: str, pts_offset: float) -> list:
        d = os.path.join(self.app._remotehls_dir(), key)
        seg0 = os.path.join(d, "seg0000.ts")
        ts0 = self.app._parse_ts_first_pes(seg0)
        init_pts = min(x for x in (ts0["vd0"], ts0["ap0"]) if x is not None)
        segs = sorted(f for f in os.listdir(d) if f.endswith(".ts"))
        joined = os.path.join(d, "_joined_test.ts")
        with open(joined, "wb") as outf:
            for sf in segs:
                with open(os.path.join(d, sf), "rb") as inf:
                    outf.write(inf.read())
        wav = os.path.join(d, "_decoded_test.wav")
        subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-i", joined, "-vn", "-ac", "1", "-ar", "48000", wav], check=True)
        beeps = _find_beeps_in_wav(wav)
        cues = _parse_vtt_starts(Path(d, "subs.vtt").read_text(encoding="utf-8"))
        self.assertGreaterEqual(len(cues), 3, f"expected >=3 cues in subs.vtt, got {cues}")
        self.assertGreaterEqual(len(beeps), 3, f"expected >=3 beeps in decoded audio, got {beeps}")
        mse_beeps = [(ts0["ap0"] - init_pts) + b for b in beeps]
        errs_ms = []
        for mb in mse_beeps:
            lookup = mb - pts_offset
            nearest = min(cues, key=lambda c: abs(c - lookup))
            errs_ms.append((lookup - nearest) * 1000.0)
        return errs_ms

    def _measure_fmp4_residual_ms(self, key: str, pts_offset: float) -> list:
        d = os.path.join(self.app._remotehls_dir(), key)
        init_info = self.app._parse_fmp4_init_elst(os.path.join(d, "init.mp4"))
        aud_elst = init_info["aud_elst"] or 0.0
        segs = sorted(f for f in os.listdir(d) if f.endswith(".m4s"))
        joined = os.path.join(d, "_joined_test.mp4")
        with open(joined, "wb") as outf:
            outf.write(Path(d, "init.mp4").read_bytes())
            for sf in segs:
                outf.write(Path(d, sf).read_bytes())
        wav = os.path.join(d, "_decoded_test.wav")
        subprocess.run([FFMPEG, "-y", "-loglevel", "error", "-i", joined, "-vn", "-ac", "1", "-ar", "48000", wav], check=True)
        beeps = _find_beeps_in_wav(wav)
        cues = _parse_vtt_starts(Path(d, "subs.vtt").read_text(encoding="utf-8"))
        self.assertGreaterEqual(len(cues), 3, f"expected >=3 cues in subs.vtt, got {cues}")
        self.assertGreaterEqual(len(beeps), 3, f"expected >=3 beeps in decoded audio, got {beeps}")
        mse_beeps = [b + aud_elst for b in beeps]
        errs_ms = []
        for mb in mse_beeps:
            lookup = mb - pts_offset
            nearest = min(cues, key=lambda c: abs(c - lookup))
            errs_ms.append((lookup - nearest) * 1000.0)
        return errs_ms

    def test_backend_ts_pts_offset_0bf_2bf_and_nonzero_input_offset(self):
        self.assertTrue(os.path.isfile(FFMPEG), "Bundled ffmpeg.exe is required")
        cases = [
            ("h264_0bf_ac3", dict(vcodec="libx264", bframes=0, acodec="ac3", input_offset=0.0)),
            ("h264_2bf_ac3", dict(vcodec="libx264", bframes=2, acodec="ac3", input_offset=0.0)),
            ("h264_2bf_aac_off05", dict(vcodec="libx264", bframes=2, acodec="aac", input_offset=0.5)),
        ]
        for name, kw in cases:
            with self.subTest(case=name):
                _make_synthetic_mkv(str(self.media_dir), name, **kw)
                url = f"{self.media_base_url}/{name}.mkv"
                status, res = self._api("/api/remotehls", {"url": url})
                self.assertEqual(status, 200)
                self.assertIn("key", res)
                self.assertIsNotNone(res.get("pts_offset"))
                self.assertIsNotNone(res.get("media_base_pts"))
                self._wait_hls_done(res["key"])
                errs = self._measure_ts_residual_ms(res["key"], res["pts_offset"])
                for e in errs:
                    self.assertLessEqual(abs(e), 5.0, f"{name}: residual {e:.2f}ms > 5ms (all={errs})")
                # Verify /api/remotehls_subs returns matching pts_offset & media_base_pts
                st2, sub_res = self._api("/api/remotehls_subs", {"key": res["key"]})
                self.assertEqual(st2, 200)
                self.assertEqual(sub_res["state"], "ready")
                self.assertAlmostEqual(sub_res["pts_offset"], res["pts_offset"], places=4)
                self.assertAlmostEqual(sub_res["media_base_pts"], res["media_base_pts"], places=4)

    def test_backend_ts_resume_start10_and_start2_no_av_gap_and_exact_sync(self):
        self.assertTrue(os.path.isfile(FFMPEG), "Bundled ffmpeg.exe is required")
        _make_synthetic_mkv(str(self.media_dir), "h264_resume", vcodec="libx264", bframes=2, acodec="ac3", input_offset=0.0)
        url = f"{self.media_base_url}/h264_resume.mkv"
        # Start at 0 first so REMUX_HLS_PROCS has src for /api/remotehls_resume
        _, init_res = self._api("/api/remotehls", {"url": url})
        self._wait_hls_done(init_res["key"])

        # Resume at t=12 -> /api/remotehls_resume starts from start = max(0, 12 - 2) = 10
        st, r10 = self._api("/api/remotehls_resume", {"key": init_res["key"], "start": 12})
        self.assertEqual(st, 200)
        self.assertEqual(r10["resumed_from"], 10)
        self.assertIsNotNone(r10.get("pts_offset"))
        self.assertEqual(r10.get("media_base_pts"), 1.4)
        self._wait_hls_done(r10["key"])

        d10 = os.path.join(self.app._remotehls_dir(), r10["key"])
        ts0 = self.app._parse_ts_first_pes(os.path.join(d10, "seg0000.ts"))
        # Zero ~2s A/V gap (ap0 - vd0 should be tiny, not ~2000ms)
        self.assertLess(abs(ts0["ap0"] - ts0["vd0"]), 0.25, f"A/V gap detected on TS resume: {ts0}")
        # subs.vtt stays on original episode timeline (~9.5, 10.5, 12.5, 14.5)
        cues = _parse_vtt_starts(Path(d10, "subs.vtt").read_text(encoding="utf-8"))
        self.assertAlmostEqual(cues[0], 9.5, delta=0.05)
        errs = self._measure_ts_residual_ms(r10["key"], r10["pts_offset"])
        for e in errs:
            self.assertLessEqual(abs(e), 5.0, f"TS start=10 residual {e:.2f}ms > 5ms (all={errs})")

        # Also check start=2 snapping to keyframe 0 (negative DTS with make_non_negative)
        r2 = self.app.start_remote_hls(url, start=2, force=True)
        self._wait_hls_done(r2["key"])
        errs2 = self._measure_ts_residual_ms(r2["key"], r2["pts_offset"])
        for e in errs2:
            self.assertLessEqual(abs(e), 5.0, f"TS start=2 residual {e:.2f}ms > 5ms (all={errs2})")

    def test_backend_hevc_fmp4_start0_and_start10_resume(self):
        self.assertTrue(os.path.isfile(FFMPEG), "Bundled ffmpeg.exe is required")
        for name, kw in [
            ("hevc_2bf_ac3", dict(vcodec="libx265", bframes=2, acodec="ac3", input_offset=0.0)),
            ("hevc_0bf_ac3", dict(vcodec="libx265", bframes=0, acodec="ac3", input_offset=0.0)),
            ("hevc_2bf_aac_off05", dict(vcodec="libx265", bframes=2, acodec="aac", input_offset=0.5)),
        ]:
            _make_synthetic_mkv(str(self.media_dir), name, **kw)
            url = f"{self.media_base_url}/{name}.mkv"

            with self.subTest(case=f"{name}_start0"):
                r0 = self.app.start_remote_hls(url, start=0, force=True)
                self.assertIn("key", r0)
                self.assertIsNotNone(r0.get("pts_offset"))
                self.assertIsNone(r0.get("media_base_pts"))
                self._wait_hls_done(r0["key"])
                errs0 = self._measure_fmp4_residual_ms(r0["key"], r0["pts_offset"])
                for e in errs0:
                    self.assertLessEqual(abs(e), 5.0, f"{name} start=0 residual {e:.2f}ms > 5ms (all={errs0})")

            with self.subTest(case=f"{name}_start10"):
                r10 = self.app.start_remote_hls(url, start=10, force=True)
                self.assertIn("key", r10)
                self.assertIsNotNone(r10.get("pts_offset"))
                self.assertIsNone(r10.get("media_base_pts"))
                self._wait_hls_done(r10["key"])
                d10 = os.path.join(self.app._remotehls_dir(), r10["key"])
                # Verify init.mp4 does NOT have an 8-second blank empty edit
                init_info = self.app._parse_fmp4_init_elst(os.path.join(d10, "init.mp4"))
                self.assertLess(init_info["vid_elst"] or 0.0, 0.5, f"unexpected huge elst: {init_info}")
                # Verify start_pts.txt captured actual snapped keyframe/audio timestamps (around ~8s, not 10s!)
                self.assertTrue(os.path.isfile(os.path.join(d10, "start_pts.txt")))
                self.assertGreater(r10["pts_offset"], -9.0)
                self.assertLess(r10["pts_offset"], -7.0)
                # Verify subs.vtt stays on original episode timeline
                cues = _parse_vtt_starts(Path(d10, "subs.vtt").read_text(encoding="utf-8"))
                self.assertAlmostEqual(cues[0], 9.5 + kw["input_offset"], delta=0.05)
                errs10 = self._measure_fmp4_residual_ms(r10["key"], r10["pts_offset"])
                for e in errs10:
                    self.assertLessEqual(abs(e), 5.0, f"{name} start=10 residual {e:.2f}ms > 5ms (all={errs10})")

    def test_remotehls_subs_includes_pts_meta_even_without_embedded_subs_and_when_cached(self):
        self.assertTrue(os.path.isfile(FFMPEG), "Bundled ffmpeg.exe is required")
        _make_synthetic_mkv(str(self.media_dir), "nosubs_2bf", vcodec="libx264", bframes=2, acodec="ac3", with_subs=False)
        url = f"{self.media_base_url}/nosubs_2bf.mkv"
        status, res = self._api("/api/remotehls", {"url": url})
        self.assertEqual(status, 200)
        key = res["key"]
        self._wait_hls_done(key)

        # Even with NO subs.vtt (state == "none"), /api/remotehls_subs MUST return pts_offset & media_base_pts
        st, sub = self._api("/api/remotehls_subs", {"key": key})
        self.assertEqual(st, 200)
        self.assertTrue(sub["ok"])
        self.assertEqual(sub["state"], "none")
        self.assertAlmostEqual(sub["pts_offset"], res["pts_offset"], places=4)
        self.assertAlmostEqual(sub["media_base_pts"], res["media_base_pts"], places=4)
        self.assertGreater(sub["pts_offset"], 0.05)

        # Clear REMUX_HLS_PROCS to verify lazy computation from already-cached directory on disk
        with self.app._remux_procs_lock:
            ent = self.app.REMUX_HLS_PROCS.pop(key, None)
            if ent and ent.get("log"):
                ent["log"].close()
        st2, sub2 = self._api("/api/remotehls_subs", {"key": key})
        self.assertEqual(st2, 200)
        self.assertEqual(sub2["state"], "none")
        self.assertAlmostEqual(sub2["pts_offset"], res["pts_offset"], places=4)
        self.assertAlmostEqual(sub2["media_base_pts"], res["media_base_pts"], places=4)

    def test_cached_live_session_e1efc54a3347_if_present(self):
        live_dir = Path(os.environ.get("LOCALAPPDATA", "")) / "MyPlyrDesktop" / "cache" / "remotehls" / "e1efc54a3347"
        if not (live_dir / "seg0000.ts").is_file():
            self.skipTest("Cached live session e1efc54a3347/seg0000.ts not present")
        pts_offset, media_base_pts = self.app._compute_remotehls_pts_info(str(live_dir), start=0)
        self.assertIsNotNone(pts_offset)
        self.assertAlmostEqual(pts_offset, 0.083, delta=0.002)
        self.assertAlmostEqual(media_base_pts, 1.483, delta=0.002)

    def test_frontend_js_subtitle_engine_in_node(self):
        node = shutil.which("node") or (r"C:\Program Files\nodejs\node.exe" if os.path.isfile(r"C:\Program Files\nodejs\node.exe") else None)
        self.assertIsNotNone(node, "Node.js is required to test frontend subtitle JS")

        parsed = ast.parse((ROOT / "app.py").read_text(encoding="utf-8"))
        page = ast.literal_eval(
            next(
                n.value for n in parsed.body
                if isinstance(n, ast.Assign)
                and any(isinstance(t, ast.Name) and t.id == "PAGE" for t in n.targets)
            )
        )
        script = page.split("<script>")[1].split("</script>")[0]

        # Static checks on full inline script
        self.assertNotIn("setInterval(renderSubs", script)
        self.assertIn("requestVideoFrameCallback", script)
        self.assertIn("requestAnimationFrame", script)
        self.assertIn("INIT_PTS_FOUND", script)
        self.assertIn("renderSubSyncControls", script)
        self.assertIn("resetSubState", script)

        # Syntax check entire inline script with node --check
        with tempfile.NamedTemporaryFile("w", suffix=".js", encoding="utf-8", delete=False) as tf:
            tf.write(script)
            script_path = tf.name
        try:
            chk = subprocess.run([node, "--check", script_path], capture_output=True, text=True, timeout=10)
            self.assertEqual(chk.returncode, 0, f"JS syntax check failed:\n{chk.stderr}")
        finally:
            Path(script_path).unlink(missing_ok=True)

        # Extract actual JS functions from PAGE and execute thorough behavioral tests inside Node vm
        def _slice(start_marker: str, end_marker: str) -> str:
            i0 = script.index(start_marker)
            i1 = script.index(end_marker, i0)
            return script[i0:i1]

        poll_and_menu = _slice("let subsOffByUser=false", "async function applySubtitle(")
        engine_and_close = _slice("let curVttText='',", "async function killServerStream(")
        resume_and_start = _slice("function resumeFromStall(", "let selChange=null;")
        extracted_js = "\n".join([
            "let subsBusy=false, activeSubKey='', subTrackEl=null, subBlobUrl=null;",
            "let current=null, hls=null, saveTimer=null, resumeAt=0, _stallTimer=null;",
            "const SW={}; const party={room:null};",
            poll_and_menu,
            engine_and_close,
            resume_and_start,
        ])

        harness = r"""
const vm = require('vm');
const assert = require('assert');

function makeElement(id) {
  const listeners = {};
  let _textContent = '';
  let _display = '';
  const el = {
    id,
    children: [],
    style: {
      get display() { return _display; },
      set display(v) { el._displayWrites++; _display = v; },
      opacity: '',
      bottom: '',
      displayRaw: '',
      gap: '',
      flex: '',
      textAlign: '',
      borderColor: '',
      color: '',
      objectFit: '',
    },
    _textWrites: 0,
    _displayWrites: 0,
    get textContent() { return _textContent; },
    set textContent(v) { el._textWrites++; _textContent = v; },
    innerHTML: '',
    className: '',
    title: '',
    value: '',
    classList: { add(){}, remove(){} },
    appendChild(ch) { this.children.push(ch); return ch; },
    addEventListener(ev, fn) { (listeners[ev] = listeners[ev] || []).push(fn); },
    _emit(ev, arg) { (listeners[ev] || []).forEach(fn => fn(arg)); },
    _listeners: listeners,
    removeAttribute(){},
    load(){},
    pause(){ this.paused = true; this._emit('pause'); },
    play(){ this.paused = false; this._emit('play'); return Promise.resolve(); },
    paused: true,
    ended: false,
    currentTime: 0,
    duration: 1200,
    videoWidth: 1280,
    videoHeight: 720,
    buffered: { length: 0 },
  };
  return el;
}

function createHarness(withRvfc) {
  const els = {
    vid: makeElement('vid'),
    subOverlay: makeElement('subOverlay'),
    subsMenu: makeElement('subsMenu'),
    audioMenu: makeElement('audioMenu'),
    ccDot: makeElement('ccDot'),
    ptitle: makeElement('ptitle'),
    pq: makeElement('pq'),
    player: makeElement('player'),
    barToggle: makeElement('barToggle'),
  };
  const rvfcQueue = new Map();
  let rvfcNextId = 1;
  let rvfcCancelled = [];
  if (withRvfc) {
    els.vid.requestVideoFrameCallback = (cb) => {
      const id = rvfcNextId++;
      rvfcQueue.set(id, cb);
      return id;
    };
    els.vid.cancelVideoFrameCallback = (id) => {
      rvfcCancelled.push(id);
      rvfcQueue.delete(id);
    };
  }
  const rafQueue = new Map();
  let rafNextId = 1;
  let rafCancelled = [];
  const intervals = new Map();
  let nextIntervalId = 1;
  let apiResponder = async () => ({ ok: true, state: 'none' });
  let streamInfoResp = { ok: true, subs: [] };
  let lastHlsInstance = null;

  class FakeHls {
    constructor(cfg) {
      this.cfg = cfg;
      this.handlers = {};
      this.destroyed = false;
      this.src = null;
      lastHlsInstance = this;
    }
    static isSupported() { return true; }
    on(ev, fn) { (this.handlers[ev] = this.handlers[ev] || []).push(fn); }
    emit(ev, data) { (this.handlers[ev] || []).forEach(fn => fn(ev, data)); }
    loadSource(s) { this.src = s; }
    attachMedia(){}
    destroy() { this.destroyed = true; }
  }
  FakeHls.Events = {
    INIT_PTS_FOUND: 'hlsInitPtsFound',
    ERROR: 'hlsError',
    MANIFEST_PARSED: 'hlsManifestParsed',
  };
  FakeHls.ErrorTypes = { MEDIA_ERROR: 'mediaError' };

  const store = {};
  const ctx = {
    $: (id) => {
      if (els[id]) return els[id];
      // Find by id in subsMenu children tree
      const walk = (node) => {
        if (!node) return null;
        if (node.id === id) return node;
        for (const c of (node.children || [])) {
          const r = walk(c);
          if (r) return r;
        }
        return null;
      };
      return walk(els.subsMenu);
    },
    document: {
      createElement(tag) { return makeElement(tag); },
    },
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
    },
    URL: { revokeObjectURL(){} },
    Hls: FakeHls,
    requestAnimationFrame: (cb) => {
      const id = rafNextId++;
      rafQueue.set(id, cb);
      return id;
    },
    cancelAnimationFrame: (id) => {
      rafCancelled.push(id);
      rafQueue.delete(id);
    },
    setInterval: (fn, ms) => {
      const id = nextIntervalId++;
      intervals.set(id, { fn, ms });
      return id;
    },
    clearInterval: (id) => { intervals.delete(id); },
    setTimeout, clearTimeout,
    Date, Math, Number, Object, String, Array, RegExp, Promise, isFinite, parseInt, parseFloat,
    plog(){}, toast(){}, fmtTime: (t) => String(t),
    toggleFullscreenWin(){}, loadHistory(){}, killServerStream(){},
    renderSubStyleControls(){}, onlineSubsMenu(){}, applySubtitle(){},
    ensureStreamInfo: async () => streamInfoResp,
    api: (path, body) => apiResponder(path, body),
    _setApiResponder: (fn) => { apiResponder = fn; },
    _setStreamInfo: (v) => { streamInfoResp = v; },
    _getLastHls: () => lastHlsInstance,
    _els: els,
    _rvfcQueue: rvfcQueue,
    _rvfcCancelled: rvfcCancelled,
    _rafQueue: rafQueue,
    _rafCancelled: rafCancelled,
    _intervals: intervals,
  };
  vm.createContext(ctx);
  vm.runInContext(EXTRACTED_JS, ctx);
  return ctx;
}

(async () => {
  // 1. parseVttCues: 1-3 digit fractional seconds + integer seconds + BOM + tags
  const c1 = createHarness(true);
  const vttSample = '\uFEFFWEBVTT\n\n' +
    '00:00:02.000 --> 00:00:04.000\n<b>First</b>\n\n' +
    '00:03.5 --> 00:05.25\nOverlap\n\n' +
    '00:03.50 --> 00:05.250\nOverlap\n\n' +
    '00:06 --> 00:07,50\nNoMs\n';
  const cues = c1.parseVttCues(vttSample);
  assert.strictEqual(cues.length, 4);
  assert.strictEqual(cues[0].s, 2.0);
  assert.strictEqual(cues[0].text, 'First');
  assert.strictEqual(cues[1].s, 3.5);
  assert.strictEqual(cues[1].e, 5.25);
  assert.strictEqual(cues[3].s, 6.0);
  assert.strictEqual(cues[3].e, 7.5);

  // 2. Overlapping cues + consecutive dedup + _lastSubText DOM write cache
  c1.applyVttText(vttSample, 'المدمجة');
  c1._els.subOverlay._textWrites = 0;
  c1._els.subOverlay._displayWrites = 0;
  c1.renderSubs(3.6); // matches First + Overlap + duplicate Overlap -> "First\nOverlap"
  assert.strictEqual(c1._els.subOverlay.textContent, 'First\nOverlap');
  assert.strictEqual(c1._els.subOverlay.style.display, 'block');
  assert.strictEqual(c1._els.subOverlay._textWrites, 1);
  // Same cue on subsequent frames -> ZERO DOM writes!
  c1.renderSubs(3.7);
  c1.renderSubs(3.8);
  assert.strictEqual(c1._els.subOverlay._textWrites, 1);
  assert.strictEqual(c1._els.subOverlay._displayWrites, 1);

  // 3. lookupT = mediaTime - subPtsOffset - subShift sign convention + immutable subCues + 2-decimal rounding
  const origSnapshot = JSON.stringify(vm.runInContext('subCues', c1));
  c1.applySubPtsMeta(0.083, 1.483);
  c1.renderSubs(2.05); // lookupT = 1.967 < 2.0 -> hidden
  assert.strictEqual(c1._els.subOverlay.style.display, 'none');
  c1.renderSubs(2.084); // lookupT = 2.001 >= 2.0 -> First
  assert.strictEqual(c1._els.subOverlay.textContent, 'First');

  // +0.1 x 3 => cleanly 0.3 (not 0.30000000000000004), delays cue to 2.383
  c1.nudgeSubs(0.1);
  c1.nudgeSubs(0.1);
  c1.nudgeSubs(0.1);
  assert.strictEqual(vm.runInContext('subShift', c1), 0.3);
  assert.strictEqual(JSON.stringify(vm.runInContext('subCues', c1)), origSnapshot, 'subCues must stay immutable');
  c1.renderSubs(2.35); // lookupT = 2.35 - 0.083 - 0.3 = 1.967 < 2.0
  assert.strictEqual(c1._els.subOverlay.style.display, 'none');
  c1.renderSubs(2.39); // lookupT = 2.007 >= 2.0 -> First
  assert.strictEqual(c1._els.subOverlay.textContent, 'First');

  // 4. pollRemoteSubs 15s refresh preserves subShift & populates pts_offset even when state === 'none'
  let pollResp = {
    ok: true, state: 'ready',
    vtt: vttSample + '\n00:10.000 --> 00:12.000\nNewCue\n',
    pts_offset: 0.083, media_base_pts: 1.483,
  };
  c1._setApiResponder(async () => pollResp);
  await c1.pollRemoteSubs('aaaaaaaaaaaa');
  assert.strictEqual(vm.runInContext('subShift', c1), 0.3, '15s poll must preserve subShift');
  assert.strictEqual(vm.runInContext('subCues.length', c1), 5);
  c1.renderSubs(10.35); // lookupT = 10.35 - 0.083 - 0.3 = 9.967 < 10.0
  assert.strictEqual(c1._els.subOverlay.style.display, 'none');
  c1.renderSubs(10.39); // lookupT = 10.007 >= 10.0 -> NewCue
  assert.strictEqual(c1._els.subOverlay.textContent, 'NewCue');

  // 5. INIT_PTS_FOUND refinement (both orderings) + sanity guard + fMP4 null media_base_pts
  // Order A: meta before INIT_PTS_FOUND
  const c2 = createHarness(true);
  c2._setApiResponder(async () => ({ ok: true, state: 'none', pts_offset: 0.083, media_base_pts: 1.483 }));
  c2._startStream('/remotehls/111111111111/index.m3u8', 'Ep1', { resumePos: 300, ptsOffset: 0.083, mediaBasePts: 1.483 });
  assert.strictEqual(vm.runInContext('subPtsOffset', c2), 0.083);
  // Mid-stream initPTS = 1.390s (10ms earlier than 1.400s) -> cand = 1.483 - 1.390 = 0.093
  c2._getLastHls().emit('hlsInitPtsFound', { initPTS: 125100, timescale: 90000 });
  assert.strictEqual(vm.runInContext('subPtsOffset', c2), 0.093);
  // Sanity guard: wild initPTS -> ignored!
  c2._getLastHls().emit('hlsInitPtsFound', { initPTS: 900000, timescale: 90000 });
  assert.strictEqual(vm.runInContext('subPtsOffset', c2), 0.083);

  // Order B: INIT_PTS_FOUND fires BEFORE /api/remotehls_subs returns
  const c3 = createHarness(true);
  let resolveSubs;
  c3._setApiResponder(() => new Promise(r => { resolveSubs = r; }));
  c3._startStream('/remotehls/222222222222/index.m3u8', 'Ep2', { resumePos: 300 });
  c3._getLastHls().emit('hlsInitPtsFound', { initPTS: 125100, timescale: 90000 });
  assert.strictEqual(vm.runInContext('subPtsOffset', c3), 0);
  resolveSubs({ ok: true, state: 'none', pts_offset: 0.083, media_base_pts: 1.483 });
  await new Promise(r => setImmediate(r));
  assert.strictEqual(vm.runInContext('subPtsOffset', c3), 0.093);

  // HEVC fMP4: media_base_pts === null -> INIT_PTS_FOUND must NOT override pts_offset
  const c4 = createHarness(true);
  c4._setApiResponder(async () => ({ ok: true, state: 'none', pts_offset: -7.8457, media_base_pts: null }));
  c4._startStream('/remotehls/333333333333/index.m3u8', 'HEVC', { ptsOffset: -7.8457, mediaBasePts: null });
  c4._getLastHls().emit('hlsInitPtsFound', { initPTS: 0, timescale: 24000 });
  assert.strictEqual(vm.runInContext('subPtsOffset', c4), -7.8457);

  // 6. requestVideoFrameCallback uses meta.mediaTime + stops cleanly on pause/ended/close; rAF fallback works
  const c5 = createHarness(true);
  c5.applyVttText('WEBVTT\n\n00:05.000 --> 00:06.000\nFrameCue\n', 'المدمجة');
  c5._els.vid.currentTime = 4.9; // stale currentTime
  c5._els.vid.paused = false;
  c5._els.vid._emit('play');
  assert.strictEqual(c5._rvfcQueue.size, 1, 'rVFC should be registered on play');
  const [firstId, firstCb] = Array.from(c5._rvfcQueue.entries())[0];
  c5._rvfcQueue.delete(firstId);
  firstCb(100, { mediaTime: 5.02 }); // uses meta.mediaTime, NOT vid.currentTime (4.9)
  assert.strictEqual(c5._els.subOverlay.textContent, 'FrameCue');
  assert.strictEqual(c5._rvfcQueue.size, 1, 'rVFC should re-register while playing');
  // Pause cancels loop and stale callback is ignored
  const [staleId, staleCb] = Array.from(c5._rvfcQueue.entries())[0];
  c5._els.vid.paused = true;
  c5._els.vid._emit('pause');
  assert.strictEqual(c5._rvfcQueue.size, 0);
  assert.ok(c5._rvfcCancelled.includes(staleId));
  staleCb(116, { mediaTime: 5.1 });
  assert.strictEqual(c5._rvfcQueue.size, 0, 'stale rVFC callback must not reschedule after pause');

  // rAF fallback when requestVideoFrameCallback is absent
  const cRaf = createHarness(false);
  cRaf.applyVttText('WEBVTT\n\n00:05.000 --> 00:06.000\nRafCue\n', 'المدمجة');
  cRaf._els.vid.currentTime = 5.1;
  cRaf._els.vid.paused = false;
  cRaf._els.vid._emit('play');
  assert.strictEqual(cRaf._rafQueue.size, 1, 'rAF fallback should be registered');
  const [rId, rCb] = Array.from(cRaf._rafQueue.entries())[0];
  cRaf._rafQueue.delete(rId);
  rCb();
  assert.strictEqual(cRaf._els.subOverlay.textContent, 'RafCue');
  cRaf.closePlayer();
  assert.strictEqual(cRaf._rafQueue.size, 0, 'closePlayer must stop rAF loop');
  assert.strictEqual(vm.runInContext('subCues.length', cRaf), 0);
  assert.strictEqual(vm.runInContext('subPtsOffset', cRaf), 0);

  // 7. resumeFromStall preserves external/online subs & subShift while updating pts_offset; direct stream resets to 0
  const c6 = createHarness(true);
  c6._setApiResponder(async (path, body) => {
    if (path === '/api/remotehls_subs') return { ok: true, state: 'none', pts_offset: -7.9097, media_base_pts: 1.4 };
    if (path === '/api/remotehls_resume') return { playlist: '/remotehls/bbbbbbbbbbbb/index.m3u8', key: 'bbbbbbbbbbbb', resumed_from: 10, pts_offset: -7.9097, media_base_pts: 1.4 };
    return { ok: true };
  });
  c6._startStream('/remotehls/aaaaaaaaaaaa/index.m3u8', 'Show', { ptsOffset: 0.083, mediaBasePts: 1.483 });
  c6.applyVttText('WEBVTT\n\n00:09.500 --> 00:10.500\nOnlineCue\n', 'عربي (إنترنت)');
  c6.nudgeSubs(0.2);
  c6._els.vid.currentTime = 12.0;
  c6.resumeFromStall(true);
  await new Promise(r => setImmediate(r));
  await new Promise(r => setImmediate(r));
  assert.strictEqual(vm.runInContext('curVttLabel', c6), 'عربي (إنترنت)');
  assert.strictEqual(vm.runInContext('subShift', c6), 0.2);
  assert.strictEqual(vm.runInContext('subPtsOffset', c6), -7.9097);
  // Resumed mediaTime = 1.7903 -> lookupT = 1.7903 - (-7.9097) - 0.2 = 9.500 -> OnlineCue!
  c6.renderSubs(1.791);
  assert.strictEqual(c6._els.subOverlay.textContent, 'OnlineCue');

  // Switch to direct non-HLS stream -> completely resets subtitle & PTS state to 0
  c6._startStream('/file?job=abc', 'LocalMP4', {});
  assert.strictEqual(vm.runInContext('subPtsOffset', c6), 0);
  assert.strictEqual(vm.runInContext('subBasePtsOffset', c6), null);
  assert.strictEqual(vm.runInContext('subMediaBasePts', c6), null);
  assert.strictEqual(vm.runInContext('subCues.length', c6), 0);
  assert.strictEqual(vm.runInContext('subShift', c6), 0);
  assert.strictEqual(vm.runInContext('remoteSubPoll', c6), null, 'remoteSubPoll must be null on direct stream');
  assert.strictEqual(Array.from(c6._intervals.values()).filter(x => x.ms === 15000).length, 0, '15s remoteSubPoll interval must be cleared on direct stream');
  c6.closePlayer();
  assert.strictEqual(c6._intervals.size, 0, 'all intervals must be cleared on closePlayer');

  // 8. toggleSubsMenu shows fine (-0.1/+0.1), coarse (-1/+1), reset (0), and height controls in ALL 3 branches
  function collectTexts(node, out = []) {
    if (!node) return out;
    if (node.textContent) out.push(node.textContent);
    for (const ch of (node.children || [])) collectTexts(ch, out);
    return out;
  }
  const cMenu = createHarness(true);
  cMenu.applyVttText('WEBVTT\n\n00:01.000 --> 00:05.000\nMenuTest\n', 'المدمجة');
  const branches = [
    { name: 'remoteSubVtt', streamInfo: { ok: true, subs: [] }, remoteVtt: 'WEBVTT\n\n00:01.000 --> 00:05.000\nR\n' },
    { name: 'no_embedded_tracks', streamInfo: { ok: true, subs: [] }, remoteVtt: '' },
    { name: 'embedded_tracks', streamInfo: { ok: true, subs: [{ index: 2, lang: 'ar', codec: 'subrip' }] }, remoteVtt: '' },
  ];
  for (const br of branches) {
    cMenu._els.subsMenu.style.display = 'none';
    cMenu._setStreamInfo(br.streamInfo);
    vm.runInContext('remoteSubVtt = ' + JSON.stringify(br.remoteVtt), cMenu);
    await cMenu.toggleSubsMenu();
    const texts = collectTexts(cMenu._els.subsMenu);
    assert.ok(texts.includes('-0.1ث'), br.name + ': missing -0.1ث');
    assert.ok(texts.includes('+0.1ث'), br.name + ': missing +0.1ث');
    assert.ok(texts.includes('0'), br.name + ': missing reset 0');
    assert.ok(texts.some(t => t.includes('-1ث')), br.name + ': missing -1ث');
    assert.ok(texts.some(t => t.includes('+1ث')), br.name + ': missing +1ث');
    assert.ok(texts.some(t => t.includes('ارفع الترجمة')), br.name + ': missing height up');
    assert.ok(texts.some(t => t.includes('نزّل الترجمة')), br.name + ': missing height down');
  }

  console.log('ALL_FRONTEND_SUBTITLE_TESTS_OK');
})().catch(err => {
  console.error(err);
  process.exit(1);
});
""".replace("EXTRACTED_JS", json.dumps(extracted_js))

        with tempfile.NamedTemporaryFile("w", suffix=".js", encoding="utf-8", delete=False) as hf:
            hf.write(harness)
            harness_path = hf.name
        try:
            res = subprocess.run([node, harness_path], capture_output=True, text=True, timeout=15)
        finally:
            Path(harness_path).unlink(missing_ok=True)
        self.assertEqual(res.returncode, 0, f"Frontend JS harness failed:\nSTDOUT:\n{res.stdout}\nSTDERR:\n{res.stderr}")
        self.assertIn("ALL_FRONTEND_SUBTITLE_TESTS_OK", res.stdout)


if __name__ == "__main__":
    unittest.main()
