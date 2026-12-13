// ClipVerse effect: Posterize (Comic)
vec3 effect(vec2 uv) { return floor(C(uv) * 4.0 + 0.5) / 4.0; }
