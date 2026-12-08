# ClipVerse Native (Hybrid) - FINAL 1G (Play Store)
Package: com.clipverse.app | versionCode 1 | versionName 1.0
Isme: 1A (skeleton, theme, bottom bar) + 1B (Login, Profile) + 1C (native Shorts feed) + 1D (Upload) + 1E (Premium Profile, comments likhna) + 1F (Home + Long videos player) + 1G (Play Store ready).
google-services.json is ZIP me JAAN BOOJH KAR NAHI hai - tum apni nayi file daaloge (Step 2).

## 1. PC par kholna
1. Android Studio (latest stable) install karo.
2. ZIP extract karo. Android Studio > Open > folder **ClipVerse-Native** > "Trust project".
3. **Pehle** apni google-services.json yahan rakho: `ClipVerse-Native/app/google-services.json`
   (Firebase Console > Project settings > Your apps > com.clipverse.app > Download google-services.json).
4. File > Sync Project with Gradle Files. Pehli sync 5-15 minute leti hai (internet chahiye).
   Agar Android Studio AGP upgrade poochhe to "Upgrade" ya ignore, dono theek.
5. Phone USB se lagao (USB debugging ON) ya emulator chalao, green Run button dabao.
   Agar build error aaye to poora error text / screenshot bhej do.

## 2. SHA-1 nikalna aur Firebase me daalna (Google login ke liye)
Email login SHA-1 ke bina chalta hai. Google login ke liye zaroori hai.
1. Android Studio: right side **Gradle** panel > ClipVerse > app > Tasks > android > **signingReport** (double click).
   Neeche Run window me variant **debug** ka **SHA-1** copy karo.
   (Ya terminal: `keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -alias androiddebugkey -storepass android -keypass android`)
2. Firebase Console > Project settings (gear) > Your apps > com.clipverse.app > **Add fingerprint** > SHA-1 paste > Save.
3. Firebase me abhi NAYI google-services.json dobara download karo aur app/ me purani ki jagah rakho.
4. Sync + Run dobara.
5. Authentication > Sign-in method me **Email/Password** aur **Google** dono Enabled hon.
6. Play Store wali build ke liye baad me Play Console > App integrity > App signing ka SHA-1 bhi isi tarah add karna.

## 3. Pehle ye test karo (is order me)
1. **Login:** Profile tab > Log in / Sign up. Email se account banao, phir logout, phir Continue with Google. Profile me naam + photo dikhna chahiye.
2. **Swipe:** Shorts tab: pehla video turant chale. Upar-neeche swipe se next/previous, black screen nahi. Tap = pause/play.
3. **Like:** double tap (heart animation) aur Like button. Logout hone par Login screen khulni chahiye. Firebase me video ke `likedBy` me tumhara uid aana chahiye.
4. **Comment:** Comment button se purane comments ki list khule (abhi sirf padhna; likhna 1D me).
5. **Share:** Share button se Android share sheet khule, link `https://clipverse.click/s/<id>`.
6. **Follow:** doosre user ki video par Follow > "Following". (Website me follow uid se save hota hai - dobara check kar lena.)
7. Bunny wali aur purani Oracle wali, dono video test karo. App background me bhej kar wapas aao: video ruke aur wapas chale.

## Notes
- Code abhi tak kisi machine par compile nahi hua; pehli build me error aaye to bhej do.
- Home / Upload / Search / Notifications / Settings abhi "Coming soon" hain, "Open ClipVerse web" se purani web app khulti hai.
- Release build baad me: Build > Generate Signed App Bundle. Keystore password KABHI kisi ko mat bhejo.
- Firestore rules me `videos` ka read allowed hona chahiye (website par already hai).

## APK / AAB banana (script)
Windows: `BUILD-APK-AAB.bat` double click (Android SDK + JDK 17 + app/google-services.json chahiye).
APK -> app\build\outputs\apk\debug\app-debug.apk (phone me test).
AAB -> app\build\outputs\bundle\release\app-release.aab (unsigned; Play ke liye Android Studio > Build > Generate Signed App Bundle se apni keystore se sign karo. Keystore password kisi ko mat bhejo).

## Slice 1D - Upload (PC/phone par kya test karna hai)
Bottom bar ka **+** button. Pehle login hona chahiye.
1. **Gallery:** "Choose from gallery" > koi video chuno. Preview chalna chahiye.
2. **Camera:** "Record a video" > phone ka camera khulega > record > OK. Video edit screen par aana chahiye.
3. **Trim:** RangeSlider ke dono handle hilao. Preview sirf chuna hua hissa loop me chalata hai. Short max 2:00, Long max 5:00.
4. **Short / Long:** portrait video = Short, wide video = Long (website jaisa rule: wide video Short me nahi, chhota portrait video Long me nahi).
5. **Thumbnail:** slider se frame chuno, picture badalni chahiye.
6. **Caption + hashtag:** caption likho, neeche #funny jaise buttons dabao to caption me judte hain.
7. **Upload:** % chalna chahiye ("Preparing video" > "Uploading X%" > "Processing on the server"). Upload ke dauran app khula rakho (tabs badal sakte ho).
8. **Result:** "Uploaded!" aane ke baad **Open Shorts**. Naya video Shorts feed me pehle number par aana chahiye.
9. **Website:** clipverse.click par login karke Profile me wahi video dikhni chahiye (dono ek hi Firestore `videos` collection use karte hain).
10. Firebase Console > Firestore > videos: naya document (url, caption, user, uid, type, duration, views, likedBy, comments, createdAt).

### Zaroori baatein (1D)
- Upload server wahi hai jo website use karti hai: `https://clipverse.click/api/bunny-upload` (Vercel me BUNNY_API_KEY pehle se set hona chahiye).
- Video ko phone par halka (H.264, ~2.5 Mbps, 720p-class) kiya jata hai agar trim ho ya bada ho, bilkul website jaisa.
- Thumbnail abhi sirf `thumbAt` (second) ke taur par document me save hota hai. Bunny ki asli thumbnail image badalne ke liye ek chhota server endpoint chahiye (abhi website wali automatic thumbnail rehti hai).
- Upload app band hone par ruk jata hai (background upload / resume abhi nahi).

