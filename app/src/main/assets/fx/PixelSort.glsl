// ClipVerse effect: PixelSort (Glitch)
vec3 effect(vec2 uv) { float l = luma(C(uv)); float t = floor(time * 6.0); float s = step(0.55, l) * rnd(vec2(floor(uv.x * 90.0), t)) * 0.12; return C(uv - vec2(0.0, s)); }
