// ClipVerse effect: Halftone (Retro)
vec3 effect(vec2 uv) { vec2 g = vec2(ratio, 1.0) * 70.0; vec2 cell = fract(uv * g) - 0.5; vec3 c = C((floor(uv * g) + 0.5) / g); float r = sqrt(1.0 - luma(c)) * 0.55; float d = smoothstep(r, r - 0.08, length(cell)); return mix(vec3(1.0, 0.98, 0.92), c * 0.6, d); }
