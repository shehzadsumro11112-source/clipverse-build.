#!/usr/bin/env bash
# ClipVerse: is this server closed for strangers?     bash ~/clipverse-account/tools/security-check.sh
# It only LOOKS, it changes nothing. It prints no keys, no passwords and no addresses, so a screenshot of it is safe to send.
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
bad=0
good() { printf '\033[32m OK  \033[0m %s\n' "$*"; }
warn() { printf '\033[33m LOOK\033[0m %s\n' "$*"; bad=$((bad + 1)); }
info() { printf '      %s\n' "$*"; }
code() { curl -s -m 10 -o /dev/null -w '%{http_code}' "$@" 2>/dev/null || true; }
S=""; command -v sudo >/dev/null && sudo -n true 2>/dev/null && S="sudo -n"
echo "== ClipVerse security check (looks only, changes nothing)"

# 1. login to this computer
C="$($S sshd -T 2>/dev/null || $S /usr/sbin/sshd -T 2>/dev/null || true)"
if [ -z "$C" ]; then warn "SSH settings could not be read"
else
  if printf '%s\n' "$C" | grep -qi '^passwordauthentication no'; then good "SSH: only with your key, no password login"; else warn "SSH: login with a PASSWORD is possible"; fi
  case "$(printf '%s\n' "$C" | awk 'tolower($1)=="permitrootlogin"{print tolower($2)}')" in no|prohibit-password|without-password|forced-commands-only) good "SSH: root cannot come in with a password";; *) warn "SSH: root may log in with a password";; esac
fi
K="$(cat "$HOME/.ssh/authorized_keys" 2>/dev/null | grep -cvE '^[[:space:]]*(#|$)' || true)"; info "keys that may log in as $(whoami): ${K:-0}"
T="$($S journalctl -u sshd -u ssh --since '24 hours ago' --no-pager 2>/dev/null | grep -ciE 'failed|invalid user' || true)"; info "wrong logins tried by strangers in 24 hours: ${T:-0} (some hundred are normal)"

# 2. doors to the internet
O="$($S ss -ltnH 2>/dev/null | awk '{print $4}' | grep -vE '^(127\.|\[::1\]|\[::ffff:127\.)' | sed -E 's/.*:([0-9]+)$/\1/' | sort -un | tr '\n' ' ')"
info "ports that listen for everybody: ${O:-none}"
if command -v firewall-cmd >/dev/null && $S firewall-cmd --state >/dev/null 2>&1; then
  good "firewall is on"; FO="$($S firewall-cmd --list-ports 2>/dev/null) $($S firewall-cmd --list-services 2>/dev/null)"; info "firewall lets in: $FO"
  for p in $O; do case " $FO " in *" $p/tcp "*) case "$p" in 22|80|443) ;; *) warn "port $p is open to the internet" ;; esac ;; esac; done
else
  R="$($S iptables -S INPUT 2>/dev/null | grep -cE 'DROP|REJECT' || true)"
  if [ "${R:-0}" -gt 0 ]; then good "firewall is on (iptables)"; else warn "no firewall on this computer (only the one of Oracle)"; fi
fi

# 3. secret files: only you may read them
n=0
while IFS= read -r f; do
  [ -n "$f" ] || continue
  m="$(stat -c %a "$f" 2>/dev/null)"; case "$m" in ?00) ;; *) n=$((n + 1)); warn "can be read by other users ($m): ${f/#$HOME/~}" ;; esac
done < <(find "$HOME" -maxdepth 4 \( -name node_modules -o -name .cache -o -name .npm \) -prune -o -type f \( -name '.env' -o -name '*.env' -o -iname '*service*account*.json' -o -name '*firebase-adminsdk*.json' -o -name 'id_rsa' -o -name 'id_ed25519' \) -print 2>/dev/null)
[ "$n" -gt 0 ] || good "secret files: only your user can read them"
case "$(stat -c %a "$HOME" 2>/dev/null)" in *[1-7]) info "(other users of this computer can look into your home folder)" ;; esac

# 4. the video server, asked like a stranger without login
V=http://127.0.0.1:3000
if [ "$(code "$V/config")" = 200 ]; then
  a="$(code -X POST -H 'Content-Type: video/mp4' --data-binary '' "$V/upload")"; b="$(code -X POST "$V/upload-finish?id=check0000000000&n=1&ct=video/mp4")"; c="$(code -X PUT -H 'Content-Type: application/octet-stream' --data-binary '' "$V/upload-chunk?id=check0000000000&i=0&n=1")"
  case "$a$b$c" in *2[0-9][0-9]*) warn "video server takes uploads WITHOUT login ($a $b $c)" ;; *401*|*403*) good "video server: no upload without login ($a $b $c)" ;; *) info "video server answers a stranger with $a $b $c" ;; esac
  L=""; for p in '/.env' '/server.js' '/package.json' '/.git/config' '/uploads/' '/uploads/videos/' '/uploads/videos/..%2f..%2f.env' '/uploads/..%2f.env' '/uploads/videos/%2e%2e/%2e%2e/.env'; do [ "$(code --path-as-is "$V$p")" = 200 ] && L="$L $p"; done
  if [ -n "$L" ]; then warn "video server shows files it should not:$L"; else good "video server shows only videos"; fi
else info "video server (port 3000) did not answer"; fi

# 5. updates and strange programs
if systemctl is-enabled dnf-automatic.timer dnf-automatic-install.timer unattended-upgrades 2>/dev/null | grep -q enabled; then good "security updates come by themselves"; else warn "security updates do NOT come by themselves"; fi
info "computer runs since: $(uptime -p 2>/dev/null)"
info "busiest programs: $(ps -eo comm,pcpu --sort=-pcpu 2>/dev/null | awk 'NR>1 && NR<6{printf "%s %s%%  ", $1, $2}')"
command -v pm2 >/dev/null && info "pm2 apps: $(pm2 jlist 2>/dev/null | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{console.log(JSON.parse(s.slice(s.indexOf("["))).map(a=>a.name+" "+a.pm2_env.status).join(", "))}catch(e){console.log("?")}})' 2>/dev/null)"
echo; if [ "$bad" = 0 ]; then echo "== All closed."; else echo "== $bad point(s) to LOOK at. Send a screenshot of this to Claude."; fi
exit 0
