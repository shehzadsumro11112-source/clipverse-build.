// ClipVerse effect: BlockGlitch (Glitch)
vec3 effect(vec2 uv) { float t = floor(time * 10.0); vec2 b = floor(uv * vec2(8.0, 14.0)); float r = rnd(b + t); vec2 off = r > 0.85 ? vec2((rnd(b * 1.7 + t) - 0.5) * 0.2, 0.0) : vec2(0.0); vec3 c = C(uv + off); if (r > 0.95) c = c.gbr; return c; }
