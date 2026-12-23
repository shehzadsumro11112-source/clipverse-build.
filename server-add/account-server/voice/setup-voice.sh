#!/usr/bin/env bash
# One-time setup of the ClipVerse voice tools (Voice only / Remove vocals) on this server. Runs in the background
# from deploy.sh; log: ~/clipverse-account/voice/setup.log. When it works it writes voice/ready.
set -uo pipefail
V="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MODEL="${VOICE_MODEL:-UVR-MDX-NET-Voc_FT.onnx}"
echo "== $(date) voice setup: $(uname -m), $(nproc) CPU, $(awk '/MemTotal/{printf "%d MB", $2/1024}' /proc/meminfo) RAM"
MEM=$(awk '/MemTotal/{print int($2/1024)}' /proc/meminfo)
SWAP=$(awk '/SwapTotal/{print int($2/1024)}' /proc/meminfo)
if [ $((MEM + SWAP)) -lt 2200 ]; then echo "TOO_SMALL: this server has too little memory for the voice tools."; exit 1; fi
PY=""
for p in python3.12 python3.11 python3.10; do command -v $p >/dev/null && { PY=$p; break; }; done
if [ -z "$PY" ]; then
  echo "== installing Python 3.11"
  if command -v dnf >/dev/null; then sudo -n dnf install -y python3.11 python3.11-pip >/dev/null 2>&1 || true
  elif command -v apt-get >/dev/null; then sudo -n apt-get update -qq && sudo -n apt-get install -y -qq python3-venv python3-pip >/dev/null 2>&1 || true; fi
  for p in python3.12 python3.11 python3.10 python3; do command -v $p >/dev/null && $p -c 'import sys; sys.exit(0 if sys.version_info >= (3,10) else 1)' && { PY=$p; break; }; done
fi
[ -n "$PY" ] || { echo "NO_PYTHON: Python 3.10+ could not be installed."; exit 1; }
echo "== python: $($PY --version)"
[ -x "$V/venv/bin/python" ] || $PY -m venv "$V/venv" || { echo "NO_VENV"; exit 1; }
"$V/venv/bin/pip" install -q --upgrade pip wheel
if [ "$(uname -m)" = "x86_64" ]; then
  # the small CPU-only torch (the normal one is 2+ GB of GPU code)
  "$V/venv/bin/pip" install -q torch --index-url https://download.pytorch.org/whl/cpu || { echo "TORCH_FAILED"; exit 1; }
fi
"$V/venv/bin/pip" install -q "audio-separator[cpu]" audioread || { echo "PIP_FAILED"; exit 1; }
mkdir -p "$V/models" "$V/test"
FF="$(cd "$V/.." && node -e 'console.log(require("ffmpeg-static")||"")' 2>/dev/null)"
[ -n "$FF" ] && export PATH="$(dirname "$FF"):$PATH"
command -v ffmpeg >/dev/null || { echo "NO_FFMPEG"; exit 1; }
echo "== test (downloads the model once)"
ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=440:duration=6" -ac 2 -ar 44100 "$V/test/t.wav"
if OUT="$(cd "$V" && timeout 900 "$V/venv/bin/python" sep.py "$V/test/t.wav" "$V/test" "$MODEL" 2>&1 | tail -1)" && echo "$OUT" | grep -q vocals; then
  printf '%s\n%s\n' "$V/venv/bin/python" "$MODEL" > "$V/ready"
  rm -rf "$V/test"
  echo "READY: voice tools are on."
else
  echo "$OUT"; echo "TEST_FAILED"; exit 1
fi
