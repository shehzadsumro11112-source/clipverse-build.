// ClipVerse effect: Frame (Basic)
vec3 effect(vec2 uv) { vec2 d = min(uv, 1.0 - uv) / vec2(1.0 / ratio, 1.0); float m = step(0.035, min(d.x, d.y)); return mix(vec3(1.0), C((uv - 0.5) * 1.08 + 0.5), m); }
