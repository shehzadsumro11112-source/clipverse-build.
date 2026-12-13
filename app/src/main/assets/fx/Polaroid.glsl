// ClipVerse effect: Polaroid (Retro)
vec3 effect(vec2 uv) { vec3 c = C(uv); c = c * vec3(1.05, 1.0, 0.92) + vec3(0.06, 0.04, 0.0); c = mix(vec3(luma(c)), c, 0.8); return mix(c, vec3(0.5) + (c - 0.5) * 0.85, 0.5); }
