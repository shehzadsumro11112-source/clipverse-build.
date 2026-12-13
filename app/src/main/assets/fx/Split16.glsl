// ClipVerse effect: Split16 (Split)
vec3 effect(vec2 uv) { vec2 g = vec2(4.0, 4.0); return C(fract(uv * g)); }
