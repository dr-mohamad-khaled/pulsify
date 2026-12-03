// 3D kitty compositing and little effects. GLSL ES 1.00.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform sampler2D uTex;
uniform float uMode;           // 0 sprite, 1 shadow, 2 heart, 3 star, 4 z, 5 note, 6 bolt, 7 cable, 8 swirl, 9 sparkle, 10 bubble, 11 pellet
uniform vec4 uColor;           // rgb, alpha
uniform vec4 uCable[6];        // cable control points in quad uv (xy) — 12 points packed 2 per vec4
uniform vec4 uParam;           // extra numbers for modes 14+ (time, camera angle, pulse...)
varying vec2 vUv;

float h21(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float vnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(h21(i), h21(i + vec2(1.0, 0.0)), f.x), mix(h21(i + vec2(0.0, 1.0)), h21(i + vec2(1.0, 1.0)), f.x), f.y);
}
float fbm(vec2 p) { float s = 0.0, a = 0.5; for (int i = 0; i < 4; i++) { s += a * vnoise(p); p = p * 2.03 + 1.7; a *= 0.5; } return s; }

float dot2(vec2 v) { return dot(v, v); }
float sdSeg(vec2 p, vec2 a, vec2 b) { vec2 pa = p - a, ba = b - a; float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0); return length(pa - ba * h); }

