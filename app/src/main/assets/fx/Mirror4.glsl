// ClipVerse effect: Mirror4 (Split)
vec3 effect(vec2 uv) { vec2 q = abs(uv - 0.5) * 2.0; return C(0.5 + q * 0.5); }
