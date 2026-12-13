// ClipVerse effect: NeonGrid (Party)
vec3 effect(vec2 uv) { vec3 c = C(uv); float y = 1.0 - uv.y; if (y < 0.55) return c; float z = 0.3 / (y - 0.5); vec2 g = vec2((uv.x - 0.5) * z * 4.0, z + time * 2.0); float line = smoothstep(0.06, 0.0, min(abs(fract(g.x) - 0.5), abs(fract(g.y) - 0.5)) * 0.5); return c * 0.6 + vec3(1.0, 0.2, 0.9) * line * smoothstep(0.55, 0.75, y); }
