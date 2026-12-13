// ClipVerse effect: NeonEdges (Light)
vec3 effect(vec2 uv) { float gx = luma(C(uv + vec2(px.x, 0.0))) - luma(C(uv - vec2(px.x, 0.0))); float gy = luma(C(uv + vec2(0.0, px.y))) - luma(C(uv - vec2(0.0, px.y))); float e = smoothstep(0.05, 0.25, length(vec2(gx, gy))); vec3 col = hsv2rgb(vec3(fract(uv.y * 0.5 + time * 0.2), 0.9, 1.0)); return C(uv) * 0.25 + col * e * 1.5; }
