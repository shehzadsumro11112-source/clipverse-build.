# PROJECT_STATE (ClipVerse Native, HYBRID)
Updated: slice 1B (login) done on top of 1A. Written by Claude. Paste this file back to the assistant at the start of the next slice.

## Decision
HYBRID: only the Shorts feed (and login/like) becomes native. All other pages stay in the web app,
which opens from the "Open ClipVerse web" button through the old Trusted Web Activity
(`com.google.androidbrowserhelper.trusted.LauncherActivity`, still declared in AndroidManifest.xml).
Package `com.clipverse.app` (replaces the live Play Store app, whose versionCode is 12 -> this is 13).
Firebase project: clipverse-df27c. Backend/data stays unchanged (see MASTER BRIEF fields below).

## Stack (slice 1A)
Kotlin 2.1.0, AGP 8.9.1, Gradle 8.11.1, Jetpack Compose (BOM 2025.01.00) + Material3, Navigation Compose,
single Activity. NO Hilt (kept simple: repositories get created by a small service locator in a later slice).
minSdk 24, targetSdk 35, compileSdk 35.

## Files (all under app/src/main/java/com/clipverse/app)
- MainActivity.kt                         single Activity, edge-to-edge, sets ClipVerseTheme { AppNavigation() }
- core/theme/Color.kt                     CvColors (Background, Surface, Pink, Purple, Gradient ...)
- core/theme/Type.kt                      CvTypography
- core/theme/Theme.kt                     ClipVerseTheme (always dark)
- core/navigation/Routes.kt               route names: HOME SHORTS UPLOAD SEARCH PROFILE NOTIFICATIONS SETTINGS AUTH
- core/navigation/ClipBottomBar.kt        bottom bar: Home, Shorts, (+ Upload), Search, Profile; overVideo = see-through on Shorts
- core/navigation/AppNavigation.kt        NavHost; start = SHORTS; every other route = ComingSoonScreen
- core/ui/ComingSoonScreen.kt             placeholder + "Open ClipVerse web" button
- core/ui/GradientButton.kt               pink->purple rounded button
- core/util/WebLauncher.kt                opens the web app (TWA) from native
- feature/shorts/ShortsScreen.kt          PLACEHOLDER (replaced in 1C-1E; keep function name ShortsScreen)
Resources: mipmap launcher icons (copied from the existing TWA project), values/{strings,colors,themes}.xml.

## Added in slice 1B (login)
- app/google-services.json (project clipverse-df27c, package com.clipverse.app; Web client id in GoogleSignInHelper).
- Gradle: google-services plugin 4.4.2, Firebase BoM 33.7.0 (firebase-auth), coroutines-play-services, androidx.credentials 1.3.0 + googleid 1.1.1, Coil 2.7.0.
- ClipVerseApp.kt (Application, calls ServiceLocator.init) - declared in the manifest (android:name).
- core/di/ServiceLocator.kt: `ServiceLocator.auth` (AuthRepository). Later repositories are added here.
- data/model/CvUser.kt (uid, name, email, photoUrl)
- data/repository/AuthRepository.kt (interface: user StateFlow, signInWithEmail, signUpWithEmail, sendPasswordReset, signInWithGoogle(idToken), signOut, getIdToken) + FirebaseAuthRepository.kt
- feature/auth/AuthScreen.kt (Log in / Sign up tabs, Google button, forgot password), AuthViewModel.kt, AuthErrors.kt (English messages), GoogleSignInHelper.kt (Credential Manager)
- feature/profile/ProfileScreen.kt: logged out -> "Log in / Sign up" button; logged in -> photo (Coil) or letter circle, name, email, "Open ClipVerse web", "Log out".
- AppNavigation.kt changed: PROFILE route = ProfileScreen, AUTH route = AuthScreen (pops back after login).
- Name/photo come from Firebase Auth (Google profile). The web app keeps its own profile in Firestore users/{uid} (name/avatar/cover) -> a later profile slice should read that instead.
- Login is NOT required to watch Shorts; it will be required for Like/Comment/Follow (slice 1D+).

