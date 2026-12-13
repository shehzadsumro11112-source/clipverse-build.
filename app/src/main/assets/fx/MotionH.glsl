// ClipVerse effect: MotionH (Blur)
vec3 effect(vec2 uv) { vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) s += C(uv + vec2((float(i) - 6.0) * px.x * 3.0, 0.0)); return s / 12.0; }
