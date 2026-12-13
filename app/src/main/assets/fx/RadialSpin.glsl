// ClipVerse effect: RadialSpin (Blur)
vec3 effect(vec2 uv) { vec2 p = uv - 0.5; vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) { float a = (float(i) - 6.0) * 0.006; s += C(vec2(cos(a) * p.x - sin(a) * p.y, sin(a) * p.x + cos(a) * p.y) + 0.5); } return s / 12.0; }