## How later slices plug in
Replace the ComingSoonScreen of a route in AppNavigation.kt with the real screen (new package under feature/).
Never rename existing public classes. Add dependencies in gradle/libs.versions.toml + app/build.gradle.kts.

## NOT done yet (next slices)
- 1C: Shorts feed basic: VerticalPager + Media3 ExoPlayer pool (3), Firestore `videos` (type == "short") paging 10, tap play/pause.
- 1D: Shorts overlay (avatar/Like/Comment/Share/More, username, caption, music row), double-tap like, Like via arrayUnion/arrayRemove, comments sheet (read-only), share sheet.
- 1E: Preload + SimpleCache, saved feed (last 20), 360p-first ladder (video.clipverse.click/<id>/play_360p.mp4), error retry/skip.
- Later: follow, upload (Bunny TUS), profile, search, notifications, AdMob native ad every 5th item.

## Backend facts for later slices (do not change the backend)
- Firestore `videos/{id}`: url, caption, title?, user, uid, type ("short"|"long"), duration, views, likedBy[], comments[], sound?, createdAt.
- Video URLs: https://video.clipverse.click/<videoId>/play_{240|360|480|720}p.mp4 ; thumbnail: /thumbnail.jpg.
  Old videos: res.cloudinary.com/... or clipverse.duckdns.org/uploads/videos/... -> play the URL as given.
- Upload (later): POST https://clipverse.click/api/bunny-upload {idToken,title} -> {videoId,libraryId,expire,signature,endpoint}; TUS to endpoint; status GET ?status=<id>.

## Known limitations / to check on first build
- Written without running Gradle (no Android SDK where it was authored): first build may show small errors; send them back.
- No gradlew scripts included: Android Studio downloads Gradle 8.11.1 itself (same as the old TWA project).
- Google login will not work until the SHA-1 is added in Firebase and google-services.json is re-downloaded (see README). Email login needs "Email/Password" enabled in Firebase.
- Web pages still need a second login (separate session) until a later slice.

## Changes
(none yet)

## Slice 1C - Native Shorts feed (DONE, not yet compiled)
- data: model/ShortVideo.kt, repository/VideoRepository.kt + FirestoreVideoRepository.kt (collection `videos`, orderBy createdAt desc, type=="short" filtered in code, likedBy arrayUnion/Remove, views increment once per session, follow = users/{me}.following arrayUnion/Remove(uid)).
- core/util/VideoUrls.kt: Bunny 360->240->480->720 via video.clipverse.click; Oracle via Cloudinary fetch first, then direct.
- feature/shorts: ShortsScreen (VerticalPager), ShortPage (overlay, double-tap heart, progress line), ShortsPlayerPool (3 ExoPlayers, page%3, neighbours prepared), ShortsViewModel (paging, optimistic like/follow), CommentsSheet (read only).
- AppNavigation passes onLogin to ShortsScreen. ServiceLocator.videos added. New deps: firebase-firestore, media3-exoplayer, media3-ui 1.5.1.
- Next (1D/1E): write comments, SimpleCache preload + saved feed, polish, then Home/Upload/Profile/Search.

- FINAL-1C ZIP: google-services.json intentionally NOT included (user adds his own at app/google-services.json).

