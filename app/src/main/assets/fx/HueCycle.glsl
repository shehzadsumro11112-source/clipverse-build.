// ClipVerse effect: HueCycle (Basic)
vec3 effect(vec2 uv) { vec3 h = rgb2hsv(C(uv)); h.x = fract(h.x + time * 0.15); return hsv2rgb(h); }
