// ClipVerse effect: WaterReflect (Distortion)
vec3 effect(vec2 uv) { if (uv.y > 0.5) return C(uv); float y = 1.0 - uv.y; vec2 q = vec2(uv.x + sin(uv.y * 60.0 + time * 3.0) * 0.006, y); return C(q) * vec3(0.7, 0.8, 0.95); }
