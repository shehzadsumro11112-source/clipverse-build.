#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTexSampler;
uniform sampler2D uNext;
varying vec2 vTexSamplingCoord;
uniform vec2 uCover;
uniform float progress;
uniform float ratio;
vec2 cvMir(vec2 u) { return 1.0 - abs(1.0 - mod(u, 2.0)); }
vec4 getFromColor(vec2 uv) { return texture2D(uTexSampler, cvMir(uv)); }
vec4 getToColor(vec2 uv) { vec2 q = (cvMir(uv) - 0.5) * uCover + 0.5; return texture2D(uNext, vec2(q.x, 1.0 - q.y)); }
