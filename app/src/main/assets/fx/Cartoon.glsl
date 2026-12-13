// ClipVerse effect: Cartoon (Comic)
vec3 effect(vec2 uv) { vec3 c = C(uv); c = floor(c * 5.0 + 0.5) / 5.0; float gx = luma(C(uv + vec2(px.x, 0.0))) - luma(C(uv - vec2(px.x, 0.0))); float gy = luma(C(uv + vec2(0.0, px.y))) - luma(C(uv - vec2(0.0, px.y))); float e = smoothstep(0.08, 0.2, length(vec2(gx, gy))); return c * (1.0 - e); }
