// ClipVerse effect: CRT (Retro)
vec3 effect(vec2 uv) { vec2 p = uv * 2.0 - 1.0; p *= 1.0 + dot(p, p) * 0.06; vec2 q = p * 0.5 + 0.5; if (q.x < 0.0 || q.x > 1.0 || q.y < 0.0 || q.y > 1.0) return vec3(0.0); vec3 c = C(q); c *= 0.8 + 0.2 * sin(q.y / px.y * 2.0); c *= vec3(1.0, 0.98, 1.0) * (1.0 - 0.3 * dot(p, p)); return c * 1.2; }