## Slice 1E - Premium Profile + Comment likhna (kya test karna hai)
**Profile tab (apni profile):**
1. Upar bada Cover, neeche gol Profile Photo, naam, @username, Bio, Videos / Followers / Following count. Data wahi `users/{uid}` aur `videos` (website ka Firestore) se aata hai.
2. **Edit Profile:** Photo, Cover, Bio badlo > Save. Website par bhi (login karke) wahi photo/cover/bio dikhni chahiye (website jaisa 160px photo aur 1000x340 cover banta hai).
3. **Tabs:** Videos (Long) / Shorts / Liked / Saved. Kisi video par tap = full screen player (like, comment, share).
4. **Share Profile:** share sheet khulti hai, link `https://clipverse.click/u/<uid>/<naam>`.
5. Neeche "Open ClipVerse web" aur "Log out" (1B wale) maujood hain.

**Doosre ki profile:** Shorts feed me @username par tap karo.
1. Wahi layout, back button, **Follow / Following** button (website ki `following` list me uid add/remove hoti hai) aur Followers count +1/-1.
2. Liked/Saved tabs sirf apni profile me hain (private). Private profile par "This profile is private." dikhta hai.

**Comment likhna:** Shorts me Comment button > neeche box me likho > Send. Comment turant dikhta hai, Firebase me `comments` array me jata hai, website par bhi dikhta hai, aur creator ko bell notification milti hai. Logout ho to "Log in to comment".

### Dhyan rakhne wali baatein (1E)
- Website ka default cover/avatar (embedded image) native me nahi hai: cover na ho to purple-pink gradient, photo na ho to naam ka pehla akshar.
- Agar koi sirf app se sign up hua ho aur `users/{uid}` document na ho, to pehli baar Edit Profile Save karne par document ban jata hai (website jaise fields ke saath).
- Comment reply / comment like abhi nahi (website me hain). Links/Playlists/About/Earnings abhi native nahi.

## Slice 1F - Home + Long Videos (kya test karna hai)
**Home tab (bottom bar ka Home):**
1. Long videos ki list: thumbnail (16:9, duration badge), title, channel (photo/akshar), views aur kitna purana. Neeche scroll karo to aur videos load hoti hain. Channel ki photo par tap = uski profile.
2. Koi video tap karo = **full player** (bottom bar chhup jata hai).

**Full player:**
1. Upar 16:9 player. Tap karo to controls aate hain (3 second baad khud chhup jate hain): **Play/Pause**, **seek bar** (slider khinch kar aage-peeche), time, **Full screen** button.
2. **Full screen:** phone landscape ho jata hai aur status/nav bar chhup jate hain. Back button ya dobara icon = wapas. (Manifest me MainActivity par `configChanges` lagaya hai taake rotate par video na ruke.)
3. Neeche: title, views, channel + **Subscribe** (website ke Follow jaisa, `users/{uid}.following`), phir **Like**, **Share**, **Save** (`savedBy`, Profile > Saved me dikhta hai), **Comments** (padhna + likhna).
4. **Up Next:** neeche aur long videos ki list; tap karo to wo video khulti hai.
5. Link kharab ho to player khud agli quality (360 > 240 > 480 > 720) try karta hai.

**Profile > Videos tab:** ab SAB videos (Long + Shorts) hain. Long video par tap = full player, Short par tap = purana full-screen short viewer.

### Dhyan rakhne wali baatein (1F)
- App abhi bhi **Shorts** se start hota hai (jaisa pehle tha). Home bottom bar se khulta hai.
- Purani Oracle videos ki thumbnail nahi hoti (sirf Bunny ki hoti hai), un par play icon dikhta hai.
- Subscribers count, "Up Next" me related/algorithm abhi nahi: bas naye long videos.

## Slice 1G - Play Store tayyari
- App **Home** se khulta hai, bottom bar me Home pehle selected hota hai.
- App ka naam **ClipVerse**, icon = ClipVerse logo (adaptive icon), splash screen = logo purple background par.
- **versionCode 1, versionName 1.0** (app/build.gradle.kts).
  **WARNING:** Play Console me `com.clipverse.app` par pehle se versionCode 12 wala build upload hai. Play sirf us se BADA versionCode accept karta hai. Agar upload "version code already used / lower" ka error de, to `versionCode = 1` ko `13` (ya us se bada) kar do.
- Release mode: R8 shrink + resource shrink ON, debuggable OFF, lint release ko rokta nahi.
- **Release AAB sign karna (2 tareeqe):**
  1. Android Studio: Build > Generate Signed App Bundle > apni keystore chuno. (Keystore password kabhi kisi ko mat bhejo.)
  2. Ya `keystore.properties.example` ko `keystore.properties` naam se copy karo, apni details bharo (ye file ZIP/Git me nahi jati), phir `BUILD-APK-AAB.bat` chalao: AAB signed banega: `app\build\outputs\bundle\release\app-release.aab`.
- Play Console ke liye 512x512 icon: `PlayStore-icon-512.png` (project ke root me, bina transparency).
- Google login ke liye SHA-1 Firebase me: debug wala test ke liye, aur **Play Console > App integrity > App signing** wala SHA-1 Play Store build ke liye (nayi google-services.json dobara download karna).

## Slice 1H - Editor (Level B)
Bottom bar ka **+ / Upload** tap karo: pehle **Record** ya **Gallery** se video chuno, phir **Editor** khulta hai (full screen, bottom bar chhup jata hai).

**Flow:** Editor > (Play karke preview) > **Next** > Title + Description + Thumbnail > **Upload to ClipVerse** > Home/Shorts + Profile me aata hai.

**Level 1:**
1. **Trim** - timeline par 2 safed handle: start/end khincho. Baaki jagah khincho = playhead.
2. **Filters** - 10: Original, Bright, Dark, Black & White, Vintage, Warm, Cool, Vivid, Fade, Drama (preview live, final video me bhi lagta hai).
3. **Text** - likho > Add. Video par khinch kar position, 2 ungli se size, rang ke gol button, size slider, Delete.
4. **Music** - gallery/phone se gana chuno. Video ki awaz aur music ki awaz ke alag slider (0-200%; preview me 100% tak sunai deta hai, final video me 200% tak).
5. **Speed** - 0.5x / 1x / 2x.
6. **Cover** - slider se frame chuno (Details screen par bhi hai).

