#!/usr/bin/env bash
# ClipVerse account service (forgot password with an email code). Its own folder, its own PM2 app, its own address:
#   https://account.clipverse.duckdns.org   ->   127.0.0.1:3200
# Run as your normal user (opc):   bash ~/clipverse-account/deploy.sh
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP=clipverse-account
PORT=3200
DOMAIN=account.clipverse.duckdns.org
say()  { printf '\n\033[1m== %s\033[0m\n' "$*"; }
fail() { printf '\n\033[31mERROR: %s\033[0m\n' "$*" >&2; exit 1; }
export PATH="$HOME/.local/bin:$PATH"
[ "$(id -u)" -ne 0 ] || fail "Do not run this as root. Use your normal user (opc)."
command -v node >/dev/null || fail "node is not installed."
command -v pm2  >/dev/null || fail "pm2 is not installed."
cd "$DIR"

# ---- settings (.env): made once; Firebase file and Gmail are taken over from the old place if they were there
ENV="$DIR/.env"
OLD="$HOME/clipclaud/backend/.env"
touch "$ENV"; chmod 600 "$ENV"
getv() { grep -E "^$1=" "$2" 2>/dev/null | tail -1 | cut -d= -f2- || true; }
setv() { sed -i "/^$1=/d" "$ENV"; printf '%s=%s\n' "$1" "$2" >> "$ENV"; }
[ -n "$(getv PORT "$ENV")" ] || setv PORT "$PORT"
if [ -z "$(getv FIREBASE_SERVICE_ACCOUNT_FILE "$ENV")" ]; then
  SA="$(getv FIREBASE_SERVICE_ACCOUNT_FILE "$OLD")"
  if [ -z "$SA" ] || [ ! -f "$SA" ]; then
    SA="$(grep -ls '"project_id": *"clipverse-df27c"' "$HOME"/*.json "$HOME"/*/*.json 2>/dev/null | grep -v node_modules | head -1 || true)"
  fi
  [ -n "$SA" ] && [ -f "$SA" ] || fail "ClipVerse Firebase key file (service-account JSON) not found. Put its path in $ENV as FIREBASE_SERVICE_ACCOUNT_FILE=..."
  setv FIREBASE_SERVICE_ACCOUNT_FILE "$SA"
fi
if [ -z "$(getv CV_MAIL_USER "$ENV")" ] && [ -n "$(getv CV_MAIL_USER "$OLD")" ]; then
  setv CV_MAIL_USER "$(getv CV_MAIL_USER "$OLD")"
  setv CV_MAIL_PASS "$(getv CV_MAIL_PASS "$OLD")"
fi
# Copyright check uses Gemini: the same Gemini key you already set on this server is taken over once
if [ -z "$(getv GEMINI_API_KEY "$ENV")" ] && [ -n "$(getv GEMINI_API_KEY "$OLD")" ]; then
  setv GEMINI_API_KEY "$(getv GEMINI_API_KEY "$OLD")"
fi
mkdir -p "$DIR/data" && chmod 700 "$DIR/data"
# the Firebase key file: only this user may read it
KF="$(getv FIREBASE_SERVICE_ACCOUNT_FILE "$ENV")"; [ -O "$KF" ] && chmod 600 "$KF" || true
# ClipClaud does not keep ClipVerse's Gmail any more
if [ -f "$OLD" ] && grep -qE '^CV_MAIL_' "$OLD"; then sed -i '/^CV_MAIL_USER=/d;/^CV_MAIL_PASS=/d' "$OLD"; fi

say "Installing packages"
npm install --omit=dev --no-audit --no-fund --loglevel=error   # also ffmpeg (pictures from videos for the copyright check)

say "Voice tools (Voice only / Remove vocals)"
mkdir -p "$DIR/voice"
echo "server: $(uname -m), $(nproc) CPU, RAM $(awk '/MemTotal/{printf "%d", $2/1024}' /proc/meminfo) MB, free disk $(df -h "$HOME" | awk 'NR==2{print $4}')"
if [ -f "$DIR/voice/ready" ]; then echo "voice tools: ON"
elif pgrep -f setup-voice.sh >/dev/null; then echo "voice setup is still running. Check: tail -3 $DIR/voice/setup.log"
else
  nohup bash "$DIR/voice/setup-voice.sh" > "$DIR/voice/setup.log" 2>&1 < /dev/null &
  echo "voice setup started in the background (10-20 minutes). Check later: tail -3 $DIR/voice/setup.log"
fi

say "Starting $APP"
if pm2 describe "$APP" >/dev/null 2>&1; then pm2 restart "$APP" --update-env >/dev/null; else pm2 start server.js --name "$APP" --max-memory-restart 150M >/dev/null; fi
pm2 save >/dev/null 2>&1 || true

