// ClipVerse effect: Swirl (Distortion)
vec3 effect(vec2 uv) { vec2 p = asp(uv); float r = length(p); float a = atan(p.y, p.x) + smoothstep(0.6, 0.0, r) * 2.5 * sin(time * 1.5); vec2 q = vec2(cos(a), sin(a)) * r; return C(vec2(q.x / ratio, q.y) + 0.5); }
