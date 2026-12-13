// ClipVerse effect: DuotonePink (Basic)
vec3 effect(vec2 uv) { return mix(vec3(0.1, 0.05, 0.3), vec3(1.0, 0.45, 0.7), luma(C(uv))); }