# ---- HTTPS addresses (one time each): a site block in Caddy, checked before it is used; on any problem the old file comes back
CF="${CADDYFILE:-}"
if [ -z "$CF" ]; then for f in /etc/caddy/Caddyfile "$HOME/Caddyfile" "$HOME/caddy/Caddyfile"; do if sudo test -f "$f"; then CF="$f"; break; fi; done; fi
[ -n "$CF" ] || fail "Caddyfile not found. Run:  CADDYFILE=/path/to/Caddyfile bash $DIR/deploy.sh"
add_site() { # domain
  local D="$1"
  sudo grep -qE "^[[:space:]]*$D[[:space:]]*\{" "$CF" && return 0
  local BACKUP="$CF.before-account.$(date +%Y%m%d%H%M%S)"
  sudo cp "$CF" "$BACKUP"
  say "Adding $D to Caddy (backup: $BACKUP)"
  printf '\n# ClipVerse account service (added by clipverse-account/deploy.sh)\n%s {\n\treverse_proxy 127.0.0.1:%s\n}\n' "$D" "$PORT" | sudo tee -a "$CF" >/dev/null
  local CADDY_BIN; CADDY_BIN="$(command -v caddy || true)"
  [ -n "$CADDY_BIN" ] || { sudo cp "$BACKUP" "$CF"; fail "caddy not found."; }
  if ! OUT="$(sudo "$CADDY_BIN" validate --config "$CF" --adapter caddyfile 2>&1)"; then
    echo "$OUT" | tail -n 8; sudo cp "$BACKUP" "$CF"
    fail "Caddy did not accept it, so the old file was put back (ClipVerse videos are not affected)."
  fi
  if systemctl is-active --quiet caddy 2>/dev/null; then sudo systemctl reload caddy; else sudo "$CADDY_BIN" reload --config "$CF" --adapter caddyfile; fi
}
add_site "$DOMAIN"
# legal pages on ClipVerse's own domain (needs the DNS record: policy  CNAME  clipverse.duckdns.org)
POLICY=policy.clipverse.click
if getent hosts "$POLICY" >/dev/null 2>&1; then add_site "$POLICY"; else echo "(skipping $POLICY: its DNS record is not there yet; run deploy again after adding it)"; fi

# share links (needs the DNS record: v  CNAME  clipverse.duckdns.org)
SHARE=v.clipverse.click
if getent hosts "$SHARE" >/dev/null 2>&1; then add_site "$SHARE"; else echo "(skipping $SHARE: its DNS record is not there yet; run deploy again after adding it)"; fi

say "Checking"
# the server can be slow while the voice setup installs in the background: wait up to 60 s
H=""
for i in $(seq 1 20); do sleep 3; H="$(curl -fsS -m 5 "http://127.0.0.1:$PORT/health" 2>/dev/null || true)"; [ -n "$H" ] && break; done
[ -n "$H" ] || { pm2 logs "$APP" --lines 20 --nostream; fail "$APP did not start (see above)."; }
echo "local: $H"
for i in 1 2 3 4 5 6; do
  W="$(curl -fsS "https://$DOMAIN/health" 2>/dev/null || true)"
  [ -n "$W" ] && break; sleep 5
done
echo "https: ${W:-not ready yet (Caddy may still be getting the certificate; try again in a minute)}"
PP="$(curl -s -o /dev/null -w '%{http_code}' "https://$POLICY/privacy-policy" 2>/dev/null || true)"
echo "privacy policy: https://$POLICY/privacy-policy -> ${PP:-no answer}"
case "$H" in *'"mail":true'*) say "Done. Forgot password codes are ON." ;;
  *) say "Done, but email is not set yet. Run the MAIL command, then: pm2 restart $APP --update-env" ;; esac
case "$H" in *'"copyright":{"on":true'*) say "Copyright check is ON, softer since January 2027 (a few videos per minute; see: node ~/clipverse-account/tools/list.js)" ;;
  *) say "Copyright check is OFF: no Gemini key. Run the GEMINI command." ;; esac
case "$H" in *'"music":{"on":true'*) say "Music check is ON (copyrighted songs: video stays, sound off for others)" ;; esac
case "$H" in *'"videos":true'*) say "Stock photos + videos are ON (Pixabay)" ;;
  *) say "Stock photos are ON. Stock videos need the free Pixabay key (PIXABAY command)." ;; esac
case "$H" in *'"songs":{"on":true'*) say "AI songs are ON (paid model; the app shows the button)" ;;
  *) say "AI songs are OFF: the free music model ended. The app (5.1.5 and newer) hides the button." ;; esac
