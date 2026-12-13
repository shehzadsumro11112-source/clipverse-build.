// ClipVerse effect: FilmStrip3 (Split)
vec3 effect(vec2 uv) { float y = fract(uv.y * 3.0 + time * 0.25); float edge = step(0.04, fract(uv.y * 3.0 + time * 0.25)) * step(fract(uv.y * 3.0 + time * 0.25), 0.96); return C(vec2(uv.x, y)) * edge; }
