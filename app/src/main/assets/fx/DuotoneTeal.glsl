// ClipVerse effect: DuotoneTeal (Basic)
vec3 effect(vec2 uv) { return mix(vec3(0.02, 0.1, 0.2), vec3(0.3, 1.0, 0.85), luma(C(uv))); }
