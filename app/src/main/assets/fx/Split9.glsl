// ClipVerse effect: Split9 (Split)
vec3 effect(vec2 uv) { vec2 g = vec2(3.0, 3.0); return C(fract(uv * g)); }
