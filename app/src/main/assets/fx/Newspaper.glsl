// ClipVerse effect: Newspaper (Retro)
vec3 effect(vec2 uv) { float l = luma(C(uv)); vec2 g = vec2(ratio, 1.0) * 90.0; mat2 r = mat2(0.707, -0.707, 0.707, 0.707); vec2 p = r * (uv * g); float d = length(fract(p) - 0.5); float ink = step(d, (1.0 - l) * 0.62); return mix(vec3(0.95, 0.93, 0.86), vec3(0.08), ink); }
