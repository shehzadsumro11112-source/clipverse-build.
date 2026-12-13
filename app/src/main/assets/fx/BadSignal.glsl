// ClipVerse effect: BadSignal (Glitch)
vec3 effect(vec2 uv) { float t = time; float roll = fract(t * 0.3); float band = smoothstep(0.0, 0.03, abs(uv.y - roll)); vec2 w = vec2(sin(uv.y * 30.0 + t * 20.0) * 0.004 + (1.0 - band) * 0.05, 0.0); vec3 c = C(uv + w); c += (rnd(uv * 400.0 + t) - 0.5) * 0.15; return c * (0.85 + 0.15 * band); }
