package com.clipverse.app.feature.glam

/*
 * The drawing programs of the camera filters (OpenGL ES 2). Order for one picture:
 *   small copy + skin mask -> mean, detail -> wide skin tone -> BEAUTY (real skin: spots and shadows go, pores and hair stay)
 *   -> make-up, flowers, glasses -> soft copy -> FINISH (colours, light on the skin, glow, light leaks, grain).
 */

/** where is skin really? Inside the face shape and as bright and as coloured as this person's skin: hair, beard, nostrils and glasses are left out */
internal const val WEIGHT_FS = HEAD + """
uniform sampler2D uS; uniform vec3 uTone; varying vec2 vT;
const vec3 L = vec3(0.299, 0.587, 0.114);
void main() {
  vec4 c = texture2D(uS, vT); float y = dot(c.rgb, L); float ty = max(dot(uTone, L), 0.05);
  float r = y / ty; vec3 d = abs(c.rgb / max(y, 0.03) - uTone / ty);
  float w = smoothstep(0.42, 0.70, r) * (1.0 - smoothstep(0.45, 1.0, max(d.r, max(d.g, d.b)))) * c.a;
  // a grey or white wall beside the ear is no skin: skin is redder than blue, as this person's is (not asked when the light itself has a colour)
  float own = (uTone.r - uTone.b) / ty; float red = (c.r - c.b) / max(y, 0.03);
  w *= mix(1.0, smoothstep(0.02, 0.34, red / max(own, 0.05)), smoothstep(0.07, 0.16, own));
  gl_FragColor = vec4(c.rgb * w, w);
}"""

/** the skin: small spots, shine and tired shadows go towards the tone of the skin around them; fine pores stay */
internal const val BEAUTY_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; uniform sampler2D uD; uniform sampler2D uW; uniform sampler2D uK; uniform sampler2D uF;
uniform float uSmooth; uniform float uEven; uniform float uCrisp; uniform float uLevel; uniform float uPores; uniform vec2 uSoft; varying vec2 vT;
const vec3 L = vec3(0.299, 0.587, 0.114);
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 v = texture2D(uD, vT).rgb;
  // (four places of the small picture: its squares are not seen)
  vec4 m = (texture2D(uM, vT + uSoft) + texture2D(uM, vT - uSoft) + texture2D(uM, vT + vec2(uSoft.x, -uSoft.y)) + texture2D(uM, vT + vec2(-uSoft.x, uSoft.y))) * 0.25; vec4 w = texture2D(uW, vT);
  float skin = texture2D(uK, vT).a;
  vec3 wide = w.rgb / max(w.a, 0.004); float sure = smoothstep(0.03, 0.14, w.a);
  float e = (v.r + v.g + v.b) / 3.0; e = e / (e + 0.12);
  float r = dot(m.rgb, L) / max(dot(wide, L), 0.03);
  float clean = smoothstep(0.70, 0.88, r) * sure * skin;
  float k = m.a * uSmooth * mix(1.0 - e, 1.0, clean * 0.85) * mix(0.12, 1.0, skin);
  vec3 hi = c - m.rgb;
  float fine = exp(-dot(hi, hi) * 260.0);
  // skin gets quiet, everything else (hair, beard, eyes, clothes) a little clearer
  vec3 base = m.rgb + hi * mix(1.0 + uCrisp * (1.0 - skin), uPores * fine, clamp(k, 0.0, 1.0));
  float dark = 1.0 - smoothstep(0.90, 1.0, r); float bright = smoothstep(1.03, 1.22, r);
  float even = sure * skin * uEven * (dark * smoothstep(0.55, 0.78, r) * 0.62 + bright * 0.40);
  base += (wide - m.rgb) * even;
  // the light on the face, like from a soft lamp in front: shadows get light, shine gets quiet, and the skin has one colour. The measure is the middle of THIS face.
  vec4 f = texture2D(uF, vT); vec3 face = f.rgb / max(f.a, 0.004); float lf = max(dot(face, L), 0.03);
  float on = sure * skin * smoothstep(0.004, 0.03, f.a);
  base *= mix(1.0, clamp(pow(lf / max(dot(wide, L), 0.03), uLevel), 0.76, 1.55), on);
  base = mix(base, face * (dot(base, L) / lf), on * uLevel * 0.62);
  // rounding by chance, not in lines (see BLUR_FS)
  vec3 q = fract(vec3(gl_FragCoord.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); base += (fract((q.x + q.y) * q.z) - 0.5) / 255.0;
  gl_FragColor = vec4(clamp(base, 0.0, 1.0), 1.0);
}"""

/** clear, lively eyes: a little more light and contrast inside the eye */
internal const val EYE_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; uniform float uAlpha; varying vec2 vT; varying float vA;
const vec3 L = vec3(0.299, 0.587, 0.114);
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 m = texture2D(uM, vT).rgb;
  vec3 t = c + (c - m) * 0.45; float y = dot(t, L);
  t = mix(vec3(y), t, 1.0 - 0.35 * smoothstep(0.35, 0.65, y));
  t = t * (1.0 + 0.24 * smoothstep(0.22, 0.60, y)) + 0.012;
  gl_FragColor = vec4(clamp(t, 0.0, 1.0), vA * uAlpha);
}"""

