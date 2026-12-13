// ClipVerse effect: Cinematic (Basic)
vec3 effect(vec2 uv) { if (abs(uv.y - 0.5) > 0.38) return vec3(0.0); vec3 c = C(uv); return c * vec3(1.03, 1.0, 0.95) + vec3(-0.02, 0.0, 0.03) * (1.0 - luma(c)); }
