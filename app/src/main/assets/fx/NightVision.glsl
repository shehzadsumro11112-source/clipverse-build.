// ClipVerse effect: NightVision (Basic)
vec3 effect(vec2 uv) { float l = luma(C(uv)) * 1.6; vec3 c = vec3(0.1, 1.0, 0.2) * l; c += (rnd(uv * 400.0 + time) - 0.5) * 0.2; c *= 1.0 - smoothstep(0.35, 0.75, length((uv - 0.5) * vec2(ratio, 1.0))); return c; }
