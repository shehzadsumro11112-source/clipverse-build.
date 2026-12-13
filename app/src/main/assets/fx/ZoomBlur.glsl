// ClipVerse effect: ZoomBlur (Blur)
vec3 effect(vec2 uv) { vec3 s = vec3(0.0); for (int i = 0; i < 12; i++) { float f = 1.0 - float(i) * 0.012 * (1.0 + sin(time * 3.0)); s += C((uv - 0.5) * f + 0.5); } return s / 12.0; }
