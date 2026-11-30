@echo off
REM ClipVerse Native - APK + AAB banane ki script (Windows). Android SDK + JDK 17 chahiye (Android Studio install ho to kaafi).
cd /d "%~dp0"
if not exist app\google-services.json (
  echo ERROR: app\google-services.json nahi mili. Pehle isko app folder me rakho.
  pause & exit /b 1
)
if not exist gradlew.bat (
  echo gradlew nahi hai, Gradle 8.11.1 se wrapper bana raha hoon...
  call gradle wrapper --gradle-version 8.11.1
  if errorlevel 1 (
    echo Gradle install nahi hai. Ya to Gradle 8.11.1 install karo ya Android Studio me Build menu use karo.
    pause & exit /b 1
  )
)
call gradlew.bat assembleDebug
if errorlevel 1 ( echo APK BUILD FAIL - upar ka error text bhejo. & pause & exit /b 1 )
call gradlew.bat bundleRelease
if errorlevel 1 ( echo AAB BUILD FAIL - upar ka error text bhejo. & pause & exit /b 1 )
echo.
echo APK (test, phone me install): app\build\outputs\apk\debug\app-debug.apk
echo AAB (Play Store; signed agar keystore.properties hai, warna unsigned - tab Android Studio me Build ^> Generate Signed App Bundle): app\build\outputs\bundle\release\app-release.aab
pause
