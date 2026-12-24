"""Small test website used by ci/run.py (the phone reaches it at http://localhost:8123 through "adb reverse").

It has pages that upload files and folders, links that download files in every way a real site does it, and
it remembers exactly what it received, so a test never has to believe what the screen says.
"""
import hashlib
import io
import json
import struct
import threading
import time
import urllib.parse
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = 8123
logs = []            # what the pages said, in order
uploads = []         # {"path", "size", "sha", "type"}
requests = []        # (path, Range header) of every file request
dropped = {}         # how often a "drop" address was already cut
hits = {}            # how often every page was asked for
lock = threading.Lock()


def blob(name: str, size: int) -> bytes:
    """the same bytes every time for the same name and size"""
    seed = hashlib.sha256(name.encode()).digest()
    block = b"".join(hashlib.sha256(seed + struct.pack(">I", i)).digest() for i in range(2048))   # 64 KB
    out = bytearray()
    n = 0
    while len(out) < size:
        out += struct.pack(">Q", n) + block
        n += 1
    return bytes(out[:size])


_cache = {}


def file_bytes(name: str, size: int) -> bytes:
    k = (name, size)
    if k not in _cache:
        _cache[k] = blob(name, size)
    return _cache[k]


def png(w: int, h: int, rgb) -> bytes:
    raw = b"".join(b"\0" + bytes(rgb) * w for _ in range(h))

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + \
        chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")


HEAD = """<!doctype html><html><head><meta charset=utf-8><meta name=viewport content="width=device-width,initial-scale=1">
<title>%s</title><link rel=icon type=image/png href="/icon-%s.png"><style>body{font:18px sans-serif;margin:16px}
button,a.b{display:block;width:100%%;box-sizing:border-box;margin:10px 0;padding:14px;font:18px sans-serif;border:1px solid #888;
border-radius:8px;background:#eee;color:#000;text-decoration:none;text-align:center}#s{padding:10px;background:#ffd}</style></head><body>
<script>const say=m=>{const e=document.getElementById('s');if(e)e.textContent=m;fetch('/log',{method:'POST',body:m,keepalive:true})}</script>"""

FOLDER = HEAD % ("Folder test", "red") + """
<button id=b>PICK FOLDER</button><button id=k>COUNT CLICKS</button><div id=s>idle</div><script>
let n=0;k.onclick=()=>say('CLICK '+(++n));
b.onclick=()=>{const i=document.createElement('input');i.type='file';i.webkitdirectory=true;i.multiple=true;
 i.addEventListener('cancel',()=>say('CANCEL'));
 i.addEventListener('change',async()=>{say('CHANGE '+i.files.length);let bad=0;
  for(const f of i.files){try{const a=await f.arrayBuffer(),c=await f.arrayBuffer();if(a.byteLength!==c.byteLength||a.byteLength!==f.size)bad++;
   await fetch('/up',{method:'POST',headers:{'X-Path':encodeURIComponent(f.webkitRelativePath||f.name),'X-Type':f.type||''},body:f});}
   catch(e){bad++;await fetch('/log',{method:'POST',body:'READ ERROR '+(f.webkitRelativePath||f.name)+' '+e});}}
  say('DONE '+i.files.length+' bad '+bad);});i.click();};
</script></body></html>"""

FILES = HEAD % ("File test", "blue") + """
<button onclick="one.click()">PICK ONE</button><button onclick="many.click()">PICK MANY</button>
<button onclick="pic.click()">PICK PICTURE</button><button onclick="apk.click()">PICK APK</button>
<input type=file id=one hidden><input type=file id=many multiple hidden><input type=file id=pic accept="image/*" hidden>
<input type=file id=apk accept=".apk,.aab" hidden><div id=s>idle</div><script>
for(const i of [one,many,pic,apk])i.addEventListener('change',async()=>{say('CHANGE '+i.files.length);
 for(const f of i.files){try{await fetch('/up',{method:'POST',headers:{'X-Path':encodeURIComponent(f.name),'X-Type':f.type||''},body:f});}
  catch(e){say('READ ERROR '+f.name+' '+e)}} say('DONE '+i.files.length);i.value='';});
for(const i of [one,many,pic,apk])i.addEventListener('cancel',()=>say('CANCEL'));
</script></body></html>"""

