# Desk Browser (Android, Kotlin + XML)

Chrome-desktop style browser. Engine: GeckoView (Firefox's engine), not Android WebView.

## APK kaise banayein (sirf phone se, GitHub par)
1. github.com par naya repository banayein (Public ya Private).
2. "Add file > Upload files" se **DeskBrowser.zip** upload karein (zip ko kholna nahi).
3. "Add file > Create new file" -> naam likhein: `.github/workflows/build-apk.yml`
   -> build-apk.yml ka poora text paste karein -> Commit.
4. "Actions" tab kholein -> "Build APK" chalega (5-8 minute).
5. Green tick ke baad run kholein -> neeche "Artifacts" -> **DeskBrowser-APK** download -> zip kholein -> APK install.

Android Studio ho to: folder open karein aur Run dabayein.

## Features
Tabs (+, X, switch, count), Back/Forward/Reload/Stop, progress bar, address bar (search ya URL),
Desktop site toggle + Force Desktop (always ON) + landscape, file upload (APK/image/any file),
downloads (progress list + Downloads folder, blob/data files bhi), history, bookmarks (star),
incognito (purple, history save nahi), settings (cache, cookies, JavaScript, text size, theme),
long-press link menu, share (WhatsApp/Messenger), zoom, fullscreen video, portrait + landscape.

## Version 3.1.2 / 3.2.0 (naye features)
- **Passwords**: sign-in ke baad "Save password?" poochta hai; agli baar fill hota hai (sirf https par).
  Passwords Android Keystore (AES-GCM) se encrypted hain. Dekhne/copy karne se pehle phone ka screen lock (fingerprint/PIN) maangta hai.
  Incognito tab mein kuch save/fill nahi hota. Menu -> Passwords.
- **Tab groups**: tab ko long-press -> "Add to group". Rang aur naam, restart ke baad bhi yaad rehte hain.
- **Privacy & security** (Menu): HTTPS-only mode, Secure DNS (Cloudflare / Google / Quad9), Pull-to-refresh (beta, default OFF).
  HTTPS-only aur Secure DNS ke liye browser restart hota hai (engine inhein sirf start par padhta hai).
- **Bookmarks import/export** (standard HTML file: Chrome/Firefox/Edge se compatible).
- **Encrypted backup/restore**: bookmarks + history + (chahein to) passwords, ek file mein, passphrase se. File Google Drive wagaira
  mein save kar sakte hain. Yeh manual hai, automatic cloud sync nahi (uske liye server chahiye).
- **Screenshot** (Menu -> Screenshot): Pictures/RayanBrowser mein save.
- **Tez history/bookmarks**: lists memory mein rehti hain aur disk par ek sath likhi jati hain (har page par poori list dobara nahi likhi jati).
- **Low memory**: phone ki memory kam ho to purane tabs so jate hain (page dobara kholne par reload hota hai).

Tests: `app/src/test-js/t_pass.js` password script ko asli Chromium mein mock page par chalata hai.

Note 3.1.2: page view ab bilkul pehle jaisa seedha hai (koi extra layer nahi). Pull-to-refresh ON karne par hi touch/scroll watcher lagta hai.
Folder upload: chhota folder pehle app mein copy hota hai (400 files / 200 MB tak), bada folder engine khud parhta hai.

## Version 3.2.0 (video player + tez loading)
- **Full screen video controls**: right half slide up/down = volume, left half = brightness, slide sideways = jump in the video,
  double tap left/right = 10 sec back/forward. Top right buttons: turn screen (landscape/portrait) and speed (1x, 1.5x, 2x, 0.5x).
  Bottom and top edge are left to the page's own player bar. Works on YouTube too. Privacy & security menu switches them off.
- **Auto landscape**: a wide video that goes full screen turns the phone to landscape by itself.
- **Loading speed**: engine settings for more parallel requests, bigger network buffers, connection prediction, and video that
  resumes sooner (see Engine.zoomConfig). Phone par naapna (measure) nahi hua.
- The page's touch listener is now one place (MainActivity.updateTouchWatch): video button after tap, pull to refresh, video controls.
- Tests: `app/src/test-js/t_vctl.js`.
