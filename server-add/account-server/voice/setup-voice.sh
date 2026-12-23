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
# the small CPU-only torch + a torchvision built for the SAME torch (a mismatch gives "torchvision::nms does not exist")
"$V/venv/bin/pip" install -q torch torchvision --index-url https://download.pytorch.org/whl/cpu || { echo "TORCH_FAILED"; exit 1; }
if ! "$V/venv/bin/pip" install -q "audio-separator[cpu]" audioread; then
  # diffq (only for Demucs models, not for our MDX voice model) needs a C compiler to build here: use a placeholder for it
  echo "== retrying without diffq"
  "$V/venv/bin/python" - "$V" <<'PY'
import sys, zipfile, os
name = 'diffq-0.2.4'
f = os.path.join(sys.argv[1], name + '-py3-none-any.whl')
with zipfile.ZipFile(f, 'w') as z:
    z.writestr(name + '.dist-info/METADATA', 'Metadata-Version: 2.1\nName: diffq\nVersion: 0.2.4\nSummary: placeholder (not used by the MDX voice model)\n')
    z.writestr(name + '.dist-info/WHEEL', 'Wheel-Version: 1.0\nGenerator: clipverse\nRoot-Is-Purelib: true\nTag: py3-none-any\n')
    z.writestr(name + '.dist-info/RECORD', name + '.dist-info/METADATA,,\n' + name + '.dist-info/WHEEL,,\n' + name + '.dist-info/RECORD,,\n')
PY
  "$V/venv/bin/pip" install -q "$V/diffq-0.2.4-py3-none-any.whl" && rm -f "$V/diffq-0.2.4-py3-none-any.whl"
  "$V/venv/bin/pip" install -q "audio-separator[cpu]" audioread || { echo "PIP_FAILED"; exit 1; }
fi
# audio-separator may have pulled a torchvision from PyPI: put the matching CPU pair back
"$V/venv/bin/python" -c "import torch, torchvision.ops; torchvision.ops.nms" 2>/dev/null || \
  "$V/venv/bin/pip" install -q --force-reinstall --no-deps torch torchvision --index-url https://download.pytorch.org/whl/cpu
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
