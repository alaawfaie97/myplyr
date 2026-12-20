# -*- coding: utf-8 -*-
"""
MyPlyr Desktop — مشغل فيديو للويندوز بنفس فكرة تطبيق الجوال
- يوتيوب: دمج أفضل فيديو + صوت عبر ffmpeg وإخراج HLS للمتصفح (جودة كاملة مع صوت)
- روابط مباشرة و m3u8: تشغيل عبر بروكسي يدعم Range
- حفظ مكان التوقف تلقائياً + سجل متابعة + اختيار الجودة
تشغيل: python myplyr_desktop.py
"""
import json
import os
import shutil
import signal
import subprocess
import sys
import threading
import urllib.parse
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = 8899
APP_DIR = os.path.dirname(os.path.abspath(__file__))
STATE_FILE = os.path.join(APP_DIR, "myplyr_state.json")
HLS_DIR = os.path.join(APP_DIR, "hls_live")
FFMPEG = shutil.which("ffmpeg") or r"C:\Users\Orange\AppData\Local\Microsoft\WinGet\Links\ffmpeg.exe"
YTDLP = [sys.executable, "-m", "yt_dlp"]

_ffmpeg_lock = threading.Lock()
_ffmpeg_proc = None


PAGE = """<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>MyPlyr Desktop</title>
<link rel="icon" href="data:image/svg+xml,<svg xmlns=%22http://www.w3.org/2000/svg%22 viewBox='0 0 100 100'><text y='.9em' font-size='90'>🎬</text></svg>">
<script src="https://cdn.jsdelivr.net/npm/hls.js@latest"></script>
<style>
:root{--bg:#090D16;--card:#141B2D;--accent:#FF6D2E;--text:#E6EDF3;--dim:#8B949E;--border:rgba(255,255,255,.1);--ok:#3FB950}
*{box-sizing:border-box;margin:0;padding:0;font-family:'Segoe UI',Tahoma,sans-serif}
body{background:var(--bg);color:var(--text);height:100vh;display:flex;flex-direction:column}
header{display:flex;align-items:center;gap:10px;padding:10px 16px;background:#111726;border-bottom:1px solid var(--border)}
.logo{width:30px;height:30px;background:linear-gradient(135deg,#FF6D2E,#FF8F50);border-radius:8px;display:flex;align-items:center;justify-content:center;font-size:15px}
h1{font-size:16px;font-weight:700}.badge{font-size:11px;color:var(--dim)}
main{flex:1;display:flex;flex-direction:column;padding:14px 16px;gap:12px;overflow:hidden}
.row{display:flex;gap:8px}
input[type=text]{flex:1;background:#0F1524;border:1px solid var(--border);color:var(--text);padding:10px 14px;border-radius:10px;font-size:14px;outline:none}
input[type=text]:focus{border-color:var(--accent)}
button{background:var(--accent);border:none;color:#fff;padding:10px 18px;border-radius:10px;font-size:14px;font-weight:700;cursor:pointer}
button:hover{filter:brightness(1.1)}
select{background:#0F1524;border:1px solid var(--border);color:var(--text);padding:8px 12px;border-radius:10px;font-size:13px}
.player-wrap{position:relative;flex:1;background:#000;border-radius:14px;overflow:hidden;min-height:200px}
video{position:absolute;inset:0;width:100%;height:100%;background:#000}
.statusline{font-size:12px;color:var(--dim);min-height:16px}
.panel{background:var(--card);border:1px solid var(--border);border-radius:14px;padding:12px 14px}
.panel h2{font-size:14px;margin-bottom:8px;color:var(--accent)}
.history-list{max-height:180px;overflow-y:auto;display:flex;flex-direction:column;gap:6px}
.hist-item{display:flex;align-items:center;gap:10px;padding:8px 10px;background:#0F1524;border-radius:10px;cursor:pointer;font-size:13px}
.hist-item:hover{background:#18203A}
.hist-item .t{flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.hist-item .p{color:var(--ok);font-size:11px;white-space:nowrap}
.hist-item .x{color:#F85149;cursor:pointer;padding:0 4px}
.hidden{display:none!important}
.qbar{display:flex;gap:8px;align-items:center}
</style>
</head>
<body>
<header><div class="logo">▶</div>
<div><h1>MyPlyr Desktop</h1><div class="badge">جودة كاملة + متابعة تلقائية من حيث وقفت</div></div>
</header>
<main>
<div class="row">
<input type="text" id="url" placeholder="الصق رابط الحلقة أو الفيديو (يوتيوب، m3u8، mp4 ...)">
<button onclick="play()">تشغيل ▶</button>
</div>
<div class="qbar">
<label style="font-size:13px;color:var(--dim)">الجودة:</label>
<select id="quality"><option value="">أفضل جودة</option></select>
<span id="qinfo" class="statusline"></span>
</div>
<div class="player-wrap"><video id="vid" controls controlslist="nodownload"></video></div>
<div class="statusline" id="status"></div>
<div class="panel hidden" id="histPanel">
<h2>📍 تابع من حيث وقفت</h2>
<div class="history-list" id="history"></div>
</div>
</main>
<script>
let currentUrl=null, saveTimer=null, resumeAt=0, lastTitle='', curKind='';
const vid=document.getElementById('vid');

function fmtTime(s){s=Math.floor(s);const h=Math.floor(s/3600),m=Math.floor(s%3600/60),x=s%60;
return (h?h+':'+String(m).padStart(2,'0'):m)+':'+String(x).padStart(2,'0');}

async function api(path,body){const r=await fetch(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body||{})});return r.json();}

function setStatus(t){document.getElementById('status').textContent=t;}

async function loadHistory(){
  const d=await api('/api/history');
  const el=document.getElementById('history');el.innerHTML='';
  document.getElementById('histPanel').classList.toggle('hidden',!d.items.length);
  for(const it of d.items){
    const div=document.createElement('div');div.className='hist-item';
    div.innerHTML=`<div class="t">${it.title}</div><div class="p">${it.pct?Math.floor(it.pct)+'%':''}${it.pos?' ('+fmtTime(it.pos)+')':''}</div><div class="x">✕</div>`;
    div.onclick=(e)=>{if(e.target.classList.contains('x')){api('/api/delete',{url:it.url}).then(loadHistory);}else{document.getElementById('url').value=it.url;play();}};
    el.appendChild(div);
  }
}

async function play(){
  const url=document.getElementById('url').value.trim();
  if(!url)return;
  const sel=document.getElementById('quality');
  await api('/api/stop',{});
  setStatus('جاري التحليل...');
  resumeAt=0;
  const d=await api('/api/resolve',{url,height:sel.dataset.h||''});
  if(d.error){setStatus('❌ '+d.error);return;}
  currentUrl=url;lastTitle=d.title||url;curKind=d.kind;
  // جودات
  sel.innerHTML='<option value="">'+(d.kind==='youtube'?'أفضل جودة':'تلقائي')+'</option>';
  sel.dataset.h='';
  for(const f of (d.formats||[])){const o=document.createElement('option');o.value=f.height;o.textContent=f.label;sel.appendChild(o);}
  document.getElementById('qinfo').textContent=(d.formats&&d.formats.length)?d.formats.length+' جودة':'';
  if(d.resume_pos&&d.duration&&d.resume_pos<d.duration*0.95){resumeAt=d.resume_pos;setStatus(`↩️ متابعة من ${fmtTime(resumeAt)} — ${d.title}`);}
  else setStatus('✅ '+d.title);

  if(d.kind==='youtube'){
    attachHls('/hls/index.m3u8');
  } else {
    detachHls();
    vid.src='/stream?url='+encodeURIComponent(d.stream_url);
    vid.play().catch(()=>{});
  }
  afterStart();
}

let hls=null;
function attachHls(src){
  detachHls();
  if(Hls.isSupported()){hls=new Hls({lowLatencyMode:false});hls.loadSource(src);hls.attachMedia(vid);}
  else{vid.src=src;}
}
function detachHls(){if(hls){hls.destroy();hls=null;}vid.removeAttribute('src');vid.load?.();}

function afterStart(){
  clearInterval(saveTimer);
  // انتظار جهوزية المدى الزمني قبل القفز لموضع المتابعة
  const seek=()=>{
    if(resumeAt>0&&vid.duration&&!isNaN(vid.duration)&&isFinite(vid.duration)){
      if(!seek.tried&&vid.currentTime<1){vid.currentTime=resumeAt;resumeAt=0;seek.tried=true;}
      else if(seek.tried){resumeAt=0;}
    }
  };
  seek.tried=false;
  vid.addEventListener('loadedmetadata',()=>{if(resumeAt>0){vid.currentTime=resumeAt;resumeAt=0;}},{once:true});
  saveTimer=setInterval(async()=>{
    if(currentUrl&&vid.duration&&isFinite(vid.duration)&&vid.duration>0){
      await api('/api/save',{url:currentUrl,title:lastTitle,pos:vid.currentTime,dur:vid.duration});
    }
  },5000);
}

document.getElementById('quality').addEventListener('change',async e=>{
  if(!currentUrl)return;
  e.target.dataset.h=e.target.value;
  const t=vid.currentTime,resumeAtBak=t;
  await play();
  vid.addEventListener('loadedmetadata',()=>{try{vid.currentTime=resumeAtBak;}catch(_){}},{once:true});
});
document.getElementById('url').addEventListener('keydown',e=>{if(e.key==='Enter')play();});
loadHistory();
</script>
</body>
</html>"""