**Level 2:**
7. **Stickers** - emoji tap karo, video par khinch kar move, 2 ungli se resize.
8. **Voice** - Record dabao: video shuru se chalta hai (video ki awaz band), Stop dabao. Pehli baar **microphone permission** poochta hai (RECORD_AUDIO). Voice volume slider alag.
9. **Split** - playhead rakho > Split at playhead > 2 hisse; hissa tap karke Delete ya alag trim.
10. **Rotate / Crop** - Rotate 90 (har tap), Crop: Original, 9:16, 1:1, 4:5, 16:9.

**Draft:** Editor me X ya Back dabao to draft save ho jata hai. Dobara + dabao: "Continue editing" card aata hai. Naya video chunne par purana draft badal jata hai; Upload poora hone par draft saaf ho jata hai.

**Version:** versionCode **13** (Play Console me 12 hai), versionName 1.0.

### Kya test karna hai (1H)
1. Video chuno > Editor khule, Play/Pause chale, bottom bar na dikhe.
2. Trim handles > Play: sirf bacha hissa chale. Split > ek hissa Delete > preview me wo hissa skip ho.
3. Har filter tap karo (preview badle). Text/Sticker add karo, move + resize.
4. Music chuno, dono volume sliders. Speed 0.5x / 2x. Rotate, Crop.
5. Voice record > Stop > Play karke suno.
6. Cover slider. Next > Short/Long, title, description > Upload to ClipVerse.
7. Upload ke baad Home/Shorts/Profile me video dikhe, aur final video me filter, text, sticker, music, voice, speed sab ho.
8. Beech me X dabao > app band karo > dobara kholo > "Continue editing".

### Dhyan rakhne wali baatein (1H)
- Ye code abhi compile nahi hua. Editor ka **export** Media3 ke bahut se `@UnstableApi` hisse use karta hai: sabse pehle isi me compile error aa sakte hain. Error aaye to mujhe bhejo.
- Music video se chhota ho to wo apne end par ruk jata hai (loop nahi).
- Text ka matn Add ke baad badla nahi ja sakta (Delete karke dobara likho).
- Phone me video ki awaz (preview) 100% se zyada nahi ho sakti; boost sirf final video me.
- Cover sirf Bunny ke frame se chuna jata hai (`thumbAt`); alag image upload nahi hoti.

## 1H fix 1
- Home/Watch: purani (non-Bunny) videos ka thumbnail ab video ke frame se banta hai (pehli baar thora time, phir cache me).
- Shorts: upar **Following | For You** tabs. For You = sab Shorts, Following = sirf un creators ki jinhe tum follow karte ho.
- Profile: website wala default cover (banner) aur default profile picture ab app me bhi (jab user ne apni nahi lagayi). Gol photo par gradient ring, Videos/Followers/Following alag boxes me, tabs par icon, aur apni profile par bayen taraf slim icon bar (Explore, Shorts, Subs, Library, History, Videos, Later, Liked, Go Pro). Shorts/Videos/Liked/Library/Later icon related tab kholte hain; baaki "website par available" ya "Go Pro coming soon" dikhate hain. Home par channel ki photo bhi default picture dikhati hai.

## 1H fix 3 - Long video player
- **Double tap:** player par left half = 10 second peeche, right half = 10 second aage (chhota "10 s" nishan dikhta hai).
- **Mini player:** player ko ungli se neeche khincho (90 dp se zyada) = video chhota hokar app ke upar floating ho jata hai aur chalta rehta hai. Usay ungli se left/right khincho: chhodte hi nazdeeki kinare par spring ho kar chipak jata hai (beech me nahi rehta). Tap = wapas full player (wahin se chalta hai), ✕ = band, ▶/❚❚ = play/pause. Shorts, Upload ya Login khulne par mini player pause ho jata hai.
- Back arrow ya phone ka back = pehle ki tarah video band.

## 1I - Verse Book + bottom bar ke website wale naam
- Bottom bar ab website jaisi: **Home, My World (Shorts), +, Verse Book, My Verse (Profile)**. Search icon bar se hata diya (website me bhi bar me nahi hai).
- **Verse Book** = website ka community page, wahi Firestore collection `community_posts` (website ke posts app me, app ke posts website me). Posts ki list (naye pehle), post likhna + photo (website ki tarah 900 px tak chhoti ki jati hai), Like, Comment (likhna + padhna), Share, apni post Delete (do tap), naam/photo par tap = us ki profile. Login ke baghair sirf padh sakte ho.
- Test: Verse Book kholo > post likho > Post. Website par bhi wahi post dikhni chahiye. Like/Comment karo. Photo wali post try karo.

## 1I fix 1 - Shorts "..." menu + bottom bar label
- Every Short has a three-dots button (under Share): Share, Save / Remove from saved, Report (6 reasons, writes reports/{uid_videoId}), Block creator (users_private/{uid}.blocked), and Delete video (only on your own videos, hidden in this menu, asks to confirm).
- Delete removes videos/{id}; Home and Shorts reload. Duet and Add to playlist are not built yet.
- Bottom bar: "Verse Book" is now one straight line.

## 1J - Duet, Use this sound, Save sound
- Short menu (three dots) and a tap on the music line: **Use this sound** (opens Create; the sound is added to your new video as music, original video sound off, like the website), **Save sound** / Remove saved sound (stored in users_private/{uid}.savedSounds), **Duet**.
- Editor > Music > **Saved sounds**: tap a saved sound to use it on the video you are editing.
- **Duet**: original video (left) + your video (right), 720x1280, both sounds mixed, as long as the shorter video (max 60 s). Caption is pre-filled "Duet with @name #duet #ClipVerse". Uses the Media3 video compositor (DuetExporter.kt) - the only part not verified on a device.
- Videos that use a sound also write the website's `sound: {url, by, id}` field.

