/* ClipVerse -> Mux.
   POST {idToken, title}  : checks the Firebase login, creates a Mux direct upload and returns {uploadId, url}
                            (the Mux secret never leaves this server).
   GET  ?status=<uploadId>: returns {playbackId, done, error} once Mux has made the video from the upload.
   Needs the Vercel environment variables MUX_TOKEN_ID and MUX_TOKEN_SECRET (Mux dashboard > Settings > API Access Tokens). */
const FB_KEY = "AIzaSyDTojXopKRBdTGrTPzCXzpjvKIgeSdEBMo";
const API = "https://api.mux.com/video/v1";
const send = (res, code, obj) => { res.statusCode = code; res.setHeader("Content-Type", "application/json"); res.setHeader("Cache-Control", "no-store"); res.end(JSON.stringify(obj)); };

module.exports = async (req, res) => {
  const ID = process.env.MUX_TOKEN_ID, SECRET = process.env.MUX_TOKEN_SECRET;
  if (!ID || !SECRET) return send(res, 500, { message: "Video storage is not set up yet (MUX_TOKEN_ID / MUX_TOKEN_SECRET missing)." });
  const auth = "Basic " + Buffer.from(ID + ":" + SECRET).toString("base64");
  const mux = (path, opt) => fetch(API + path, Object.assign({ headers: { Authorization: auth, "Content-Type": "application/json" } }, opt || {}));
  try {
    if (req.method === "GET") {
      const id = String((req.query && req.query.status) || "");
      if (!/^[A-Za-z0-9]{10,80}$/.test(id)) return send(res, 400, { message: "bad id" });
      const u = await mux("/uploads/" + id);
      if (!u.ok) return send(res, u.status === 404 ? 404 : 502, { message: "status unavailable" });
      const uj = (await u.json()).data || {};
      if (uj.status === "errored" || uj.status === "cancelled" || uj.status === "timed_out") return send(res, 200, { error: true });
      if (!uj.asset_id) return send(res, 200, { done: false });
      const a = await mux("/assets/" + uj.asset_id);
      if (!a.ok) return send(res, 200, { done: false });
      const aj = (await a.json()).data || {};
      const pid = aj.playback_ids && aj.playback_ids[0] && aj.playback_ids[0].id;
      return send(res, 200, { playbackId: pid || "", done: aj.status === "ready", error: aj.status === "errored" });
    }
    if (req.method !== "POST") return send(res, 405, { message: "POST only" });
    let b = req.body; if (typeof b === "string") { try { b = JSON.parse(b); } catch (e) { b = {}; } } b = b || {};
    const idToken = String(b.idToken || ""); if (!idToken) return send(res, 401, { message: "Please log in again." });
    const lk = await fetch("https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + FB_KEY, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ idToken }) });
    const lj = await lk.json().catch(() => ({}));
    if (!lk.ok || !lj.users || !lj.users[0]) return send(res, 401, { message: "Please log in again." });
    const uid = String(lj.users[0].localId || "").slice(0, 60);
    const r = await mux("/uploads", {
      method: "POST",
      body: JSON.stringify({
        cors_origin: "*",
        timeout: 21600,
        new_asset_settings: { playback_policy: ["public"], video_quality: "basic", passthrough: uid }
      })
    });
    const rj = await r.json().catch(() => ({}));
    const d = rj.data || {};
    if (!r.ok || !d.id || !d.url) {
      const m = (rj.error && (rj.error.messages || [rj.error.message]).join(" ")) || "";
      return send(res, 502, { message: "Could not start the upload (" + r.status + ") " + m });
    }
    return send(res, 200, { uploadId: d.id, url: d.url });
  } catch (e) { return send(res, 500, { message: "Server error" }); }
};
