// ClipVerse effect: Kaleido6 (Split)
vec3 effect(vec2 uv) { vec2 p = asp(uv); float r = length(p); float a = atan(p.y, p.x) + time * 0.3; float s = PI / 3.0; a = mod(a, 2.0 * s); a = abs(a - s); vec2 q = vec2(cos(a), sin(a)) * r; return C(vec2(q.x / ratio, q.y) + 0.5); }
