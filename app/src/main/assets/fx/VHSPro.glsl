// ClipVerse effect: VHSPro (Retro)
vec3 effect(vec2 uv) { vec2 w = vec2(sin(uv.y * 40.0 + time * 8.0) * 0.0015, 0.0); vec3 c = vec3(C(uv + w + vec2(0.004, 0.0)).r, C(uv + w).g, C(uv + w - vec2(0.004, 0.0)).b); c *= 0.92 + 0.08 * sin(uv.y / px.y * 1.5); c += (rnd(uv * 500.0 + time) - 0.5) * 0.08; return c * vec3(1.05, 0.98, 0.95); }
