// ClipVerse effect: Datamosh (Glitch)
vec3 effect(vec2 uv) { float t = floor(time * 8.0); vec2 b = floor(uv * 12.0); vec2 m = vec2(rnd(b + t), rnd(b - t)) - 0.5; float on = step(0.75, rnd(b * 0.37 + t)); return C(uv + m * 0.06 * on); }
