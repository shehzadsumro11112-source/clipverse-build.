// ClipVerse effect: DigitalNoise (Glitch)
vec3 effect(vec2 uv) { float t = floor(time * 24.0); float n = rnd(floor(uv / px / 2.0) + t); vec3 c = C(uv); return mix(c, vec3(n), 0.18 + 0.12 * step(0.9, rnd(vec2(t)))); }
