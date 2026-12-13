// ClipVerse effect: Split4 (Split)
vec3 effect(vec2 uv) { vec2 g = vec2(2.0, 2.0); return C(fract(uv * g)); }
