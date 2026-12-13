// ClipVerse effect: Lasers (Party)
vec3 effect(vec2 uv) { vec3 c = C(uv) * 0.7; vec3 add = vec3(0.0); for (int i = 0; i < 6; i++) { float k = float(i); float a = sin(time * (1.0 + k * 0.2) + k) * 0.8; vec2 o = vec2(k / 5.0, 0.0); vec2 p = uv - o; float d = abs(p.x * cos(a) - p.y * sin(a)); add += hsv2rgb(vec3(k / 6.0, 1.0, 1.0)) * smoothstep(0.006, 0.0, d); } return c + add; }
