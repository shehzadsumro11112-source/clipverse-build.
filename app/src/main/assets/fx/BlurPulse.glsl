// ClipVerse effect: BlurPulse (Blur)
vec3 effect(vec2 uv) { float k = 0.5 + 0.5 * sin(time * 4.0); vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) { float a = float(i) * 0.5236; s += C(uv + vec2(cos(a), sin(a)) * px * 9.0 * k); } return s / 12.0; }
