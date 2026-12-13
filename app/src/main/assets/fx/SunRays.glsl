// ClipVerse effect: SunRays (Light)
vec3 effect(vec2 uv) { vec3 c = C(uv); vec2 s = vec2(0.5, 1.05); vec2 p = uv - s; float a = atan(p.x, -p.y); float rays = pow(0.5 + 0.5 * sin(a * 18.0 + time * 0.8), 6.0) * smoothstep(1.2, 0.0, length(p)); return c + vec3(1.0, 0.85, 0.55) * rays * 0.45; }
