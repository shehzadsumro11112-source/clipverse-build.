// ClipVerse effect: Mosaic (Comic)
vec3 effect(vec2 uv) { vec2 g = vec2(ratio, 1.0) * 40.0; vec2 c = (floor(uv * g) + 0.5) / g; vec2 f = fract(uv * g); return C(c) * (0.85 + 0.15 * step(0.08, min(f.x, f.y))); }
