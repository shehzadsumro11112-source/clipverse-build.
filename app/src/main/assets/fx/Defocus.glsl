// ClipVerse effect: Defocus (Blur)
vec3 effect(vec2 uv) { vec3 s = vec3(0.0); for (int i = 0; i < 16; i++) { float a = float(i) * 0.3927; float r = mod(float(i), 2.0) < 0.5 ? 8.0 : 4.0; s += C(uv + vec2(cos(a), sin(a)) * px * r); } return s / 16.0; }
