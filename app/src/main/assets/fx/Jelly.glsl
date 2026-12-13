// ClipVerse effect: Jelly (Distortion)
vec3 effect(vec2 uv) { vec2 p = uv - 0.5; float s = 1.0 + 0.06 * sin(time * 6.0); return C(0.5 + vec2(p.x * s, p.y / s) + vec2(sin(uv.y * 6.0 + time * 6.0) * 0.01, 0.0)); }
