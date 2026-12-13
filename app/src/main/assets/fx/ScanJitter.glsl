// ClipVerse effect: ScanJitter (Glitch)
vec3 effect(vec2 uv) { float t = floor(time * 15.0); float row = floor(uv.y * 60.0); float j = (rnd(vec2(row, t)) - 0.5) * 0.03 * step(0.7, rnd(vec2(t, row * 0.3))); return C(uv + vec2(j, 0.0)) * (0.9 + 0.1 * sin(uv.y * 800.0)); }