DL = HEAD % ("Download test", "green") + """
<a class=b href="/f/plain.apk?size=300000">DL PLAIN</a>
<a class=b target=_blank href="/f/newtab.aab?size=400000">DL NEWTAB</a>
<a class=b href="/r/redirect.apk?size=500000">DL REDIRECT</a>
<a class=b href="/f/inline.txt?size=1500&inline=1" download="saved-name.txt">DL ATTR</a>
<button onclick="window.open('/f/opened.zip?size=250000')">DL WINDOW</button>
<button id=bb>DL BIG BLOB</button><button id=bl>DL BLOB</button><button id=da>DL DATA</button>
<form method=post action="/f/posted.bin?size=120000"><button>DL POST</button></form>
<a class=b href="/f/chunked.apk?size=700000&chunked=1">DL CHUNKED</a>
<a class=b href="/f/%D8%A7%D8%B1%D8%AF%D9%88%20file.pdf?size=9000">DL URDU</a>
<a class=b href="/f/noext?size=5000&type=application/vnd.android.package-archive">DL NOEXT</a>
<a class=b href="/f/plain.apk?size=300000">DL AGAIN</a>
<div id=s>idle</div><script>
bl.onclick=()=>{const u=new Uint8Array(800000);for(let i=0;i<u.length;i++)u[i]=(i*7)&255;
 const a=document.createElement('a');a.href=URL.createObjectURL(new Blob([u],{type:'application/octet-stream'}));a.download='from-blob.aab';
 document.body.appendChild(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(a.href),4000);};
// how web apps give a big file: it is put together in the page and its address is taken back at once
bb.onclick=()=>{const k=new Uint8Array(1<<20);for(let i=0;i<k.length;i++)k[i]=(i*31+(i>>8))&255;const parts=[];for(let j=0;j<64;j++)parts.push(k);
 const a=document.createElement('a');a.href=URL.createObjectURL(new Blob(parts,{type:'application/vnd.android.package-archive'}));a.download='big-blob.apk';
 a.click();URL.revokeObjectURL(a.href);};
da.onclick=()=>{const a=document.createElement('a');a.href='data:text/csv;charset=utf-8,'+encodeURIComponent('a,b\\n1,2\\n');a.download='table.csv';a.click();};
</script></body></html>"""