# a new address needs its HTTPS certificate first: wait up to a minute for it
AL=""
if getent hosts "$SHARE" >/dev/null 2>&1; then
  for i in $(seq 1 12); do AL="$(curl -fsS -m 20 "https://$SHARE/.well-known/assetlinks.json" 2>/dev/null || true)"; [ -n "$AL" ] && break; sleep "${CERT_WAIT:-5}"; done
fi
if [ -n "$AL" ]; then
  say "Share links are ON: https://$SHARE"
  echo "app keys listed (first letters):"; printf '%s' "$AL" | grep -oE '([0-9A-F]{2}:){31}[0-9A-F]{2}' | cut -c1-23 || true
elif getent hosts "$SHARE" >/dev/null 2>&1; then
  say "Share links: the DNS record is fine, only the HTTPS certificate is not ready yet. Look again in a few minutes: https://$SHARE/.well-known/assetlinks.json"
else
  say "Share links: the DNS record is missing (Type CNAME, Name v, Value clipverse.duckdns.org). Add it, then deploy again."
fi

# wish videos: the page behind the link that goes with every wish video
if getent hosts "$SHARE" >/dev/null 2>&1; then
  WC="$(curl -s -m 15 -o /dev/null -w '%{http_code}' "https://$SHARE/w/gold" 2>/dev/null || true)"
  if [ "$WC" = 200 ]; then say "Wish videos are ON: https://$SHARE/w   (numbers: https://$SHARE/w/stats)"
  else say "Wish videos: the page does not answer yet (${WC:-no answer}). Try again in a minute: https://$SHARE/w"; fi
fi

# Add sound: ClipVerse's own beats and the most used sounds
BE="$(curl -s -m 15 -o /dev/null -w '%{http_code}' "https://$DOMAIN/desi/list.json" 2>/dev/null || true)"
case "$H$BE" in *'"beats":'*200) say "Add sound is ON: $(printf '%s' "$H" | grep -oE '"beats":[0-9]+' | cut -d: -f2) Desi beats and songs" ;; *) say "Add sound: the beats do not answer yet (${BE:-no answer}). Try again in a minute: https://$DOMAIN/desi/list.json" ;; esac

# Catch It and One Roof: clips between friends
if getent hosts "$SHARE" >/dev/null 2>&1; then
  TC="$(curl -s -m 15 -o /dev/null -w '%{http_code}' "https://$SHARE/c" 2>/dev/null || true)"; TR="$(curl -s -m 15 -o /dev/null -w '%{http_code}' "https://$SHARE/r" 2>/dev/null || true)"
  if [ "$TC$TR" = 200200 ]; then say "Catch It and One Roof links are ON: https://$SHARE/c and https://$SHARE/r   (numbers: https://$SHARE/together/stats)"
  else say "Catch It / One Roof: the pages do not answer yet ($TC $TR). Try again in a minute: https://$SHARE/c"; fi
fi

# Messages: the rules of the database (who may read and write what); the old ones are kept, and rules changed by hand are not touched
RULES="$(node "$DIR/tools/rules.js" 2>&1 || true)"
case "$H" in *'"realViews":true'*) say "Real views are counted: money only from people with a login, once for each video" ;; esac
say "Database rules (security)"
printf '%s\n' "$RULES" | grep -v '^$' | tail -n 4
case "$H" in *'"chat":true'*) echo "Notifications for messages are ON" ;; esac
case "$H" in *'"adminTools":true'*) say "Admin Panel: taking videos away and putting them back is ON (app 5.10.0 and newer)" ;; esac

# ---- can a stranger (no login) read private data? Only asks "open or closed" (the HTTP status), reads nothing.
PID="$(node -p 'JSON.parse(require("fs").readFileSync(process.argv[1], "utf8")).project_id' "$(getv FIREBASE_SERVICE_ACCOUNT_FILE "$ENV")" 2>/dev/null || true)"
probe() { curl -s -m 10 -o /dev/null -w '%{http_code}' "https://firestore.googleapis.com/v1/projects/$PID/databases/(default)/documents/$1?pageSize=1" 2>/dev/null || true; }
if [ -z "$PID" ] || [ "$(probe videos)" != 200 ]; then
  say "Private data check: could not be done now (no answer from the database)."
else
  OPEN=""
  for c in creator_applications users_private cv_password_codes videos_hidden videos_removed notifications visits reports chats payouts api_usage tts_logs tts_usage video_views creator_views; do
    if [ "$(probe "$c")" = 200 ]; then OPEN="$OPEN $c"; fi
  done
  if [ -n "$OPEN" ]; then say "WARNING: anyone can read this WITHOUT login:$OPEN  (send this line to Claude)"
  else say "Private data is CLOSED for people without login (applications, password codes, hidden videos, private profiles)"; fi
fi
