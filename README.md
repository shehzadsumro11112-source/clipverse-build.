# Desk Browser (Android, Kotlin + XML)

Chrome-desktop style browser (Android WebView = Chrome engine).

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
