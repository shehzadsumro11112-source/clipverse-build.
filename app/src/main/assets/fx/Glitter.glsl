// ClipVerse effect: Glitter (Bling)
vec3 effect(vec2 uv) { vec3 c = C(uv); float n = rnd(floor(uv / px / 2.0) + floor(time * 10.0)); float g = step(0.985, n) * smoothstep(0.3, 0.8, luma(c)); return c + g * vec3(1.0, 0.9, 0.7); }