## Slice 1D - Upload (DONE, not yet compiled)
- feature/upload: UploadScreen (pick -> edit -> progress), UploadViewModel (trim range, type, thumb, texts, same checks as web), UploadManager (own scope: prepare -> TUS upload -> save Firestore `videos` -> wait ready -> `published` tick), VideoPrep (MediaMetadataRetriever info/frame, Media3 Transformer trim + H.264 2.5 Mbps).
- core/util/BunnyApi.kt: POST /api/bunny-upload ticket, TUS 1 MB pieces via OkHttp (retry + HEAD resync), status poll.
- Repository: createVideo(), loadProfileName(); loadShorts hides Bunny videos newer than 15 min until play_720p.mp4 answers HEAD (like the web's Processing check). ShortsViewModel reloads when UploadManager.published changes. ShortsPlayerPool now rebinds when the video id of a page changes.
- Manifest: FileProvider (camera output), res/xml/file_paths.xml. Deps: media3-transformer/effect/common 1.5.1, okhttp 4.12.0. Navigation: UPLOAD route -> UploadScreen.
- Not done: real custom thumbnail on Bunny (needs a server endpoint), background/resumable upload after app close, sounds/effects/duet.

## Slice 1E - Premium Profile + write comments (DONE, not yet compiled)
- feature/profile: ProfileScreen (LazyVerticalGrid: cover, round avatar, name/@handle/bio, stats, Edit/Follow + Share, tabs Videos(long)/Shorts/Liked/Saved), ProfileViewModel, VideoViewerDialog (full-screen player from a tile, reuses ShortPage + ShortsPlayerPool), EditProfileSheet (photo/cover/bio).
- data: ProfileRepository + FirestoreProfileRepository (users/{uid}, followers = count of users whose `following` contains uid, videosBy/likedBy/savedBy, saveProfile merge), VideoParser.kt (shared parse), VideoRepository.addComment/notify, core/util/ImageUtil.kt (avatar 160 / cover 1000x340 JPEG data URL like the web).
- Route user/{uid} (Routes.user(uid)); Shorts @username tap opens that profile. CommentsSheet now writes comments (ShortsViewModel.comment). ShortVideo got savedBy/type/duration.

## Slice 1F - Home + Long videos (DONE, not yet compiled)
- feature/home: HomeScreen (+ VideoThumb, ChannelAvatar shared), HomeViewModel (loadLongs paging, reload on UploadManager.published).
- feature/watch: WatchScreen (ExoPlayer with own controls: play/pause, seek Slider, fullscreen via requestedOrientation + hidden system bars, quality ladder fallback), WatchViewModel (getVideo, Up Next via loadLongs, like/save/follow/comment with optimistic updates).
- Repository: loadLongs, getVideo, setSave. core/util/Misc.kt: ViewTracker, UserCache, Fmt.
- Navigation: HOME -> HomeScreen, route watch/{id} (bottom bar hidden), Profile tiles: long -> watch, short -> viewer dialog. Profile "Videos" tab = all videos.
- Manifest: MainActivity configChanges (no recreate on rotate).

## Slice 1G - Play Store final (DONE, not yet compiled)
- Start destination = HOME. Adaptive launcher icon (mipmap-anydpi-v26 + ic_launcher_foreground, bg color), PlayStore-icon-512.png opaque, core-splashscreen (Theme.ClipVerse.Starting on MainActivity, drawable-nodpi/splash_logo.png).
- versionCode 1 / versionName 1.0 (NOTE: Play already has 12 -> may need 13+). Release: minify + shrinkResources, signing from keystore.properties (not in project), lint non-blocking, proguard keeps data models.
- User-visible "coming" texts replaced by neutral "available on the ClipVerse website" texts.

## Slice 1H - Editor Level B (DONE, not yet compiled)
- New package feature/editor: EditModels (EditProject/Segment/TextItem/StickerItem/Filters, JSON draft), EditorFiles (copies in filesDir/editor + draft.json), EditorViewModel (stage PICK/EDIT/DETAILS, tools, autosave), EditorPlayback (ExoPlayer main + music + voice players, plays only kept parts), EditorScreen (stage with rotate/crop/filter preview, overlays, timeline), EditorPanels (tool panels), EditorExporter (Media3 Composition: parts > rotate > crop > size > filter > speed > overlay; music + voice as extra audio sequences), OverlayRenderer (texts + emoji into one bitmap), VoiceRecorder (MediaRecorder m4a).
- res/layout/editor_player.xml: PlayerView with texture_view (needed for live filter preview via layer paint).
- Upload: UploadViewModel removed; UploadScreen = Pick (+ draft card) > Editor > Details > Progress. UploadRequest(project). Plain (unedited) projects use the old trim/transcode path. Draft cleared after upload Done.
- AppNavigation: bottom bar hidden while EditorUi.fullScreen; Done screen opens Home for Long, Shorts for Short.
- Manifest: RECORD_AUDIO. versionCode 13.
- Risk: Media3 effect/transformer API names (EditedMediaItemSequence.Builder, ChannelMixingAudioProcessor, SpeedChangeEffect, Crop) not compile-checked.

## Version 22.1 (versionCode 55) - silent export drop + live chroma preview
- Export: every export now ends with an in-app ExportReport dialog (mode FULL / FALLBACK / PARTIAL / NO_OVERLAY / MAIN_ONLY / FAILED, every try with its reason, compositor + shader counters, "key keeps X% of picture"). Copy button + "Re-export (software)" button (forces frame-by-frame compositing that keeps overlays).
- Export: PipCompositorSettings counts which inputs the compositor asked for; a layer it never composited makes that mode fail so the ladder moves on (software compositing keeps overlays) instead of finishing silently without them.
- Preview: green screen is keyed on the CPU (ChromaCpu.kt, same maths as CHROMA_GLSL) and drawn by Compose (OverlayPreview.KeyedLayerView). Paused = exact frame decoded once (KeyedStill) and re-keyed on every slider move; playing = ImageReader frames keyed in PreviewVideoBlend.convert. GPU blend now only handles real blend modes.
- Chroma picker shows a small status line (path, frames, key ms) on the preview.
- NOT compiled / NOT run in the authoring environment (no Android SDK): build and test on a phone.

## Version 22.2 (versionCode 56)
- Export: audio-only sequences (music / voice / overlay sound) that begin after 0 s now force the audio track (fixes "If the first item in the sequence is a Gap ... forceAudioTrack" which sent the export to MAIN_ONLY).
- Preview key speed: paused frame max 400 px wide; plain-background pixels skip the spill / shadow work. (Measured on phone before: 347 ms at 540x960.) Not compiled here.

## Version 32.1 (versionCode 67) - CapCut-style media picker
- New MediaPicker.kt: "Add clip" opens ClipVerse's own picker: Videos and Photos are separate tabs, album menu ("Recent"), numbered select circles (= order of adding), picks kept across tabs, "Add (n)" bar. Uses MediaStore + Coil video frames.
- Manifest: READ_MEDIA_IMAGES / READ_MEDIA_VIDEO / READ_MEDIA_VISUAL_USER_SELECTED / READ_EXTERNAL_STORAGE (<=32). If access is denied the sheet offers "Use the phone's picker" (the old system picker).
- Google Play: READ_MEDIA_IMAGES/VIDEO need the "Photo and video permissions" declaration in Play Console (a video editor normally qualifies).
- Only "Add clip" uses it so far (overlay / photo sticker / extract audio still use the system picker). NOT compiled in the authoring environment: build and test on a phone.

## Version 32.2 (versionCode 68) - live filters + CapCut-style Filters panel
- Live preview: colour-grade filters (the 36 GradeLooks) use ONE shared LiveGradeEffect (GlEffects.kt, class LiveGrade). Picking a filter or moving the strength slider changes its settings in place: no setVideoEffects rebuild, no new shader. A paused picture is redrawn by PreviewController.redrawPaused(). Export still uses GradeEffect (same shader + maths). The 10 classic filters still rebuild the effect list (slower).
- Filters / Adjust no longer open a modal sheet: FilterPanel.kt replaces the timeline + toolbar (preview and play / undo stay visible). Tabs Filters | Adjust | tick, search, categories, 5-column tile grid with real frame thumbnails (cached), white frame on the chosen tile, strength slider, LUT import.
- EditorScreen: filterPanelOpen hides the timeline; LaunchedEffect keys use effective filter keys so switching between looks does not rebuild the chain.
- NOT compiled / NOT run in the authoring environment: build and test on a phone. Adjust sliders are not live yet (they still rebuild effects).

## Version 35 - real Background Remove, AutoCut, Home "Auto captions"
- Background Remove (BackgroundRemover.kt + BgRemoveDialog.kt): ML Kit selfie segmentation (bundled model, no server) per frame, background -> Blur / Black / White / Green; new H.264 clip, original sound copied. Clips up to 20 s. Dep: com.google.mlkit:segmentation-selfie:16.0.0-beta6. EditorViewModel.removeBackground(). The editor's "BG Remove" / "Background" buttons and the Home "Background Remove" tile open it.
- AutoCut (AutoCut.kt + EditorViewModel.autoCut()): decodes the clip sound (BeatDetector.loudness, now internal), cuts silent gaps > 0.6 s (0.15 s kept on each side). Opened from the Home "AutoCut" tile. Do AutoCut BEFORE adding captions/text (they are not moved).
- Home tiles "Auto captions (Urdu)", "AutoCut", "Background Remove" no longer say "Soon": core/pro/PendingAuto.kt hands the action to the editor, which runs it when the clip is loaded.
- NOT compiled / NOT run in the authoring environment: build and test on a phone.
- Version 35 also: Auto Enhance (AutoEnhance.kt): "Auto" next to "Reset" in Adjust; measures ~6 frames (brightness, contrast, colourfulness, cast) and sets the Adjust sliders. Licensed music is planned for the END (needs a Jamendo/Pixabay key).
- Version 35 also: Stock photos & videos (Pixabay): Edit tab > "Stock" (StockDialog.kt, StockApi.kt, EditorViewModel.addStock). Server: server-add/api/stock.js -> put in website repo as api/stock.js and set Vercel env PIXABAY_API_KEY (never in the app). Pixabay rules: 24 h cache (s-maxage=86400), "Photos and videos from Pixabay" shown, files downloaded into the app. Pixabay API has NO music.

## Version 36 - CapCut-style Text to Speech screen (NOT compiled here: no Android SDK; CI will compile)
- New TextToSpeechScreen.kt (full-screen Dialog): back / "Text to Speech" / Next (purple-blue gradient), big text box with 0/1000 counter and the hint "No text yet, text will be shown here", "Voice" row of 8 cards (Dream, Smooth, Adam, Liam, Elegant, Warm, Cheerful, Deep: purple border when selected, small play button = preview), Language chips (English / Urdu / Hindi), "Generating voice..." overlay. Voices = the phone's own TextToSpeech engine: card N uses the N-th installed offline voice of the language (wraps around) plus its own pitch and speed.
- Audio tab > "Text to Speech" now opens this screen (EditorScreen: EditorDialog.Tts). The old simple TtsDialog + EditorViewModel.textToSpeech() are still in the code, unused.
- EditorViewModel.addSpeechTrack(): synthesizes into filesDir/tts/*.wav and adds a normal AudioItem (track 1, or an extra track) at the playhead. It is NOT joined to any text clip, so no "compound clip" duration error. Same track rule as sound effects (free = 1 audio track, Pro = up to MAX_TRACKS).
- AudioItem.waveform (default false) + AudioWaveform.kt: the bar of a generated voice shows its waveform (SoundLane in TimelineTracks.kt). Move / cut start+end / volume / fade / delete / play = the existing audio-bar tools.
- Not done: studio-quality cloud voices (would need a TTS API key + a server-add/api/tts.js endpoint).

## Version 38 - ElevenLabs voices (branch tts-feature only; NOT compiled here, CI compiles)
- The user's own ElevenLabs key is typed in Settings (Profile > ⋮ menu > Settings). It is NEVER in the code or repo: ElevenLabsKey (core/util/ElevenLabs.kt) keeps it in a file in noBackupFilesDir on the phone only (not in cloud backup). Sent only to api.elevenlabs.io (header xi-api-key). Never logged.
- New feature/settings/SettingsScreen.kt (Routes.SETTINGS, replaces the ComingSoon placeholder): masked "ElevenLabs API Key" box (Show / Save / Clear) and a "Test Voice" button that says "Hi, Hello, Welcome to ClipVerse" with Rachel.
- ElevenLabsApi.speak(): POST /v1/text-to-speech/{voice_id}?output_format=mp3_44100_128. Model: eleven_multilingual_v2 for English/Hindi, eleven_v3 for Urdu. Server error message is shown to the user (a quota problem often comes back as HTTP 401).
- Voice cards: Dream = Rachel (21m00Tcm4TlvDq8ikWAM), Adam = Adam (pNInz6obpgDQGcFmaJgB), Liam = Liam (TX3LPaxmHKxFdv7VOQHJ); TtsVoice.elevenId. Other 5 cards stay phone voices. No key saved -> toast + phone voice. Card preview of an ElevenLabs card = fixed short sample, cached per voice+model in cacheDir (credits used once).
- addSpeechTrack: ElevenLabs result is an mp3 in filesDir/tts; AudioWaveform now falls back to BeatDetector.loudness for non-wav files. Track rule unchanged (free = 1 audio track).
- Rachel and Adam are "legacy" voices in the ElevenLabs docs (still available, but ElevenLabs may change this).

## Version 39 - AI voices through the ClipVerse server (branch tts-feature only)
- The app has NO ElevenLabs key any more (key box removed from Settings and the Text to Speech screen; ElevenLabsKey deleted).
- core/util/ElevenLabs.kt ElevenLabsApi talks to POST /api/tts (clipverse.click, fallback clipverse-pwa-v7.vercel.app) with the Firebase login token.
  Results: Ok(remaining) / Limit ("Daily limit reached") / NoLogin / Fail. On anything but Ok the same text is made with the phone voice.
- Card preview of Dream/Adam/Liam = server sample (fixed text chosen by the server, not counted), cached in cacheDir.
- Settings shows "Characters left today: N / 500" and a Test Voice button (server sample).
- Server: website repo api/tts.js. Vercel env: ELEVENLABS_API_KEY, FIREBASE_SERVICE_ACCOUNT (same as api/push.js), optional TTS_DAILY_LIMIT (500).
  Firestore (written by the server only): tts_usage/<uid>_<date> {uid, date, chars}; tts_logs/<id> {user_id, characters, date, voice, status ok|limit|sample|error, sample, at}. Date = Pakistan date.

## Version 5.0 (ClipVerse versionCode 76) + VEXORA Creative Studio 1.0 (its own app)
- The editor left ClipVerse and is its own app: **VEXORA Creative Studio**, package **com.vexora.studio**, built from this same
  code with `-Pvexora` (app/build.gradle.kts). Without the switch the build is ClipVerse, as before (same tasks and outputs).
  - VEXORA: own manifest src/vexora/AndroidManifest.xml (launcher vexora/VexoraHomeActivity: logo, Start editing = studio/StudioActivity,
    account = ClipVerse login via VexoraAuthActivity + AuthScreen), own name/icon (src/vexora/res, src/vexoraName/res, src/vexoraLocal/res),
    versionCode 1 / 1.0. Firebase values come from app/vexora-google-services.json (add Android app com.vexora.studio in Firebase project
    clipverse-df27c and download it), else the ClipVerse ones (login works; Google sign-in needs VEXORA's own entry + SHA-1).
    AdMob: VEXORA_ADMOB_APP_ID / VEXORA_ADMOB_INTERSTITIAL_ID (test ids until set). CI: .github/workflows/vexora-release.yml.
  - Studio texts: VEXORA (watermark, gallery folder Movies/Pictures/Music/VEXORA, About). Export "Post to ClipVerse" hands the video
    to the ClipVerse app (vexora/VexoraLink.postToClipVerse, FileProvider files/studio/post), or opens ClipVerse's Play page.
  - ClipVerse: Studio activities removed from its manifest; Edit tab routes (EDITOR, PRO hub) removed from AppNavigation; side rail
    "Pro" is now the VEXORA button (VexoraLink.openVexora: the app, else its Play page). "+" = choose -> post screen with Trim
    (RangeSlider) -> upload; "Edit in VEXORA" button. ClipVerse receives ACTION_SEND video/* (vexora/SharedVideo) -> post screen.
  - Tests: test/vexora/VexoraTest.kt, test/studio/TimelineScrollTest.kt (tracks scroll up/down; check in every editor update).
