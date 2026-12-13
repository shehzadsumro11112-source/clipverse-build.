// ClipVerse effect: DuotoneGold (Basic)
vec3 effect(vec2 uv) { return mix(vec3(0.15, 0.07, 0.02), vec3(1.0, 0.85, 0.4), luma(C(uv))); }