def _kill_ffmpeg():
    global _ffmpeg_proc
    with _ffmpeg_lock:
        if _ffmpeg_proc and _ffmpeg_proc.poll() is None:
            try:
                _ffmpeg_proc.terminate()
                _ffmpeg_proc.wait(timeout=5)
            except Exception:
                try:
                    _ffmpeg_proc.kill()
                except Exception:
                    pass
        _ffmpeg_proc = None


def start_hls(video_url, audio_url):
    """يشغّل ffmpeg يدمج فيديو+صوت ويطلع HLS محلي."""
    _kill_ffmpeg()
    if os.path.isdir(HLS_DIR):
        shutil.rmtree(HLS_DIR, ignore_errors=True)
    os.makedirs(HLS_DIR, exist_ok=True)
    out = os.path.join(HLS_DIR, "index.m3u8")
    cmd = [
        FFMPEG, "-y", "-loglevel", "error",
        "-i", video_url,
    ]
    if audio_url:
        cmd += ["-i", audio_url]
    cmd += [
        "-c:v", "copy",
        "-c:a", "aac" if audio_url else "copy",
        "-movflags", "+faststart",
        "-f", "hls",
        "-hls_time", "4",
        "-hls_list_size", "8",
        "-hls_flags", "delete_segments+independent_segments",
        "-hls_segment_filename", os.path.join(HLS_DIR, "seg_%05d.ts"),
        out,
    ]
    global _ffmpeg_proc
    with _ffmpeg_lock:
        _ffmpeg_proc = subprocess.Popen(
            cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _json(self, obj, code=200):
        data = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _page(self):
        data = PAGE.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def _body(self):
        n = int(self.headers.get("Content-Length") or 0)
        if not n:
            return {}
        try:
            return json.loads(self.rfile.read(n).decode("utf-8"))
        except Exception:
            return {}

    # ---------- resolve ----------
    def resolve(self, url, height=""):
        cmd = YTDLP + ["-J", "--no-playlist", "--no-warnings", url]
        try:
            out = subprocess.run(cmd, capture_output=True, text=True, timeout=120,
                                 encoding="utf-8", errors="replace",
                                 creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0)
        except subprocess.TimeoutExpired:
            return {"error": "انتهت المهلة أثناء تحليل الرابط"}
        if out.returncode != 0 or not out.stdout.strip():
            errs = (out.stderr or "").strip().splitlines()
            return {"error": errs[-1] if errs else "تعذر تحليل الرابط"}
        try:
            info = json.loads(out.stdout)
        except Exception:
            return {"error": "رد غير مفهوم من المحلل"}

        title = info.get("title") or url
        duration = info.get("duration") or 0
        extractor = info.get("extractor_key") or ""
        fmts = info.get("formats") or []

        if extractor.lower() == "youtube":
            # أفضل فيديو (يفضّل avc1 للتوافق مع HLS في المتصفح) + أفضل صوت
            def pick_video(hmax):
                cands = [f for f in fmts
                         if f.get("vcodec") not in (None, "none")
                         and f.get("acodec") in (None, "none")
                         and f.get("protocol", "") in ("https", "http")
                         and f.get("ext") in ("mp4", "webm")
                         and (not hmax or (f.get("height") or 0) <= int(hmax))]
                if not cands:
                    cands = [f for f in fmts
                             if f.get("vcodec") not in (None, "none")
                             and f.get("acodec") in (None, "none")
                             and (f.get("url"))
                             and (not hmax or (f.get("height") or 0) <= int(hmax))]
                if not cands:
                    return None
                avc = [f for f in cands if str(f.get("vcodec", "")).startswith("avc1")]
                pool = avc or cands
                return max(pool, key=lambda f: (f.get("height") or 0, f.get("tbr") or 0))

            va = pick_video(height or None)
            ac = None
            acands = [f for f in fmts if f.get("acodec") not in (None, "none")
                      and f.get("vcodec") in (None, "none") and f.get("url")]
            if acands:
                ac = max(acands, key=lambda f: (f.get("abr") or 0))
            if not va or not va.get("url"):
                return {"error": "ما لقيت مقطع فيديو مناسب"}

            heights = sorted({f.get("height") for f in fmts
                              if f.get("vcodec") not in (None, "none")
                              and f.get("acodec") in (None, "none")
                              and f.get("height")}, reverse=True)
            formats = [{"height": h, "label": f"{h}p"} for h in heights][:12]

            start_hls(va["url"], ac["url"] if ac else None)
            return {"kind": "youtube", "title": title, "duration": duration,
                    "formats": formats, "resume_pos": self._pos(url)}

        # غير يوتيوب: ابحث عن رابط مدمج (فيديو+صوت) أو HLS
        def has_audio(f):
            return f.get("acodec") not in (None, "none")

        prog = [f for f in fmts if f.get("url") and has_audio(f)
                and f.get("vcodec") not in (None, "none")]
        if prog:
            best = max(prog, key=lambda f: (f.get("height") or 0, f.get("tbr") or 0))
            formats = []
            seen = set()
            for f in sorted(prog, key=lambda x: -(x.get("height") or 0)):
                h = f.get("height") or 0
                if h in seen:
                    continue
                seen.add(h)
                formats.append({"height": h, "label": f"{h}p"})
            return {"kind": "direct", "title": title, "duration": duration,
                    "stream_url": best["url"], "formats": formats[:12],
                    "resume_pos": self._pos(url)}

        if info.get("url"):
            return {"kind": "direct", "title": title, "duration": duration,
                    "stream_url": info["url"], "formats": [],
                    "resume_pos": self._pos(url)}

        return {"error": "ما قدرت أستخرج رابط تشغيل من هذا الموقع"}

    def _load_state(self):
        try:
            with open(STATE_FILE, encoding="utf-8") as fh:
                return json.load(fh)
        except Exception:
            return {}

    def _pos(self, url):
        st = self._load_state().get("positions", {})
        return st.get(url, {}).get("pos", 0)

    # ---------- HTTP ----------
    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/":
            return self._page()
        if parsed.path.startswith("/hls/"):
            return self.serve_hls(parsed.path[len("/hls/"):])
        if parsed.path == "/stream":
            target = urllib.parse.parse_qs(parsed.query).get("url", [""])[0]
            return self.proxy_stream(target)
        self.send_error(404)

    def serve_hls(self, name):
        name = os.path.basename(name)
        fp = os.path.join(HLS_DIR, name)
        if not os.path.isfile(fp):
            self.send_error(404)
            return
        ctype = "application/vnd.apple.mpegurl" if name.endswith(".m3u8") else "video/mp2t"
        try:
            with open(fp, "rb") as fh:
                data = fh.read()
        except OSError:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def proxy_stream(self, target):
        if not target:
            self.send_error(400)
            return
        headers = {"User-Agent": "VLC/3.0.0"}
        rng = self.headers.get("Range")
        if rng:
            headers["Range"] = rng
        req = urllib.request.Request(target, headers=headers)
        try:
            up = urllib.request.urlopen(req, timeout=30)
        except Exception as e:
            self.send_error(502, str(e))
            return
        self.close_connection = True
        self.send_response(up.status)
        sent_ct = False
        for h in ("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges"):
            v = up.headers.get(h)
            if v:
                self.send_header(h, v)
                if h == "Content-Type":
                    sent_ct = True
        if not sent_ct:
            self.send_header("Content-Type", "video/mp4")
        if not up.headers.get("Accept-Ranges"):
            self.send_header("Accept-Ranges", "bytes")
        self.end_headers()
        try:
            while True:
                chunk = up.read(64 * 1024)
                if not chunk:
                    break
                self.wfile.write(chunk)
        except Exception:
            pass

    def do_POST(self):
        body = self._body()
        if self.path == "/api/resolve":
            return self._json(self.resolve(body.get("url", ""), body.get("height") or ""))
        if self.path == "/api/save":
            st = self._load_state()
            rec = st.setdefault("positions", {}).setdefault(body["url"], {})
            rec.update({"title": body.get("title") or body["url"],
                        "pos": body.get("pos", 0), "dur": body.get("dur", 0)})
            if rec["dur"]:
                rec["pct"] = round(rec["pos"] / rec["dur"] * 100, 1)
            with open(STATE_FILE, "w", encoding="utf-8") as fh:
                json.dump(st, fh, ensure_ascii=False, indent=1)
            return self._json({"ok": True})
        if self.path == "/api/history":
            items = [{"url": u, "title": r.get("title"), "pos": r.get("pos"),
                      "dur": r.get("dur"), "pct": r.get("pct", 0)}
                     for u, r in self._load_state().get("positions", {}).items()
                     if r.get("pct", 0) < 97]
            items.sort(key=lambda x: -(x.get("dur") or 0))
            return self._json({"items": items})
        if self.path == "/api/delete":
            st = self._load_state()
            st.get("positions", {}).pop(body.get("url"), None)
            with open(STATE_FILE, "w", encoding="utf-8") as fh:
                json.dump(st, fh, ensure_ascii=False)
            return self._json({"ok": True})
        if self.path == "/api/stop":
            _kill_ffmpeg()
            return self._json({"ok": True})
        return self._json({"error": "unknown"}, 404)


def main():
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)

    def bye(*_):
        _kill_ffmpeg()
        os._exit(0)

    signal.signal(signal.SIGINT, bye)
    signal.signal(signal.SIGTERM, bye)
    print(f"MyPlyr Desktop running at http://127.0.0.1:{PORT}")
    threading.Timer(0.6, lambda: webbrowser.open(f"http://127.0.0.1:{PORT}")).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        bye()


if __name__ == "__main__":
    main()