/** a natural tint (lips, cheeks): the colour goes over, light, shadow and every line of the real skin stay */
internal const val TINT_FS = HEAD + """
uniform sampler2D uS; uniform vec4 uColor; varying vec2 vT; varying float vA;
const vec3 L = vec3(0.299, 0.587, 0.114);
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 t = c * uColor.rgb / max(dot(uColor.rgb, L), 0.05); float y = dot(c, L);
  t = mix(t, vec3(1.0), smoothstep(0.62, 1.0, y) * 0.35);
  // not on the hair of a moustache, and soft towards the edge
  gl_FragColor = vec4(clamp(t, 0.0, 1.0), vA * vA * (3.0 - 2.0 * vA) * smoothstep(0.17, 0.36, y) * uColor.a);
}"""

/** the shadow under the eyes: towards the tone of the skin around it (like concealer) */
internal const val CONCEAL_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uM; uniform sampler2D uW; uniform float uAlpha; varying vec2 vT; varying float vA;
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 m = texture2D(uM, vT).rgb; vec4 w = texture2D(uW, vT); vec3 wide = w.rgb / max(w.a, 0.004);
  float a = vA * vA * (3.0 - 2.0 * vA) * smoothstep(0.03, 0.14, w.a);
  vec3 t = m + (c - m) * 0.55 + max(wide * 1.02 - m, vec3(0.0));
  gl_FragColor = vec4(clamp(t, 0.0, 1.0), a * uAlpha);
}"""

internal const val FINISH_VS = """
attribute vec2 aPos; attribute vec2 aTex; uniform mat3 uUp; varying vec2 vT; varying vec2 vU;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); vT = aTex; vU = (uUp * vec3(aTex, 1.0)).xy; }"""

/** The colours of the look and everything that lies over the whole picture. vU = place in the upright picture, 0..1 (y down). */
internal const val FINISH_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uG; uniform sampler2D uK; uniform sampler2D uC; uniform sampler2D uE; uniform sampler2D uB; uniform float uBody;
uniform float uMix; uniform float uSat; uniform vec4 uSkin; uniform float uSkinSat; uniform float uShape; uniform float uMid; uniform vec4 uGlow; uniform vec4 uFilm; uniform vec4 uLeak; uniform vec4 uDots;
uniform vec2 uSize; uniform float uTime; uniform vec3 uSharp; varying vec2 vT; varying vec2 vU;
const vec3 L = vec3(0.299, 0.587, 0.114);
float hash(vec2 p) { vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
float noise(float x) { float i = floor(x); float f = fract(x); f = f * f * (3.0 - 2.0 * f); return mix(hash(vec2(i, 3.7)), hash(vec2(i + 1.0, 3.7)), f); }
vec3 grade(vec3 c) {
  c = clamp(c, 0.0, 1.0) * 0.99609375 + 0.001953125;
  vec3 x = vec3(texture2D(uC, vec2(c.r, 0.5)).r, texture2D(uC, vec2(c.g, 0.5)).g, texture2D(uC, vec2(c.b, 0.5)).b);
  float y = dot(x, L); return clamp(y + (x - y) * uSat, 0.0, 1.0);
}
vec3 band(vec3 t) { return exp(-t * t); }
vec3 rainbow(float t) { return band((vec3(0.22, 0.50, 0.78) - t) / vec3(0.17, 0.15, 0.16)) + vec3(0.35, 0.0, 0.35) * exp(-pow((t - 0.95) / 0.10, 2.0)); }
void main() {
  vec3 c = texture2D(uS, vT).rgb; vec3 soft = texture2D(uG, vT).rgb; float k = texture2D(uK, vT).a;
  // clear, fine lines (hair, beard, eyes, cloth), little on the skin; the smallest differences are noise and stay as they are
  if (uSharp.x > 0.0) {
    vec3 a = (texture2D(uS, vT + vec2(uSharp.y, 0.0)).rgb + texture2D(uS, vT - vec2(uSharp.y, 0.0)).rgb + texture2D(uS, vT + vec2(0.0, uSharp.z)).rgb + texture2D(uS, vT - vec2(0.0, uSharp.z)).rgb) * 0.25;
    float d = dot(c - a, L); float e = abs(d); c = clamp(c + d * smoothstep(0.002, 0.014, e) / (1.0 + e * 8.0) * uSharp.x * (1.0 - 0.92 * k), 0.0, 1.0);
  }
  vec3 g = grade(c); vec3 gs = grade(soft);
  // light on the skin
  vec3 l = 1.0 - pow(1.0 - g, vec3(1.0 + uSkin.x)); float ly = dot(l, L); 
  // the shape of the face: what is lighter than THIS skin gets a little more light, what is darker a little less. Always measured from the person's own tone and in
  // proportion: with a fixed middle (light skin) brown skin became darker, and in a dark room red
  l = clamp((ly + (l - ly) * uSkinSat) * uSkin.yzw * (1.0 + clamp(ly - uMid, -0.22, 0.22) * uShape), 0.0, 1.0);
  // a soft shoulder: bright skin never burns out to flat white
  l = mix(l, 0.74 + 0.24 * (1.0 - exp(-(l - 0.74) / 0.24)), step(0.74, l));
  g = mix(g, l, k);
  // haze (a soft copy over the picture) and bloom (light that runs over from bright places)
  g = mix(g, 1.0 - (1.0 - g) * (1.0 - gs * 0.62), uGlow.x);
  g += (1.0 - g) * smoothstep(0.55, 1.0, gs) * uGlow.y;
  // mother of pearl in the bright places
  float y0 = dot(c, L); float h = smoothstep(0.80, 0.98, y0) * uGlow.z * (1.0 - k);
  vec3 pearl = 0.80 + 0.20 * cos(6.2832 * (vec3(0.0, 0.33, 0.67) + y0 * 2.2 + vU.x * 0.9 + vU.y * 1.3 + dot(soft, L)));
  g = mix(g, pearl, h);
  // light leaks: 1 = a prism that slowly moves, 2 = warm light from the side, 3 = a pale rainbow across
  if (uLeak.x > 0.0) {
    float t = uTime * 0.16; vec3 add = vec3(0.0); float away = 1.0 - 0.75 * texture2D(uG, vT).a;
    if (uLeak.y < 1.5) {
      // glass in front of the lens: a soft band with thin colours at its edges
      float bend = 0.030 * sin(vU.y * 2.6 + t * 2.0) + 0.02 * sin(t * 1.3); float p = (vU.x + vU.y * 0.16 - 0.10 - bend) / 0.20;
      vec3 r = rainbow(p); add = mix(vec3(dot(r, L)), r, 0.62) * smoothstep(-0.35, 0.15, p) * (1.0 - smoothstep(0.80, 1.35, p)) * (0.25 + 0.75 * noise(vU.y * 2.2 + t)) * away;
    } else if (uLeak.y < 2.5) {
      float d = length((vU - vec2(1.05, 0.10 + 0.10 * sin(t))) * vec2(1.0, 0.62));
      add = vec3(1.0, 0.52, 0.20) * exp(-d * d * 7.0) + vec3(1.0, 0.28, 0.16) * exp(-pow((vU.x + 0.02) * 9.0, 2.0)) * (0.3 + 0.7 * noise(vU.y * 2.4 - t));
    } else {
      float p = (vU.y * 0.80 - vU.x * 0.42 + 0.10 - 0.04 * sin(t * 2.0)) / 0.30;
      vec3 r = rainbow(p); add = mix(vec3(dot(r, L)), r, 0.60) * smoothstep(-0.2, 0.2, p) * (1.0 - smoothstep(0.8, 1.2, p)) * (0.40 + 0.60 * noise(vU.x * 2.5 + t)) * away;
    }
    // light is seen in light places; in the dark only a trace of it
    g = 1.0 - (1.0 - g) * (1.0 - clamp(add * uLeak.x * (0.30 + 0.70 * smoothstep(0.08, 0.55, dot(gs, L))), 0.0, 1.0));
  }
  // a pattern behind the face
  if (uDots.w > 0.0) {
    vec2 q = vU * vec2(uSize.x / uSize.y, 1.0) / 0.050; float row = floor(q.y); q.x += mod(row, 2.0) * 0.5; vec2 f = fract(q) - 0.5;
    float d = uDots.w > 1.5 ? smoothstep(0.30, 0.22, length(vec2(f.x * 1.25, (f.y + 0.05) * 1.25 + 0.42 * sqrt(abs(f.x) * 1.25) - 0.10))) : smoothstep(0.115, 0.075, length(f));
    // it belongs to the wall: behind the whole person, and as bright as the wall is
    float body = max(smoothstep(0.02, 0.25, texture2D(uG, vT).a), uBody * smoothstep(0.30, 0.62, texture2D(uB, vU).r));
    g = mix(g, uDots.rgb * (0.42 + 0.72 * dot(gs, L)), d * (1.0 - body) * 0.78);
  }
  g *= 1.0 - uFilm.z * smoothstep(0.42, 0.98, length((vU - 0.5) * vec2(0.92, 1.0) * 1.35));
  g = mix(g, vec3(dot(g, L)) * 0.10 + g * 0.80 + 0.075, uFilm.w);
  g = mix(g, texture2D(uE, vT).rgb, uGlow.w);
  g = mix(c, g, uMix);
  // film grain; a trace of it is always there, so soft skin shows no steps
  vec2 px = floor(vU * uSize / max(uFilm.y, 1.0)); float n = hash(px + fract(uTime * 7.13) * 91.0) + hash(px + 37.0 + fract(uTime * 5.71) * 53.0) - 1.0;
  float y = dot(g, L); g += n * (0.006 + uFilm.x * (0.25 + 1.5 * y * (1.0 - y)));
  gl_FragColor = vec4(clamp(g, 0.0, 1.0), 1.0);
}"""

/** the picture before mixes into the new one: soft trails when something moves */
internal const val TRAIL_FS = HEAD + """
uniform sampler2D uS; uniform sampler2D uE; uniform float uKeep; varying vec2 vT;
void main() { gl_FragColor = vec4(mix(texture2D(uS, vT).rgb, texture2D(uE, vT).rgb, uKeep), 1.0); }"""
