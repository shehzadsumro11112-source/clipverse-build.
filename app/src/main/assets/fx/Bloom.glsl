// ClipVerse effect: Bloom (Light)
vec3 effect(vec2 uv) { vec3 c = C(uv); vec3 s = vec3(0.0); for (int i = 0; i < 16; i++) { float a = float(i) * 0.3927; vec3 t = C(uv + vec2(cos(a), sin(a)) * px * 14.0); s += max(t - 0.6, 0.0); } return c + s / 16.0 * 2.5; }
