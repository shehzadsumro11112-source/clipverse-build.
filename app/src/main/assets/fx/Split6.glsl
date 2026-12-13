// ClipVerse effect: Split6 (Split)
vec3 effect(vec2 uv) { vec2 g = vec2(2.0, 3.0); return C(fract(uv * g)); }
