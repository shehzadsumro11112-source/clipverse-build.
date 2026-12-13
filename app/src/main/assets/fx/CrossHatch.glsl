// ClipVerse effect: CrossHatch (Comic)
vec3 effect(vec2 uv) { float l = luma(C(uv)); vec2 p = uv / px; float h = 1.0; if (l < 0.75 && mod(p.x + p.y, 10.0) < 1.5) h = 0.0; if (l < 0.5 && mod(p.x - p.y, 10.0) < 1.5) h = 0.0; if (l < 0.3 && mod(p.x + p.y - 5.0, 10.0) < 1.5) h = 0.0; return vec3(h); }
