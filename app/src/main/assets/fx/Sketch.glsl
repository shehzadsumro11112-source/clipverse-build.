// ClipVerse effect: Sketch (Comic)
vec3 effect(vec2 uv) { float gx = luma(C(uv + vec2(px.x, 0.0))) - luma(C(uv - vec2(px.x, 0.0))); float gy = luma(C(uv + vec2(0.0, px.y))) - luma(C(uv - vec2(0.0, px.y))); float e = length(vec2(gx, gy)) * 4.0; float paper = 0.95 - noise(uv * 300.0) * 0.06; return vec3(paper - e); }
