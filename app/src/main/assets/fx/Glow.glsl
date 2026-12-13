// ClipVerse effect: Glow (Light)
vec3 effect(vec2 uv) { vec3 c = C(uv); vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) { float a = float(i) * 0.5236; s += C(uv + vec2(cos(a), sin(a)) * px * 8.0); } return 1.0 - (1.0 - c) * (1.0 - s / 12.0 * 0.6); }
