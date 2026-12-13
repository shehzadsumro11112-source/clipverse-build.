// ClipVerse effect: Split3 (Split)
vec3 effect(vec2 uv) { vec2 g = vec2(1.0, 3.0); return C(fract(uv * g)); }