## 1J fix 1 - Profile pictures, bell and menu
- Profile photo and banner (data URLs, as the website saves them) now show in the whole app: DataUrlMapper + ImageLoaderFactory in ClipVerseApp.
- My profile: bell (notifications from the website's `notifications` collection, mark as read, tap opens the video) and a three-dots menu: Creator Dashboard, Profile Public/Private, Blocked users (with Unblock), Invite Friends, Log out.

## 1K - App opens on Shorts + Home like the website (V87)
- The app now starts on Shorts (TikTok style). Home is one tap away in the bottom bar.
- Home: header (logo, Search, bell with unread dot, menu), stories row (creators + "Add story"), "Trending Clips" tiles with See All / Back, then the feed of Long videos with avatar, name, time, Follow, Long/Short tag, three dots (Save, Report, Block), 16:9 thumbnail with play button, like / comment / share / save, caption and the "likes - views - comments" line.
- Not in the app: LIVE button (no live in the app), working Search screen (still "coming soon").

## 1K-v4 - Play Store: target API 36
- Google Play now requires targetSdk 36: compileSdk/targetSdk = 36, versionCode 14, versionName 1.2 (13 was already used by a draft upload).


## 1L - Admin Panel, Share thumbnail, Push notifications (versionCode 16 / 1.2.2)

* **Admin Panel**: My Verse > three dots > "Admin Panel" (only visible when `users/{uid}.admin == true`). Same numbers as the website admin.html
  (members, joined today/7/30, videos, views, likes, comments, live, 14-day sign-up bars, newest members, top videos/creators, latest uploads)
  plus **App visitors**: visitors today / 7 / 30 days, how many had no account (guests), countries, recent visits.
  Data: `visits/{deviceId_yyyyMMdd}` written by `core/util/VisitTracker.kt` (random phone id, country, phone model, app version, day).
  Country comes from `https://clipverse.click/api/geo` (Vercel header), else SIM/network country.
* **Share thumbnail**: no app change needed. `api/share.js` (website V88) looks the video up in Firestore by id and returns the Open Graph picture
  (Bunny thumbnail or Oracle picture), title and creator for `https://clipverse.click/s/<id>`.
* **Push notifications**: `core/push/*` (Firebase Cloud Messaging). The app saves its token in `users_private/{uid}.fcm`, asks the Android 13 permission once
  after login, and after writing a notification (like / comment / follow) calls `https://clipverse.click/api/push`, which sends the push.
  Tapping a push opens that video (MainActivity is singleTop). Needs `FIREBASE_SERVICE_ACCOUNT` in Vercel (see SETUP-1L.txt).


## 1M - Home stories (all new users), Trending (all popular videos), Shorts sound disc (versionCode 17 / 1.2.3)

* **Stories row (Home)**: the newest 30 people who joined (`users` ordered by `joined`, new first), like the website. Slide to see all, tap a person = that profile (tap yourself = your own profile). "Add story" stays last. The website's three demo people (Emma, Alex, Sam) are NOT shown in the app.
* **Trending Clips (Home)**: loaded with its own query (`videos` ordered by `views`, 60 videos), merged with the loaded Home videos, sorted by views + 5 x likes, up to 30 tiles (was 8 from the first loaded page).
* **Shorts sound disc**: a round turning disc at the bottom of the right column (like the website). Tap = sound sheet of that video: Use this sound / Save sound / Duet. (Same as tapping the music line or the three-dots menu.)

## 1N (v11, version 18 / 1.2.4)
- Comments panel like the website (close button, avatars, @name, time ago, Reply, comment like heart, quick emoji row, my avatar + Add comment + send).
- Shorts line: "Likes • Views • Comments".
- My Verse left side bar now works: Explore, Verscribes, Library, History, Your Videos, Watch Later, Liked Videos, Earnings, LIVE (list of who is live), Pro.
- Earnings and Go Pro pages (coming soon, same text as the website). History is saved on this phone when you watch.

## 4.0 - Pro Editor + Go Pro (versionCode 19 / versionName 4.0)
- New video (+ button) -> record or choose a video -> the NEW Pro Editor opens (the old editor screen was removed).
- Editor: trim/split/delete/duplicate/speed/volume, rotate, crop, 10 filters + strength, text (10 styles, fonts, colours), 10 stickers, captions by hand, music library, voice-over, photo overlay, Duet and "Use this sound" still work (sound is placed on the new editor's audio track).
- Go Pro lock (Pro tools show a lock): Auto Captions, Background Remove, Templates (15), Auto Reframe 9:16, Extract Audio, 1080p/4K, No Watermark. Free = trim/split, 720p, with watermark.
- FREE TRIAL: core/pro/ProAccess.kt has FREE_TRIAL_FOR_ALL = true, so everyone has Pro unlocked now. Set it to false when payments are ready. Paid Pro = users/{uid}.pro = true (set in Firebase console; the app cannot set it - see firestore.rules).
- Paywall: Rs 499 / Month, features list, "Go Pro - Rs 499" (payment not connected yet) and "Try 7 Days Free".
- After Export: "Post to My World?" -> Yes goes to the title/cover step and uploads. Paid-Pro videos get videos/{id}.pro = true and a "Go Pro" badge on Shorts.
- Not working yet (shown as coming soon): Urdu Auto Captions (needs a speech-to-text service), Background Remove, Reverse, Transitions, Sound Effects, Video overlay.
- Drafts were removed (the new editor has no draft save).
- Go Pro page (profile side bar "Pro"): Editor & Go Pro hub = New video (opens the editor), My World, LIVE, free tools and all Pro tools with lock icons (open lock while the free trial is on). "Go Pro" pill opens the paywall.
- Export is not only for ClipVerse: after export choose Post to My World, Save to gallery, or Share to another app. Free = 720p with watermark; Pro = no watermark, 1080p/4K.

### Update: Pro-only outside export + Photo tools
- Save to gallery / Share to another app after export are Go Pro only (free users can only Post to ClipVerse).
- Pro hub: Photo editor + Cover maker (free), Retouch (Pro). AutoCut and AI generator are "Soon" tiles.

### Update: Editor home + editor screen follow the design images
- Editor home (light): New video / My World / Edit photo cards, Tools grid, Projects, bottom bar.
- Editor: preview uses a TextureView player (video shows), Export button fixed, timeline starts at the left and the playhead travels, 7 tabs fit on screen.
- Includes the TimelineView ruler crash fix.

### Update: Templates page
- Templates page (search, tabs, 2-column cards); 10 new templates (25 total). Pick one -> choose video -> editor opens with it applied.

### Update: AI Lab - Photo to video (free, on-device)
- AI Lab: choose up to 8 photos, 2-5 s each, Mixed / Zoom in / Zoom out / Pan -> 9:16 720p video (max 30 s). No server, no cost.
- Result: preview, Edit & Post (opens the editor), Save to gallery (Pro only).
- Not a text-to-video AI model.

### Update: Editor v4 (timeline) + picture overlays
- Merged ClipVerse-Editor-v4: undo/redo, voice bar, draggable audio/text bars, pinch-zoom, context toolbar, video overlay.
- Overlay > Photo is now a real layer: visible in the preview, drag / pinch / twist, opacity, mask (oval / rounded), flip, rotate 90, split, trim and move on the timeline, duplicate, replace, reset, delete; several pictures at once. Exported with the video.

## Update (versionCode 30) - Video overlay layers
- Up to 3 video overlay layers; each has Split, Opacity, Rotate, Mute, Replace, Duplicate, Reset, Delete.
- Export now carries every video layer (forced video track for delayed overlay sequences) plus photos, texts, audio.

## Update (versionCode 31)
- Removed the extra play button on the preview (play is under the preview).
- Text and stickers: drag, pinch to resize, twist to rotate on the preview; position/rotation also in export.
- New bottom tabs (scrollable): Adjust (brightness/contrast/saturation), Ratio (aspect), AI (Generate media hint, AI avatar soon, Background soon). Edit > Add clip appends a video.

## Update (versionCode 32)
- Merged ClipVerse-Overlay-Step12 (overlay keyframes, fades, speed, flip, mask, green screen, animations; new OverlayDialogs.kt / OverlayShaders.kt).
- My World / feed videos: new core/util/PlayerFactory.kt (Referer https://clipverse.click/ + cross-protocol redirects) used by the Shorts pool and the mini player; Shorts page now uses a TextureView surface (SurfaceView in a pager can stay black).

## Update (versionCode 33) - Auto captions + overlay after export
- Overlay video no longer disappears in the editor after an export (preview players are reloaded).
- Auto captions now work: CaptionApi.kt (app) -> https://clipverse.click/api/transcribe -> Gemini (free key).
  SERVER STEP (once): copy server-add/api/transcribe.js into the website repo as api/transcribe.js and add the Vercel
  environment variables GEMINI_API_KEY (+ FIREBASE_API_KEY) as written at the top of that file, then redeploy.
  Limit: about 3 minutes of audio per clip. Captions need a login and internet.

## Update (versionCode 34)
- EXPORT: overlay videos were hidden behind the main video (Media3 draws input 0 on top, the last video input at the bottom). Overlay layers are now inputs 0..n-1 and the main video is the last video input. Scale is now frame-relative with aspect ratio kept.
- Overlay toolbar: a purple arrow shows when more buttons are hidden to the right (swipe the bar).
- My World: browser-like User-Agent + Referer/Origin, extra fallback links, 10 s stall skip, and the failed page shows a small code line (e.g. "ERROR_CODE_IO_BAD_HTTP_STATUS HTTP 403 host") - send it to me if videos still do not play.

## Update (versionCode 35)
- Tap the music bar: toolbar with Volume, Cut start / Cut end (cuts at the playhead), Replace, Delete. Cut and volume work in preview and export. (Tapping the "Add audio" pill still opens the music library.)

## Version 36 notes
- **Mux**: My World uploads now go to Mux; the feed plays Mux mp4 (old Bunny/Oracle videos still play). The Mux keys are NOT in the app.
  Copy `server-add/api/mux-upload.js` and `server-add/api/transcribe.js` into the website repo `api/` folder, then in Vercel -> Settings -> Environment Variables add
  `MUX_TOKEN_ID`, `MUX_TOKEN_SECRET`, `FIREBASE_API_KEY`, `GEMINI_API_KEY`, and Redeploy.
  The Mux secret was shared in a chat: create a new token in Mux (Settings -> API Access Tokens) and put the new one in Vercel.
- **Auto captions**: transcribe.js now tries gemini-2.5-flash, 2.5-flash-lite and the "latest" names (old gemini-2.0-flash is retired).
- **Export**: 4 fallback modes (video layers with picture gap, with Media3 gap, without layers, main video only). If one has to be skipped the app shows a note; a full failure shows an error code.

## Version 38 notes
- Editor preview: play button starts at once (faster start buffers, effect pipeline only when an effect is on, auto-retry after a decoder error, helper players no longer re-seeked every frame).
- The old Bunny upload code (BunnyApi) was removed; uploads go to Mux only. Old Bunny / Oracle video links in Firestore still open through VideoUrls.

## Version 5 (versionCode 39): CapCut-style Auto Captions
- Engine: FREE Groq Whisper (word timestamps) via Vercel `api/transcribe.js`; backup Gemini (free). Add `GROQ_API_KEY` (console.groq.com/keys) and/or `GEMINI_API_KEY` in Vercel and Redeploy.
- Urdu = ur, Roman Urdu = Whisper ur + converted to Roman letters on the server, English = en.
- Word by word: 2-3 words at a time, the spoken word is bigger + highlight colour + pop, the others smaller / lighter.
- 10 caption styles, Position (Top / Middle / Bottom) and Font size. Style, font and colour changes apply to all captions.
- Tap a caption to edit its text; drag it on the timeline to change its timing.
- Free: 1 Auto Caption per day. Pro: unlimited.
- Login fix: a fresh Firebase token is taken for every caption request and refreshed once more if the server says it expired.

## Version 5 / versionCode 40: premium captions
- Captions are drawn by `CaptionRenderer` (same picture in preview and export): heavy font, real outline, shadow, neon glow, rounded boxes, karaoke box behind the spoken word.
- The group of 2-3 words stays still; only the spoken word changes colour and pops (1.4x then 1.2x).
- Hormozi and MrBeast styles are upper case.

## Version 6 / versionCode 41: CHANGES (audio fade, cover frame, freeze frame done; captions still to do)
- Added: music / voice-over fade in and fade out (`AudioItem.fadeInMs`, `fadeOutMs`, default 0 = old projects unchanged).
- UI: music toolbar has a new "Fade" button -> dialog with "Fade in" / "Fade out" sliders (0 - 5 s, step 0.1 s, together at most half of the bar), Cancel / Done, one undo step, toast "Fade applied". The bar in the timeline shows a dark diagonal ramp where a fade is set.
- Preview: `PreviewController` multiplies the music / voice player volume by the fade gain (`AudioItem.fadeGainAt`), updated from `refreshPosition()`, `seekToGlobal()` and `setAudio/setVoice`. Seek / align logic is untouched.
- Export: new `AudioFadeProcessor` (PCM 16-bit, any channel count), added in `ExportManager.buildComposition` after the volume processor for the music and voice items. Not added when both fades are 0.
- Files: EditorModels.kt, EditorViewModel.kt, EditorDialogs.kt, ContextToolbar.kt, EditorScreen.kt, PreviewController.kt, ExportManager.kt, TimelineTracks.kt, AudioFadeProcessor.kt (new), app/build.gradle.kts (versionCode 41), README.md.
- NOT compiled here (no Android SDK / Gradle in the build environment): please run assembleDebug / assembleRelease in Android Studio.

### Cover frame picker
- `EditorState.coverMs` (timeline ms, default 0 = not chosen), set with `EditorViewModel.setCover` (clamped to 0..totalMs, one undo step).
- Edit tab has a new "Cover" action -> `CoverSheet` ("Choose cover"): big frame, strip of 14 frames, slider, Cancel / Set cover. While open the preview player is paused and moved to the same time. Toast "Cover set".
- Upload: `ProEditorScreen.onPost` now gives `(file, coverMs)`; `EditorViewModel.useExported(file, chosenCoverMs)` puts it in `EditProject.coverMs`, which `UploadManager` already turns into `thumbAtSec` (UploadManager is unchanged). If no cover was chosen the old default (1 s) is kept.
- `VideoUrls.thumbnail(url, atSec = 0)`: Mux links get `?time=SECONDS` when atSec > 0. The feed / profile / list screens still call it without a time, because `ShortVideo` has no `thumbAt` field yet (Firestore already stores `thumbAt`).
- Files: CoverSheet.kt (new), EditorModels.kt, EditorViewModel.kt (proeditor + editor), BottomToolbar.kt, EditorScreen.kt (proeditor), UploadScreen.kt (one line), VideoUrls.kt.

### Freeze frame
- New "Freeze" action in the Edit tab and in the clip toolbar (next to Split / Trim). A dialog (chips 1 / 2 / 3 / 5 s, default 2 s, Cancel / Done) sets the length. Free users can use it.
- `EditorViewModel.freeze(positionMs, seconds)`: checks the playhead is inside a clip (same 300 ms rule as Split), toasts "Creating freeze frame...", makes the still off the main thread, then in ONE undo step splits the clip, inserts a silent still clip (volume 0, speed 1) between the halves and selects it.
- `ExportManager.freezeFrame(...)`: `MediaMetadataRetriever.getFrameAtTime(OPTION_CLOSEST)`, scaled down if the short side is over 1080, saved as a jpg in the cache, then `photosToVideo(..., mode = 4)`. New mode 4 = no zoom / pan and the video keeps the picture's own shape (modes 0-3 are unchanged).
- Shifting after the freeze: texts, captions, picture layers, overlay videos, music, voice-over and the cover time that start at or after the playhead move later by the freeze length; a text or picture that is showing at the playhead gets longer by the same time. A music bar that is playing across the playhead is not changed.
- Files: ExportManager.kt, EditorViewModel.kt, EditorDialogs.kt, BottomToolbar.kt, ContextToolbar.kt, EditorScreen.kt.

## Version 7 / versionCode 42: captions word editing + cover in the feed
- Auto caption items now carry `groupId` + `wordIndex` (TextItem); `CapWord` = one word with start / end.
- Tap a caption -> toolbar "Edit" opens "Edit caption": every word of the group can be re-typed, moved in time (+/- 50 ms), deleted, or a word added. One undo step.
- Caption tab: "Words per caption" 1 / 2 / 3 re-groups all auto captions (look and place stay). New Auto Captions use the last choice (default 3).
- Deleting a word-by-word caption deletes the whole group.
- Cover: `ShortVideo.thumbAt` is read from Firestore `thumbAt`; the feed / profile / list thumbnails of Mux videos use it (`VideoUrls.thumbnail(url, thumbAt)`).
- NOT compiled in the sandbox: run assembleDebug / assembleRelease first.

## Version 8 / versionCode 43
- Cover now also works for old Bunny / Oracle videos (the chosen second is grabbed from the video; cached per cover).
- "Duplicate" on a word-by-word caption copies the whole group and puts it right after the original.
- "Edit caption" sheet has a timing bar: one coloured handle per word start (and one for the end); drag to move words in time.
- CaptionRenderer: neon = layered blurred glow + bright core; shadow = soft blurred drop shadow + contact shadow; Outline = bolder outline, spoken word filled with a white edge.
- Not compiled in the sandbox: run assembleDebug / assembleRelease first.

## Version 9 / versionCode 44
- Text animations (texts and stickers, not word-by-word captions): In (Fade, Pop, Slide up, Slide left, Zoom, Typewriter), Out (Fade, Slide down, Zoom out), Loop (Pulse, Shake, Float) + speed. "Animation" button in the text toolbar. Same maths in preview (`textAnimAt`) and export (TimedTextOverlay alpha / scale / position, typewriter = growing text).
- Text to Speech (Audio tab): phone engine, English / Urdu / Hindi, voice Normal / Deep / High, speed; replaces the voice-over. Urdu / Hindi need the voice installed on the phone (clear message if not).
- Export sheet: Frame rate (Original / 30 / 24) and Quality (Standard / High = bigger bitrate). Resolutions 720p / 1080p / 4K were already there.
- Not done in this version (still planned): multi music tracks, animated stickers / GIF, keyframes on the main video, speed curve, blend modes, voice effects, noise reduction, stabilize, auto reframe, beat sync, AI avatar / generate media.
- Not compiled in the sandbox: run assembleDebug / assembleRelease first.

## Version 10 (versionCode 45)
- Multiple music tracks: Pro can add up to 4 tracks that play together (free: 1). "+" at the right end of the music lane adds one; each track has its own bar, volume, fade, cut, replace, move and delete. Preview and export both mix all tracks.
- Animated stickers: Sticker tab -> "GIF" (pick a .gif; plays in preview and export, loops, can be moved/scaled/rotated/masked) and "Animated sticker" row (emoji that pulse / shake / float).
- NOT compiled or device-tested by the author. If the build fails, send the error text.

## Version 11 (versionCode 46)
- Removed the time chip at the top-right of the preview (the one under the video stays).
- Video layers (Overlay): the preview no longer kills the main video's play button (light layer player + automatic fallback), and the export has a new compatibility mode that reads the layer frame by frame, so layers export on phones where two video decoders cannot run together.
- Clip FX (Edit tab / clip toolbar "FX"): voice effects (pitch; also for voice-over), noise reduction (export), speed curves (Hero, Bullet, Montage, Ramp up/down, Jump cut), camera motion (zoom in/out, pan, pop; export).
- Beat sync (Audio tab): finds the beat of the music on the phone and cuts the video on every 1st/2nd/4th/8th beat.
- 4K and original fps (60 if the source is 60) were already in Export options.
- Overlay toolbar "Extract audio": the layer's sound becomes a music track and is saved to the Music Library; the layer is muted.
- Overlay toolbar "Extract audio": the layer sound becomes a music track and is saved to the Music Library; the layer is muted.
- Not compiled or device-tested by the author.

## Version 12 (versionCode 47)
Everything of Version 11 stays (overlay play/export fixes, Clip FX, beat sync, extract audio). New:
- Blend modes (Screen, Multiply, Overlay, Add, Darken, Lighten, Soft light, Difference) for video layers and pictures/GIFs: select the layer -> "Blend". A GPU shader mixes the layer with the video in the EXPORT (the preview shows the layer normally).
- Main video zoom / move KEYFRAMES (Clip FX -> Edit keyframes), seen in the preview and the export. The camera-motion presets now create keyframes you can edit.
- Video effects per clip: Glitch, VHS, Blur, Vignette, Shake, Flash, Pixelate, Film grain, RGB split, Zoom pulse (preview + export).
- Fit with background (Ratio / Crop sheet): blur, black, white or dark background instead of cropping.
- Colour: Warmth, Tint, Hue sliders in Adjust; import a .cube LUT in Filters.
- Equalizer per clip (Bass boost, Treble boost, Vocal, Soft) - heard in the export.
- GIF search (Sticker tab -> "Search GIFs"): needs server file server-add/api/gifs.js and GIPHY_API_KEY in Vercel.
- Drafts: the edit is saved automatically; opening the editor with the same video asks "Continue your last edit?". Adds the Gson library (app/build.gradle.kts) + keep rules in proguard-rules.pro.
- Not compiled or device-tested by the author.

## Version 13 (versionCode 48)
- Blend modes are now seen LIVE in the preview (CapCut style): a blended layer is no longer drawn by Compose; the same GPU blend effect as the export mixes it into the main video in the preview player. Picture / GIF layers use their bitmap; video layers are read through an ImageReader from the layer's player. If the phone cannot run it, the preview falls back to showing the layer normally (the export still blends).
- Not compiled or device-tested by the author.

## Version 14 - Premium filters
- New colour-grade engine (GradeEffect in GlEffects.kt): exposure, curves (S-contrast), gamma, fade, split-toning, vibrance, vignette, film grain. Runs the same in preview and export.
- 36 new looks in FilterPack.kt (Cinematic, Fresh, Warm, Film, Mood, B&W) appended after the 10 classic filters, so old drafts and templates keep working.
- Filters tab: category chips + real thumbnails from the user's own video frame.

## Version 15 - multi-select + photos as clips
- Create screen and "Add clip" now pick many videos AND photos at once (up to 20, in the picked order).
- A photo becomes a silent 30 fps video clip (ImageToVideo.kt): 5 s by default, can be dragged up to 20 s, works with overlays/filters/export.
- The extras picked on Create are handed to the Pro Editor through core/pro/PendingExtras.kt.

## Version 16 - CapCut-style Chroma key
- Overlay > "Chroma key": tap the picture to pick the colour to remove (up to 3 points), plus Intensity, Shadow, Feather edge, Clean up edge (spill removal). Reset button.
- One shader (OverlayShaders.kt) for preview and export. The panel sits at the bottom without dimming so the preview stays visible.
- New OverlayClip fields: chromaC1..C3, chromaShadow, chromaClean (old drafts load with 0 = off).

## Version 17 - HSV Chroma key (CapCut-style clean cut)
- OverlayShaders.kt: key is now HSV (hue window x saturation ramp x value ramp, up to 3 picked colours) instead of YCbCr distance. Partly-green pixels (hair) get a soft alpha instead of being cut.
- Spill suppression (automatic), edge clean-up (erosion + dilation + choke), feather = blurred matte, shadow keep.
- Intensity and Feather sliders now go 0..100. Preview and export use the same shader; only overlay clips are keyed.

## Version 18 - CapCut-style timeline buttons
- Main layer: white square "+" at the end of the main video row (inside the timeline). Opens the gallery, pick many videos / photos, they are appended to the MAIN video one after another (same code as Edit > Add clip).
- "Add overlay": separate button with its label under it, in its own row under the timeline. Opens a picker: Video / Photo / Sticker / Text. These go on top of the main video and do not cut it; move them in the preview by drag, resize by pinch / corner handle.
- New file AddOverlayUi.kt. Small edits in VideoTrack.kt, TimelineView.kt, EditorScreen.kt. Nothing else changed.

## Version 19 - CapCut-style transitions
- Every cut between two main clips (split or joined) shows a thin white pill with "||" (the transition's small icon once one is set). Tap it = transition bottom sheet.
- Sheet: Search / AI transition (coming soon) / Saved (long-press a transition to save it) / Trending / New Year / tick; "Apply to all"; grid of 16 (None, Slam Merge, Zoom Swipe, Hi-tech Panel, Swipe Flip, Black Fade, Overlapping, Light Fade, Heat Flicks, Optic Zoom, Slice Zoom, Fake Zoom, Slanted Vision, Flash Zoom, Slanted Shaft, Shards Fusion) with white border on the selected one; "View matching assets" pill (matching clip effects); duration slider 0.1s - 1.2s.
- Picking a transition or moving the slider plays the cut in the preview. Also reachable from Edit > Effects > Transitions (nearest cut to the playhead).
- New Clip fields: transition, transitionMs (old drafts load as "none"). Splitting a clip puts no transition on the new cut.
- Effect: TransitionEffect in GlEffects.kt, used by the preview (previewEffects) and by the export (ExportManager) on the same timeline clock. It works on the frames that exist around the cut (no overlap of the two clips, project length unchanged, no black frame inserted; only Black Fade dips to black on purpose).
- Files: TransitionUi.kt (new), GlEffects.kt, EditorModels.kt, EditorViewModel.kt, ClipFxModels.kt, ExportManager.kt, VideoTrack.kt, TimelineView.kt, EditorScreen.kt.

## Version 20 - REAL overlap transitions
- The clip after a cut now really starts BEFORE the cut ends. With a 0.5 s transition clip 2 starts 0.5 s before clip 1 ends. Project length = clip 1 + clip 2 - overlap (no extra length, no gap, no black frame).
- Model: Clip.ovSrcMs = hidden head of the clip (source ms) that lies under the clip before it. startMs is moved past it, so timelineMs and every sum (length, split, seek) stay correct. normalizeOverlaps() (GlEffects.kt) runs inside mutate() and when a draft is restored; it limits the overlap to half of either clip. None gives the head back. Splitting: the new cut has no transition and no overlap.
- Timeline: a white band over the overlap, as wide as the duration (follows the 0.1 - 1.2 s slider). Tap it = the transition sheet. The white pill stays.
- Shader: OverlapTransitionEffect (GlEffects.kt) draws the end of clip 1 and the head of clip 2 together in ONE shader for all 16 transitions (Slam Merge: 2 slams in and pushes 1; Zoom Swipe: 1 zooms out, 2 zooms in; Black Fade: both through black; Swipe Flip: 1 flips away, 2 flips in; Overlapping: 50-50 then 2 full; and the rest).
- Preview: the head of clip 2 plays in a hidden helper player (only the 2 cuts nearest to the playhead) and its picture goes to the shader (PreviewController.setHeads, same ImageReader pipeline as blended layers). If the phone cannot run it, the cut simply cuts.
- Export: the transition is an ITEM effect on the main clip only, so overlays / stickers / texts stay on top, untouched. Picture 2 is read from the file (ExportHeadFrames, ~30 fps, only inside the overlap). The sound of the head of clip 2 is an audio-only sequence starting at the overlap start.
- Saved tab (long-press a transition) is now stored permanently (SharedPreferences "clipverse_transitions").
- Draft: transition, transitionMs and ovSrcMs are saved with the draft (old drafts = no overlap).
- versionCode 52. Files: GlEffects.kt, EditorModels.kt, EditorViewModel.kt, ClipFxModels.kt, PreviewController.kt, ExportManager.kt, VideoTrack.kt, TransitionUi.kt, EditorScreen.kt.

## Version 21 - Chroma key preview fix + verified transitions
- FIX (chroma key, preview): the preview draws the overlay in a TextureView, which blends PREMULTIPLIED colours. The key shader wrote the colour of a removed pixel with alpha 0, so the green still showed in the preview (the export was right). OverlayFx now has `premul`; the preview uses it (uPremul = 1 -> rgb * alpha), the export does not. Files: OverlayShaders.kt, PreviewController.kt.
- Removed the fake "AI transition (coming soon)" tab from the transition sheet (TransitionUi.kt).
- The real shader sources (OverlayShaders.kt FRAGMENT and GlEffects.kt OVERLAP_FRAGMENT) and the real overlap code (normalizeOverlaps / overlapCutsOf) were run in a test harness (WebGL + the Kotlin compiler) before this build: green removal, slider effects, 15 transitions (start = clip 1, end = clip 2, both visible in between), picture orientation, overlap / length / slider / None / split / delete / speed maths. See the chat message for the results.
- versionCode 53.

## Version 22 - Chroma key like CapCut (preview + export)
- FIX (preview): the keyed overlay is no longer shown in its own TextureView (it could keep the green there). Now its picture goes to the main video's GPU pass (the blend path, same as Blend modes): the key is applied to the overlay picture and it is mixed over the main video, so the main video shows through and no green is left. The overlay player gets no effect any more in that case (PreviewController, PreviewBlend, OverlayPreview). If a phone cannot run the blend path, the old per-player key effect is used again as a fallback.
- ONE key code for both: CHROMA_GLSL (OverlayShaders.kt) is used by the export effect (OverlayFx) and by the blend shader (GlEffects.kt BLEND_FRAGMENT). The blend shader got a "Normal" mode for this. Export compat mode (frames) also keys through the blend shader now.
- New panel (not a dialog, so the preview stays touchable): "Reset | Chroma key | tick", colour picker circle + "Color picker", sliders Intensity (default 50), Shadow (0), Feather edge (Free), Clean up edge. The timeline is hidden while it is open (OverlayDialogs.kt: ChromaKeyPanel).
- New picker on the preview: round circle in the middle + "Drag to select color". Touch or drag anywhere on the overlay picture: that colour is the key at once (chroma turns on, live). Mapped through the overlay's position / size / turn / flip (ChromaPickerLayer).
- Intensity default 50 (new overlays), Reset also switches the key off. Hue window at Intensity 100 made a bit narrower (skin was touched).
- Tested: the real shader sources (FRAGMENT + BLEND_FRAGMENT) were run in headless Chromium / WebGL on a synthetic green-screen picture (green background, skin disc, hair-mix ring, dark shadow patch).
- versionCode 54. Files: OverlayShaders.kt, GlEffects.kt, PreviewBlend.kt, PreviewController.kt, OverlayPreview.kt, OverlayDialogs.kt, EditorScreen.kt, EditorViewModel.kt, EditorModels.kt, ExportManager.kt.

## Version 24 - one AdMob interstitial per export
Export -> ad -> ad closed -> export. Ad failure never blocks the export (4 s wait, then export starts). Test ids until you set your own. See ADS-SETUP.txt. versionCode 58 / 4.1.
