// ClipVerse effect: Super8 (Retro)
vec3 effect(vec2 uv) { vec3 c = C(uv + vec2(0.0, (rnd(vec2(floor(time * 18.0))) - 0.5) * 0.004)); c = pow(c, vec3(0.9, 0.95, 1.1)) * vec3(1.1, 1.0, 0.85); c *= 1.0 - smoothstep(0.3, 0.75, length(uv - 0.5)); return c + (rnd(uv * 400.0 + time) - 0.5) * 0.12; }