BIG = HEAD % ("Big download test", "green") + """
<a class=b href="/f/big.apk?size=60000000&rate=2000000&range=1">BIG SLOW</a>
<a class=b href="/f/cut.aab?size=30000000&rate=4000000&range=1&drop=9000000">BIG CUT</a>
<a class=b href="/f/nocut.aab?size=16000000&rate=4000000&drop=5000000">BIG CUT NORANGE</a>
<a class=b href="/f/pause.apk?size=40000000&rate=2000000&range=1">BIG PAUSE</a>
<a class=b href="/f/cancel.apk?size=40000000&rate=1000000&range=1">BIG CANCEL</a>
<div id=s>idle</div></body></html>"""


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def send(self, code, body, ctype="text/html; charset=utf-8", extra=None):
        if isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def do_HEAD(self):
        self.do_GET()

    def do_GET(self):
        u = urllib.parse.urlsplit(self.path)
        q = dict(urllib.parse.parse_qsl(u.query))
        p = urllib.parse.unquote(u.path)
        with lock:
            hits[p] = hits.get(p, 0) + 1
        try:
            if p in PAGES:
                return self.send(200, PAGES[p])
            if p.startswith("/icon-") and p.endswith(".png"):
                rgb = {"red": (220, 40, 40), "blue": (40, 80, 220), "green": (20, 150, 60), "gold": (220, 170, 20)}.get(p[6:-4], (90, 90, 90))
                return self.send(200, png(64, 64, rgb), "image/png")
            if p == "/favicon.ico":
                return self.send(404, "none", "text/plain")
            if p.startswith("/pic-"):
                return self.send(200, png(900, 500, (90, 160, 210)), "image/png")
            if p.startswith("/r/"):
                return self.send(302, "", "text/plain", {"Location": "/f/" + urllib.parse.quote(p[3:]) + "?" + u.query})
            if p.startswith("/f/"):
                return self.file(p[3:], q)
            if p.startswith("/media/"):
                return self.media(p[7:])
            if p.startswith("/page/"):
                n = p[6:]
                return self.send(200, HEAD % ("Page " + n, "gold") + "<h2>Page %s</h2><a class=b href='/page/%s1'>NEXT %s</a>"
                                 "<a class=b target=_blank href='/page/new%s'>NEWTAB %s</a><p>%s</p></body></html>" % (n, n, n, n, n, "text " * 900))
            return self.send(404, "<h1>404</h1>")
        except (BrokenPipeError, ConnectionResetError):
            pass

    def media(self, name):
        """the test videos in ci/media, in pieces when the player asks for pieces"""
        import os
        f = os.path.join(os.path.dirname(os.path.abspath(__file__)), "media", os.path.basename(name))
        if not os.path.isfile(f):
            return self.send(404, "none", "text/plain")
        with open(f, "rb") as h:
            data = h.read()
        ctype = {"mp4": "video/mp4", "m3u8": "application/vnd.apple.mpegurl", "ts": "video/mp2t", "js": "text/javascript"}.get(name.rsplit(".", 1)[-1], "application/octet-stream")
        rng = self.headers.get("Range") or ""
        if not rng.startswith("bytes="):
            return self.send(200, data, ctype, {"Accept-Ranges": "bytes"})
        a, _, b = rng[6:].partition("-")
        start = int(a or 0)
        end = min(int(b) if b else len(data) - 1, len(data) - 1)
        if start > end:
            return self.send(416, "", "text/plain", {"Content-Range": "bytes */%d" % len(data)})
        self.send(206, data[start:end + 1], ctype, {"Accept-Ranges": "bytes", "Content-Range": "bytes %d-%d/%d" % (start, end, len(data))})

    def file(self, name, q):
        size = int(q.get("size", 1000))
        rate = int(q.get("rate", 0))
        data = file_bytes(name, size)
        start = 0
        rng = self.headers.get("Range")
        with lock:
            requests.append((name, rng))
        code = 200
        if rng and q.get("range") == "1" and rng.startswith("bytes="):
            start = int(rng[6:].split("-")[0] or 0)
            code = 206 if start else 200
            if start >= size:
                return self.send(416, "", "text/plain", {"Content-Range": "bytes */%d" % size})
        self.send_response(code)
        ctype = q.get("type") or ("text/plain" if q.get("inline") else "application/octet-stream")
        self.send_header("Content-Type", ctype)
        if not q.get("inline"):
            ascii_name = name.encode("ascii", "ignore").decode() or "file"
            self.send_header("Content-Disposition", "attachment; filename=\"%s\"; filename*=UTF-8''%s" % (ascii_name, urllib.parse.quote(name)))
        if q.get("range") == "1":
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("ETag", '"%s-%d"' % (hashlib.md5(name.encode()).hexdigest()[:8], size))
        if code == 206:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (start, size - 1, size))
        chunked = q.get("chunked") == "1"
        if chunked:
            self.send_header("Transfer-Encoding", "chunked")
        else:
            self.send_header("Content-Length", str(size - start))
        self.end_headers()
        if self.command == "HEAD":
            return
        drop = int(q.get("drop", 0))
        cut = False
        if drop:
            with lock:
                cut = dropped.get(name, 0) < 1
                if cut:
                    dropped[name] = 1
        step = 65536 if not rate else max(8192, rate // 20)
        pos = start
        t0 = time.time()
        while pos < size:
            part = data[pos:pos + step]
            if cut and pos - start + len(part) > drop:
                self.wfile.write(part[:max(0, drop - (pos - start))])
                self.wfile.flush()
                self.close_connection = True
                self.connection.close()
                return
            if chunked:
                self.wfile.write(b"%x\r\n" % len(part) + part + b"\r\n")
            else:
                self.wfile.write(part)
            pos += len(part)
            if rate:
                ahead = (pos - start) / rate - (time.time() - t0)
                if ahead > 0:
                    time.sleep(ahead)
        if chunked:
            self.wfile.write(b"0\r\n\r\n")

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        u = urllib.parse.urlsplit(self.path)
        if u.path == "/up":
            h = hashlib.sha256()
            left = n
            while left:
                part = self.rfile.read(min(left, 1 << 20))
                if not part:
                    break
                h.update(part)
                left -= len(part)
            with lock:
                uploads.append({"path": urllib.parse.unquote(self.headers.get("X-Path", "")), "size": n - left,
                                "sha": h.hexdigest(), "type": self.headers.get("X-Type", "")})
            return self.send(200, "ok", "text/plain")
        body = self.rfile.read(n)
        if u.path == "/log":
            with lock:
                logs.append(body.decode("utf-8", "replace"))
            return self.send(200, "ok", "text/plain")
        if u.path == "/signed":
            return self.send(200, HEAD % ("Signed in", "blue") + "<h2>Signed in</h2><div id=s>idle</div></body></html>")
        if u.path.startswith("/f/"):
            q = dict(urllib.parse.parse_qsl(u.query))
            return self.file(urllib.parse.unquote(u.path[3:]), q)
        return self.send(200, "ok", "text/plain")


HOME = HEAD % ("Test home", "gold") + """
<h1>Test home</h1><a class=b href=/folder>Folder</a><a class=b href=/files>Files</a><a class=b href=/dl>Downloads</a>
<a class=b href=/page/A>Page A</a><img src=/pic-1.png width=300 alt="PICTURE ONE"><div id=s>idle</div></body></html>"""

PROMPTS = HEAD % ("Prompt test", "blue") + """
<button onclick="alert('hello from the page');say('ALERT done')">DO ALERT</button>
<button onclick="say('CONFIRM '+confirm('Are you sure?'))">DO CONFIRM</button>
<button onclick="say('PROMPT '+prompt('Your name?','Ali'))">DO PROMPT</button>
<select id=sel aria-label="PLAIN LIST" onchange="say('SELECT '+this.value)" style="font-size:22px"><option>One<option>Two<option>Three</select>
<button onclick="navigator.share?navigator.share({title:'T',url:location.href}).then(()=>say('SHARE ok'),e=>say('SHARE '+e)):say('SHARE none')">DO SHARE</button>
<button onclick="window.print();say('PRINT called')">DO PRINT</button>
<button onclick="navigator.clipboard.writeText('copied text').then(()=>say('COPY ok'),e=>say('COPY '+e))">DO COPY</button>
<button onclick="document.documentElement.requestFullscreen().then(()=>say('FULL ok'),e=>say('FULL '+e))">DO FULL</button>
<input id=t aria-label="TEXT FIELD" placeholder="type here" oninput="say('TYPED '+this.value)" style="font-size:22px"><div id=s>idle</div>
<script>const V0=visualViewport.height;t.onfocus=()=>{let i=0;const q=setInterval(()=>{const r=t.getBoundingClientRect(),v=visualViewport;
const up=v.height<V0-60,seen=r.top>=v.offsetTop-1&&r.bottom<=v.offsetTop+v.height+1;if(!(up&&seen)&&++i<9)return;clearInterval(q);
fetch('/log',{method:'POST',body:'FIELD '+(seen?'seen':'hidden')+' '+Math.round(r.top)+'-'+Math.round(r.bottom)+' in '+Math.round(v.offsetTop)+'+'+Math.round(v.height)+' of '+Math.round(V0)})},1000)}</script></body></html>"""

FRAMED = HEAD % ("Framed test", "blue") + "<p>%s</p>" % ("text " * 420) + """<div id=s>idle</div>
<iframe id=f src="http://127.0.0.1:%d/inner" style="width:100%%;height:150px"></iframe><p>%s</p>
<script>addEventListener('message',e=>{if(e.data=='focus')setTimeout(()=>{const r=f.getBoundingClientRect(),v=visualViewport,m=(r.top+r.bottom)/2;
fetch('/log',{method:'POST',body:'FRAME '+(m>=v.offsetTop&&m<=v.offsetTop+v.height?'seen':'hidden')+' '+Math.round(r.top)+'-'+Math.round(r.bottom)+' in '+Math.round(v.offsetTop)+'+'+Math.round(v.height)})},3500)})</script></body></html>""" % (PORT, "text " * 300)
INNER = HEAD % ("Inner", "blue") + """<label for=q class=b style="display:block">INNER FIELD</label><input id=q style="font-size:22px" onfocus="parent.postMessage('focus','*')"></body></html>"""

LONG = HEAD % ("Long page", "gold") + "<div id=s>idle</div>" + "".join(
    "<p>Paragraph %d. %s</p>" % (i, "Rayan Browser scrolling test text. " * 12) for i in range(120)) + """
<script>let last=0;addEventListener('scroll',()=>{const n=Date.now();if(n-last>400){last=n;fetch('/log',{method:'POST',body:'SCROLL '+Math.round(scrollY)})}})</script></body></html>"""

MORE = HEAD % ("More tests", "red") + """
<input type=date id=d value="2026-12-24" style="font-size:22px" onchange="say('DATE '+this.value)" aria-label="DATE FIELD"><br>
<input type=datetime-local id=dt value="2026-12-24T09:30" style="font-size:22px" onchange="say('DATETIME '+this.value)" aria-label="DATETIME FIELD"><br>
<input type=color id=c value="#ff0000" style="font-size:22px;width:90px;height:50px" onchange="say('COLOR '+this.value)" aria-label="COLOR FIELD"><br>
<select id=g onchange="say('GROUP '+this.value)" style="font-size:22px" aria-label="GROUP LIST"><optgroup label="Fruit"><option>Apple<option>Mango</optgroup><optgroup label="Tree"><option>Oak</optgroup></select>
<button onclick="setTimeout(()=>{const w=window.open('/page/popup');say('POPUP '+(w?'open':'blocked'))},6500)">LATE POPUP</button>
<button onclick="Notification.requestPermission().then(p=>{say('NOTIFY '+p);if(p=='granted'){const n=new Notification('Hello from the site',{body:'A test message'});n.onshow=()=>say('NOTE shown');n.onclick=()=>say('NOTE clicked')}})">DO NOTIFY</button>
<button onclick="navigator.geolocation.getCurrentPosition(p=>say('GEO ok'),e=>say('GEO '+e.code))">DO GEO</button>
<img id=bi width=200 height=120 alt="BLOB PICTURE"><img width=200 height=120 alt="DATA PICTURE" src="DATAPIC">
<a class=b href="tel:+923001234567">CALL LINK</a><a class=b href="/page/L">PLAIN LINK</a>
<div id=s>idle</div><script>fetch('/pic-9.png').then(r=>r.blob()).then(b=>{bi.src=URL.createObjectURL(b)})</script></body></html>"""

PLAYER = """<video id=v controls playsinline preload=metadata style="width:100%%;background:#000" %s></video>
<button onclick="v.muted=false;v.play().then(()=>say('PLAY ok'),e=>say('PLAY '+e))">PLAY VIDEO</button>
<button onclick="v.requestFullscreen().then(()=>say('VFULL ok'),e=>say('VFULL '+e))">VIDEO FULL</button><div id=s>idle</div>
<script>let n=-1;v.ontimeupdate=()=>{const t=Math.floor(v.currentTime);if(t!==n){n=t;fetch('/log',{method:'POST',body:'TIME '+t,keepalive:true})}}</script>"""
VIDEO = HEAD % ("Video test", "red") + PLAYER % 'src="/media/clip.mp4"' + "</body></html>"
STREAM = HEAD % ("Stream test", "red") + PLAYER % "" + """<script src="/media/hls.light.min.js"></script>
<script>if(window.Hls&&Hls.isSupported()){const h=new Hls();h.loadSource('/media/master.m3u8');h.attachMedia(v)}else say('NO HLS')</script></body></html>"""

SILENT = HEAD % ("Silent clip", "red") + """<video id=v autoplay muted loop playsinline src="/media/clip.mp4" style="width:100%%"></video><div id=s>idle</div>
<script>let n=-1;v.ontimeupdate=()=>{const t=Math.floor(v.currentTime);if(t!==n){n=t;fetch('/log',{method:'POST',body:'SILENT '+t,keepalive:true})}}</script></body></html>"""

LOGIN = HEAD % ("Login test", "blue") + """
<form method=post action="/signed"><label class=b style="display:block" for=u>USER NAME</label><input id=u name=user autocomplete=username style="font-size:22px"><br>
<label class=b style="display:block" for=p>PASS WORD</label><input id=p type=password name=pass autocomplete=current-password style="font-size:22px">
<button>SIGN IN</button></form><div id=s>idle</div>
<script>p.oninput=()=>{fetch('/log',{method:'POST',body:'FILLED '+u.value+' '+p.value.length,keepalive:true})}</script></body></html>"""

# typing at full speed: the page tells the text when nothing has changed for a second and a half
TYPE = HEAD % ("Typing test", "gold") + """<textarea id=t rows=3 style="width:100%;font-size:22px" autocapitalize=off></textarea><div id=s>idle</div><script>
// busy=40: every letter keeps the page busy for 40 thousandths of a second, like big web apps do
let w=0;const B=+(new URLSearchParams(location.search).get('busy'))||0;
t.oninput=()=>{const e=performance.now()+B;while(performance.now()<e);clearTimeout(w);w=setTimeout(()=>fetch('/log',{method:'POST',body:'FINAL '+t.value}),2500)};
t.onfocus=()=>fetch('/log',{method:'POST',body:'FOCUS'})</script></body></html>"""

# fields that change what is typed, like real forms do
HARD = HEAD % ("Hard fields", "tomato") + """<style>#t{display:block;width:100%;font-size:22px;min-height:80px;border:1px solid gray}</style><div id=h></div><div id=s>idle</div><script>
const q=new URLSearchParams(location.search),B=+q.get('busy')||0,k=q.get('f');let w=0;const tags=[];
h.innerHTML={noz:'<input id=t autocapitalize=off>',five:'<input id=t maxlength=5 autocapitalize=off>',four:'<input id=t autocapitalize=off>',
 tags:'<input id=t autocapitalize=off>',lines:'<textarea id=t rows=4 autocapitalize=off></textarea>',rich:'<div id=t contenteditable=true autocapitalize=off></div>',
 digits:'<input id=t type=tel>',auto:'<input id=t autocapitalize=off>',stall:'<textarea id=t rows=3 autocapitalize=off></textarea>',
 send:'<input id=t autocapitalize=off><button id=go class=b style="width:100%">SEND NOW</button>'}[k];
let slept=0,a0=0;
if(k=='send')document.getElementById('go').onclick=()=>{fetch('/log',{method:'POST',body:'FINAL '+t.value});t.value=''};
const t=document.getElementById('t');
t.addEventListener('input',()=>{const e=performance.now()+(k=='stall'&&!slept?3000:B);slept=1;while(performance.now()<e);
 if(k=='send')return;
 const v=t.value;
 if(k=='noz'&&/z/.test(v))t.value=v.replace(/z/g,'');
 if(k=='four'||k=='digits'){const n=v.replace(/ /g,'').replace(/(.{4})(?=.)/g,'$1 ');if(n!=v)t.value=n}
 if(k=='tags'&&/ $/.test(v)){tags.push(v.trim());t.value=''}
 if(k=='auto'){clearTimeout(a0);if(v)a0=setTimeout(()=>{tags.push(t.value);t.value=''},700)}
 clearTimeout(w);w=setTimeout(()=>fetch('/log',{method:'POST',body:'FINAL '+(k=='tags'||k=='auto'?tags.join('|')+'>':'')+(k=='rich'?t.innerText:t.value).replace(/\\n/g,'/')}),3000)});
t.onfocus=()=>fetch('/log',{method:'POST',body:'FOCUS'})</script></body></html>"""

# a website that uses the camera and the microphone
CAM = HEAD % ("Camera test", "navy") + """
<button onclick="go({video:true,audio:true})">CAM MIC</button><button onclick="go({video:true})">CAM ONLY</button>
<button onclick="go({video:{facingMode:'environment'}})">CAM BACK</button><button onclick="go({video:{facingMode:'user'}})">CAM FRONT</button>
<button onclick="go({audio:true})">MIC ONLY</button><button onclick="rec()">RECORD</button><button onclick="off();say('OFF')">CAM OFF</button>
<label class=b style="display:block" for=ph>TAKE PHOTO</label><input id=ph type=file accept="image/*" capture="environment" onchange="const f=this.files[0];f&&say('PHOTO '+f.size+' '+f.type+' '+f.name)">
<video id=v autoplay playsinline muted style="width:50%"></video><div id=s>idle</div>
<script>let st=null;function off(){st&&st.getTracks().forEach(t=>t.stop());st=null;v.srcObject=null}
async function go(c){off();try{st=await navigator.mediaDevices.getUserMedia(c);const k=st.getTracks().map(t=>t.kind+':'+t.readyState).join(' '),vt=st.getVideoTracks()[0];
if(!vt){say('CAM ok '+k);return}
v.srcObject=st;await v.play();setTimeout(()=>{const q=document.createElement('canvas');q.width=64;q.height=48;const x=q.getContext('2d');x.drawImage(v,0,0,64,48);
const p=x.getImageData(0,0,64,48).data;let a=999,b=0;for(let i=0;i<p.length;i+=4){const l=p[i]+p[i+1]+p[i+2];a=Math.min(a,l);b=Math.max(b,l)}
say('CAM ok '+v.videoWidth+'x'+v.videoHeight+' light '+a+'-'+b+' '+k+' '+(vt.getSettings().facingMode||'?')+' '+vt.label)},3000)}catch(e){say('CAM '+e.name+' '+e.message)}}
function rec(){const r=new MediaRecorder(st),c=[];r.ondataavailable=e=>c.push(e.data);r.onstop=()=>{const b=new Blob(c,{type:r.mimeType});say('REC '+b.size+' '+b.type)};r.start();setTimeout(()=>r.stop(),3000)}
</script></body></html>"""

PAGES = {"/cam": CAM, "/type": TYPE, "/hard": HARD, "/framed": FRAMED, "/inner": INNER, "/login": LOGIN, "/silent": SILENT.replace("%%", "%"), "/video": VIDEO, "/hls": STREAM, "/": HOME, "/more": MORE, "/folder": FOLDER, "/files": FILES, "/dl": DL, "/big": BIG, "/prompts": PROMPTS, "/long": LONG}


def start():
    import base64
    PAGES["/more"] = PAGES["/more"].replace("DATAPIC", "data:image/png;base64," + base64.b64encode(png(300, 180, (30, 160, 90))).decode())
    s = ThreadingHTTPServer(("0.0.0.0", PORT), Handler)
    s.daemon_threads = True
    threading.Thread(target=s.serve_forever, daemon=True).start()
    # the same pages over https:// with a certificate nobody knows (port + 1)
    try:
        import os
        import ssl
        import subprocess
        import tempfile
        d = tempfile.mkdtemp()
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", d + "/k.pem", "-out", d + "/c.pem", "-days", "30",
                        "-subj", "/CN=wrong.example/O=Test"], check=True, capture_output=True)
        t = ThreadingHTTPServer(("0.0.0.0", PORT + 1), Handler)
        t.daemon_threads = True
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(os.path.join(d, "c.pem"), os.path.join(d, "k.pem"))
        t.socket = ctx.wrap_socket(t.socket, server_side=True)
        threading.Thread(target=t.serve_forever, daemon=True).start()
    except Exception as e:
        print("no https test server:", e)
    return s


if __name__ == "__main__":
    start()
    print("http://localhost:%d" % PORT)
    while True:
        time.sleep(60)