void main() {
    vec2 p = vUv * 2.0 - 1.0;
    float a = 0.0;
    vec3 col = uColor.rgb;
    if (uMode < 0.5) {
        gl_FragColor = texture2D(uTex, vUv) * uColor.a;
        return;
    } else if (uMode > 11.5 && uMode < 12.5) {
        // mirror-floor reflection: flipped, fading away from the feet (uColor.r = feet height in the sprite), a touch darker
        float top = 1.0 - uColor.r;
        float fade = smoothstep(top - 0.45, top, vUv.y);
        gl_FragColor = texture2D(uTex, vec2(vUv.x, 1.0 - vUv.y)) * uColor.a * fade * fade;
        return;
    } else if (uMode > 12.5 && uMode < 13.5) {
        // a soft coloured glow ellipse (light pooled on the floor)
        float g = exp(-dot(p, p) * 3.0);
        gl_FragColor = vec4(uColor.rgb * g * uColor.a, 0.0);
        return;
    } else if (uMode > 13.5 && uMode < 14.5) {
        // fire. uParam.x = time, y = flare (0..1), z = 1 for a candle flame; uColor.rgb tints the hottest core
        float t = uParam.x;
        if (uParam.z > 0.5) {
            // candle: a narrow teardrop that sways and flickers
            float sway = (vnoise(vec2(t * 1.7, 2.0)) - 0.5) * 0.25 * (p.y + 0.6);
            float yy = p.y;
            float wid = 0.5 * pow(clamp((0.95 - yy) / 1.65, 0.0, 1.0), 1.1) * sqrt(clamp((yy + 0.72) / 0.45, 0.0, 1.0)) * (0.9 + 0.2 * vnoise(vec2(t * 6.0, 7.0)));
            float dx = abs(p.x - sway);
            float body = wid < 0.003 ? 0.0 : smoothstep(wid, wid * 0.45, dx) * smoothstep(-0.72, -0.5, yy);
            float heat = body * smoothstep(0.95, -0.4, yy) * (1.0 - dx / max(wid, 0.01) * 0.6);
            vec3 c = mix(vec3(0.9, 0.22, 0.02), vec3(1.0, 0.72, 0.28), smoothstep(0.1, 0.6, heat));
            c = mix(c, uColor.rgb, smoothstep(0.65, 0.95, heat));
            c = mix(c, vec3(0.25, 0.35, 1.0), smoothstep(-0.35, -0.62, yy) * body * 0.6);   // the blue root
            float fa = body * uColor.a;
            float halo = exp(-dot(p * vec2(1.6, 1.0), p * vec2(1.6, 1.0)) * 1.6) * 0.22 * uColor.a * (1.0 - smoothstep(0.6, 1.0, max(abs(p.x), abs(p.y))));
            gl_FragColor = vec4(c * fa + vec3(1.0, 0.5, 0.12) * halo, fa * 0.85);
            return;
        }
        vec2 q = p * 1.3;
        float r = length(q);
        // swirl around the core, rising
        float sw = 1.6 * (1.0 - smoothstep(0.0, 0.9, r));
        float cs = cos(sw + t * 0.9), sn = sin(sw + t * 0.9);
        vec2 qs = vec2(cs * q.x - sn * q.y, sn * q.x + cs * q.y);
        float n = fbm(qs * 2.4 + vec2(0.0, -t * 2.0));
        float n2 = fbm(q * 5.2 + vec2(t * 0.6, -t * 3.6));
        float edge = 0.52 + 0.34 * n + (0.24 + 0.32 * uParam.y) * max(q.y, 0.0) * n2 + 0.08 * uParam.y;
        float body = smoothstep(edge, edge - 0.26, r);
        float heat = clamp(body * (1.05 - r * 1.05) + (n - 0.5) * 0.55 * body + (n2 - 0.5) * 0.25 * body + 0.12 * uParam.y, 0.0, 1.0);
        vec3 c = mix(vec3(0.35, 0.02, 0.0), vec3(0.95, 0.24, 0.01), smoothstep(0.0, 0.35, heat));
        c = mix(c, vec3(1.0, 0.62, 0.12), smoothstep(0.35, 0.68, heat));
        c = mix(c, uColor.rgb * vec3(1.0, 0.92, 0.7), smoothstep(0.7, 0.98, heat));
        float fa = body * uColor.a;
        float halo = exp(-r * r * 2.0) * (0.28 + 0.35 * uParam.y) * uColor.a * (1.0 - smoothstep(0.75, 1.0, max(abs(p.x), abs(p.y))));
        gl_FragColor = vec4(c * fa + vec3(1.0, 0.36, 0.06) * halo, fa * 0.92);
        return;
    } else if (uMode > 14.5 && uMode < 15.5) {
        // the stage floor seen in perspective (the quad is the floor ellipse): a faint pool of violet under the
        // stage, a thin rune circle that stays put in the world (uParam.x = camera angle), a bass pulse (uParam.y)
        // and warm light from the fireball (uParam.z)
        float r = length(p);
        float ang = atan(p.x, -p.y) + uParam.x;
        float pool = exp(-r * r * 3.2);
        vec3 c = uColor.rgb * pool * 0.10;
        float lit = 0.5 + 0.5 * uParam.y;
        float ring = exp(-pow((r - 0.62) / 0.007, 2.0)) * 0.9 + exp(-pow((r - 0.585) / 0.004, 2.0)) * 0.45;
        float glyph = step(0.5, vnoise(vec2(floor(ang * 7.64) * 3.1, 1.0))) * smoothstep(0.15, 0.6, fract(ang * 7.64)) * smoothstep(0.95, 0.75, fract(ang * 7.64));
        float band = exp(-pow((r - 0.603) / 0.011, 2.0));
        c += uColor.rgb * (ring + glyph * band * 0.7) * lit * 0.8;
        c += uColor.rgb * exp(-pow((r - 0.62) / 0.05, 2.0)) * 0.12 * lit;
        c += vec3(1.0, 0.38, 0.06) * exp(-r * r * 7.0) * uParam.z * 0.4;
        gl_FragColor = vec4(c * uColor.a, 0.0);
        return;
    } else if (uMode > 15.5 && uMode < 16.5) {
        // a soft light shaft from above (wide at the bottom), uColor = its colour and strength
        float y = vUv.y;
        float w = mix(0.25, 1.0, 1.0 - y);
        float g = exp(-pow(p.x / w, 2.0) * 2.2) * smoothstep(1.0, 0.55, y) * smoothstep(0.0, 0.35, y);
        gl_FragColor = vec4(uColor.rgb * g * uColor.a, 0.0);
        return;
    } else if (uMode < 1.5) {
        a = exp(-dot(p, p) * 2.6) * 0.55;
        col = vec3(0.0);
    } else if (uMode < 2.5) {
        vec2 q = vec2(abs(p.x) * 0.62, (p.y + 0.95) * 0.56);
        float d;
        if (q.y + q.x > 1.0) d = length(q - vec2(0.25, 0.75)) - 0.35355;
        else d = sqrt(min(dot(q - vec2(0.0, 1.0), q - vec2(0.0, 1.0)), dot(q - 0.5 * max(q.x + q.y, 0.0), q - 0.5 * max(q.x + q.y, 0.0)))) * sign(q.x - q.y);
        a = smoothstep(0.03, -0.01, d);
        col = mix(col, vec3(1.0), smoothstep(0.22, 0.0, length(p - vec2(-0.35, 0.35))) * 0.55);
    } else if (uMode < 3.5) {
        float ang = atan(p.y, p.x);
        float r = length(p);
        float star = 0.55 + 0.3 * cos(ang * 5.0);
        a = smoothstep(star + 0.05, star - 0.05, r) * smoothstep(1.0, 0.85, r);
        col = mix(col, vec3(1.0), smoothstep(0.4, 0.0, r));
    } else if (uMode < 4.5) {
        // a chunky "z"
        float d = min(min(sdSeg(p, vec2(-0.5, 0.5), vec2(0.5, 0.5)), sdSeg(p, vec2(0.5, 0.5), vec2(-0.5, -0.5))), sdSeg(p, vec2(-0.5, -0.5), vec2(0.5, -0.5)));
        a = smoothstep(0.2, 0.12, d);
    } else if (uMode < 5.5) {
        // a music note
        float head = length((p - vec2(-0.25, -0.45)) * vec2(1.0, 1.35)) - 0.3;
        float stem = sdSeg(p, vec2(0.03, -0.45), vec2(0.03, 0.65)) - 0.08;
        float flag = sdSeg(p, vec2(0.03, 0.65), vec2(0.45, 0.35)) - 0.09;
        a = smoothstep(0.04, -0.02, min(min(head, stem), flag));
    } else if (uMode < 6.5) {
        // a lightning bolt
        vec2 q = p;
        float d = min(sdSeg(q, vec2(0.15, 0.85), vec2(-0.25, 0.0)), sdSeg(q, vec2(-0.25, 0.0), vec2(0.25, 0.05)));
        d = min(d, sdSeg(q, vec2(0.25, 0.05), vec2(-0.15, -0.85)));
        a = smoothstep(0.17, 0.1, d);
        col = mix(col, vec3(1.0, 1.0, 0.85), smoothstep(0.12, 0.0, d));
    } else if (uMode < 7.5) {
        // the charging cable: a chain of capsules through the control points
        float d = 1e5;
        vec2 prev = uCable[0].xy;
        for (int i = 0; i < 6; i++) {
            vec2 c0 = uCable[i].xy, c1 = uCable[i].zw;
            if (i > 0) d = min(d, sdSeg(vUv, prev, c0));
            d = min(d, sdSeg(vUv, c0, c1));
            prev = c1;
        }
        float w = uColor.a;                                    // thickness in uv
        a = smoothstep(w, w * 0.7, d);
        float core = smoothstep(w * 0.6, 0.0, d);
        col = mix(vec3(0.08, 0.08, 0.1), vec3(0.35, 0.35, 0.4), core * 0.6);
        // plug head at the last point
        vec2 tip = uCable[5].zw;
        vec2 pd = abs(vUv - tip) - vec2(w * 1.6, w * 2.4);
        float plug = length(max(pd, 0.0)) + min(max(pd.x, pd.y), 0.0) - w * 0.6;
        a = max(a, smoothstep(0.002, -0.002, plug));
        col = mix(col, vec3(0.92, 0.92, 0.95), smoothstep(0.002, -0.002, plug));
        gl_FragColor = vec4(col * a, a);
        return;
    } else if (uMode < 8.5) {
        // dizzy swirl
        float r = length(p), ang = atan(p.y, p.x);
        float s = fract((ang / 6.2832) + r * 1.6);
        a = smoothstep(0.12, 0.0, abs(s - 0.5) - 0.18) * smoothstep(1.0, 0.8, r) * smoothstep(0.0, 0.15, r);
    } else if (uMode < 9.5) {
        // four-point sparkle
        vec2 q = abs(p);
        float d = pow(q.x, 0.5) + pow(q.y, 0.5);
        a = smoothstep(1.0, 0.75, d);
        col = mix(col, vec3(1.0), smoothstep(0.7, 0.2, d));
    } else if (uMode < 10.5) {
        // soap-film bubble: bright rim, clear middle, a highlight
        float r = length(p);
        a = smoothstep(1.0, 0.9, r) * (0.18 + 0.82 * smoothstep(0.55, 0.95, r));
        float h = smoothstep(0.3, 0.0, length(p - vec2(-0.38, 0.4)));
        a = max(a, h * 0.9);
        col = mix(col, vec3(1.0), h + 0.3 * smoothstep(0.7, 1.0, r));
    } else {
        // food pellet: a soft round crumb
        float r = length(p);
        a = smoothstep(1.0, 0.75, r);
        col *= 0.75 + 0.35 * smoothstep(0.6, -0.4, dot(p, vec2(0.6, -0.6)));
    }
    a *= uColor.a;
    gl_FragColor = vec4(col * a, a);
}
