// ClipVerse effect: SoftFocus (Blur)
vec3 effect(vec2 uv) { vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) { float a = float(i) * 0.5236; s += C(uv + vec2(cos(a), sin(a)) * px * 5.0); } vec3 b = s / 12.0; return mix(C(uv), max(b, C(uv)), 0.7); }
