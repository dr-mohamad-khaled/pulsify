// Boo, the ghost. A signed-distance sculpture, ray-marched per pixel into the sprite buffer (GhostScene).
// Local space: y up, the hem at y ~ 0, the crown at y ~ 1.03, face to +z.
// The design: a soft, heavy sheet — a broad dome of a head that melts into a body that flares into a ruffled,
// lobed skirt; wide wing-like arms that are part of the same cloth. The face is pressed into the head, not
// stuck on: a V of brow pushing down into two sharp almond sockets with burning orbs deep inside, a crooked
// smirk with puffed cheeks, and two fangs that grow from the upper lip. Lit like a sculpted clay/cloth render:
// soft key light with soft shadows, ambient occlusion, light glowing through the thin parts.
precision highp float;
varying vec2 vS;
uniform vec3 uCam;
uniform vec3 uView;              // S, shift u, shift v
uniform vec3 uG;
uniform mat3 uR;                 // world -> local
uniform float uT;
uniform vec4 uPose;              // arm left, arm right, mouth open, eyes open
uniform vec4 uPose2;             // eye size, cloth lag, squash, scare
uniform vec3 uLook;              // where the eyes look (local, unit)
uniform vec3 uBody;
uniform vec3 uRim;
uniform vec3 uEye;
uniform float uAlpha;

const vec3 HEAD = vec3(0., .73, 0.);
const float HR = .305;

float smin(float a, float b, float k) { float h = clamp(.5 + .5 * (b - a) / k, 0., 1.); return mix(b, a, h) - k * h * (1. - h); }
float smax(float a, float b, float k) { return -smin(-a, -b, k); }
vec2 rot(vec2 v, float a) { float c = cos(a), s = sin(a); return vec2(c * v.x - s * v.y, s * v.x + c * v.y); }
float sdRC(vec3 p, vec3 a, vec3 b, float r1, float r2) {
    vec3 ba = b - a; float l2 = dot(ba, ba); float rr = r1 - r2; float a2 = l2 - rr * rr; float il2 = 1. / l2;
    vec3 pa = p - a; float y = dot(pa, ba); float z = y - l2; vec3 xv = pa * l2 - ba * y; float x2 = dot(xv, xv);
    float y2 = y * y * l2; float z2 = z * z * l2; float k = sign(rr) * rr * rr * x2;
    if (sign(z) * a2 * z2 > k) return sqrt(x2 + z2) * il2 - r2;
    if (sign(y) * a2 * y2 < k) return sqrt(x2 + y2) * il2 - r1;
    return (sqrt(x2 * a2 * il2) + y * rr) * il2 - r1;
}
// an almond (vesica), long along x
float almond(vec2 p, float r, float d) {
    p = abs(p.yx); float b = sqrt(r * r - d * d);
    return ((p.y - b) * d > p.x * b) ? length(p - vec2(0., b)) : length(p - vec2(-d, 0.)) - r;
}
// how far forward the face is at a point of it
float faceZ(vec2 xy) { vec2 q = xy - HEAD.xy; return sqrt(max(.0, HR * HR - dot(q, q))); }

// --- the face, as 2D shapes in the face plane (x, y), pressed in along z
float eyeOpenK() { return mix(.12, 1., uPose.w) * (1. + .25 * uPose2.w); }
vec2 eyeC(float s) { return vec2(s * .104, .758); }
float socket2(vec2 xy, float s) {
    vec2 e = xy - eyeC(s);
    e = rot(e, -s * .38);                          // the inner corner pulled down: the scowl
    e.y /= eyeOpenK();
    float a = almond(e, .108, .064);
    return max(a, e.y - .016);                     // the brow flattens the top edge
}
float mouthCurve(float x) { return .598 + 1.75 * x * x + .9 * x * x * x; }   // a smirk: one corner higher
float mouthHalf(float x, float open) { float w = .158; float k = max(0., 1. - (x / w) * (x / w)); return (.011 + .06 * open) * pow(k, .6); }
float mouth2(vec2 xy, float open) {
    float x = xy.x; float c = mouthCurve(x) - .035 * open;
    return max(abs(xy.y - c) - mouthHalf(x, open), abs(x) - .158);
}
vec3 eyeP(float s) { vec2 c = eyeC(s) + vec2(s * .006, -.004); return vec3(c, faceZ(c) - .048); }

// x: distance; y: material (0 sheet, 1 eye, 2 fang)
vec2 map(vec3 p) {
    float t = uT;
    float sq = uPose2.z;
    p.y /= 1. + sq; p.xz *= 1. + .5 * sq;
    // the cloth trails behind when he moves
    float lag = smoothstep(.8, -.1, p.y);
    p.x += uPose2.y * lag * lag * .4 + .018 * sin(t * 1.6 - p.y * 3.5) * lag;
    float th = atan(p.x, p.z);

    // the body: a profile of revolution, a little flatter front to back, flaring into the skirt
    float y = clamp(p.y, -.25, .85);
    float flare = pow(smoothstep(.48, -.14, y), 1.5);
    float r = .262 + .03 * smoothstep(.78, .42, y) + .12 * flare;
    r += .028 * flare * sin(4. * th + 1.1 + .7 * sin(t * 1.2 + th) + p.y * 4.);          // ruffles
    float body = (length(vec2(p.x, p.z * 1.1)) - r) * .9;
    body = smax(body, p.y - .78, .12);
    float d = smin(body, length((p - HEAD) * vec3(1., 1.02, 1.08)) - HR, .16);
    // soft folds running down into the skirt
    float fold = smoothstep(.55, -.05, p.y);
    d += .009 * fold * sin(th * 7. + p.y * 5. - t * 1.1) + .005 * fold * sin(th * 13. - t * 1.7);
    // hollow: a sheet, not a pillar
    float inner = d + .035 + smoothstep(-.1, .06, p.y);
    d = smax(d, -inner, .012);
    // the hem: rounded lobes hanging down, sharp gaps between them, swaying
    float w = abs(sin(2.5 * th + .5 * sin(t * 1.4 + th * 1.5)));
    float cut = -.13 + .16 * (1. - w) * (1. - w);
    d = smax(d, (cut - p.y) * .5, .025);

    // arms: wide wing-like flaps of the same cloth, curling up at the tips
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        float a = i == 0 ? uPose.x : uPose.y;
        float ph = -.22 + .55 * a + .05 * sin(t * 2.1 + s);
        vec2 dir = vec2(s * cos(ph), sin(ph));
        vec3 q = p - vec3(s * (.2 + .025 * a), .5 + .02 * a, -.01);
        float u = dot(q.xy, dir); float v = dot(q.xy, vec2(-dir.y, dir.x) * s);
        v -= .5 * max(u, 0.) * max(u, 0.) * (.6 + .2 * sin(t * 2.7 + s));
        vec3 l = vec3(u, v, q.z * 1.45);
        vec3 l2 = vec3(l.x, l.y, l.z * 1.25);
        float arm = sdRC(l2, vec3(0.), vec3(.33, 0., 0.), .12, .058) * .72;
        d = smin(d, arm, .1);
    }

    // the face (only the front of the head)
    float open = uPose.z;
    float front = smoothstep(.05, .2, p.z);
    vec2 xy = p.xy;
    // brows: a V of muscle pushing down, a furrow where they meet
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        vec2 a = vec2(s * .018, .79), b = vec2(s * .195, .868);
        vec2 pa = xy - a, ba = b - a; float h = clamp(dot(pa, ba) / dot(ba, ba), 0., 1.);
        float dl = length(pa - ba * h);
        d -= front * .026 * exp(-dl * dl / .0011) * (.75 + .5 * h);
    }
    d += front * .011 * exp(-xy.x * xy.x / .00025 - (xy.y - .81) * (xy.y - .81) / .0014);
    // cheeks puffed up by the grin, more on the smirking side
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        vec2 c = vec2(s * .158, mouthCurve(s * .158) + .03);
        d -= front * (.017 + .006 * s) * exp(-dot(xy - c, xy - c) / .0018) * (1. - .5 * open);
    }
    // the sockets: sharp almonds pressed deep, narrowing as they go in
    float fz = faceZ(xy);
    float sk = min(socket2(xy, 1.), socket2(xy, -1.));
    d = smax(d, -(sk + max(0., fz - .01 - p.z) * .42), .007);
    // the mouth: a crooked cut that opens into a deep mouth
    float m = mouth2(xy, open);
    d = smax(d, -(m + max(0., fz - .006 - p.z) * (.25 - .12 * open)), .006);
    vec2 res = vec2(d, 0.);

    // the eyes: burning orbs at the bottom of the sockets
    float eb = .03 * (1. + .35 * (uPose2.x - 1.)) * mix(.5, 1., uPose.w);
    float de = min(length(p - eyeP(1.)), length(p - eyeP(-1.))) - eb;
    if (de < res.x) res = vec2(de, 1.);
    // the fangs: rooted in the upper lip, hanging over the lower one
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        float x = s * .052;
        float up = mouthCurve(x) - .035 * open + mouthHalf(x, open);
        float zs = faceZ(vec2(x, up));
        vec3 a = vec3(x, up + .01, zs - .008), b = vec3(x * 1.06, up - .05 - .02 * open, zs + .014 - .012 * open);
        float dt = sdRC(p, a, b, .016, .0015);
        if (dt < res.x - .002) res.y = 2.;
        res.x = smin(res.x, dt, .005);
    }
    return res;
}

vec3 nrm(vec3 p) {
    vec2 k = vec2(1., -1.) * .0012;
    return normalize(k.xyy * map(p + k.xyy).x + k.yyx * map(p + k.yyx).x + k.yxy * map(p + k.yxy).x + k.xxx * map(p + k.xxx).x);
}
float ao(vec3 p, vec3 n) {
    float o = 0., w = 1.;
    for (int i = 1; i < 6; i++) { float h = .01 + .025 * float(i * i) * .2; o += w * (h - map(p + n * h).x); w *= .7; }
    return clamp(1. - 2.2 * o, 0., 1.);
}
float shadow(vec3 ro, vec3 rd) {
    float res = 1., t = .015;
    for (int i = 0; i < 14; i++) {
        float h = map(ro + rd * t).x;
        res = min(res, 9. * h / t);
        t += clamp(h, .01, .08);
        if (res < .02 || t > .9) break;
    }
    return clamp(res, 0., 1.);
}

void main() {
    vec3 ro = uR * (uCam - uG);
    vec3 rd = uR * normalize(vec3((vS.x - uView.y) / uView.x, (vS.y - uView.z) / uView.x, -1.));
    vec3 bmin = vec3(-.78, -.3, -.5), bmax = vec3(.78, 1.25, .5);
    vec3 ir = 1. / rd; vec3 t0 = (bmin - ro) * ir, t1 = (bmax - ro) * ir;
    vec3 tn = min(t0, t1), tf = max(t0, t1);
    float tA = max(max(tn.x, tn.y), tn.z), tB = min(min(tf.x, tf.y), tf.z);
    if (tB < max(tA, 0.)) { gl_FragColor = vec4(0.); return; }
    float t = max(tA, 0.); vec2 h = vec2(1., 0.); bool hit = false;
    for (int i = 0; i < 96; i++) {
        h = map(ro + rd * t);
        if (h.x < .0006 * t) { hit = true; break; }
        t += h.x * .85;
        if (t > tB) break;
    }
    if (!hit) { gl_FragColor = vec4(0.); return; }
    for (int i = 0; i < 2; i++) t += map(ro + rd * t).x;
    vec3 p = ro + rd * t; vec3 n = nrm(p);
    vec3 L = normalize(uR * vec3(-.45, .75, .55));
    float open = uPose.z, eo = uPose.w, scare = uPose2.w;
    vec3 v = -rd;
    float fr = pow(1. - clamp(dot(n, v), 0., 1.), 4.);
    vec2 xy = p.xy; float fz = faceZ(xy);
    float onFace = step(.06, p.z);
    vec3 col;
    if (h.y > 1.5) {
        float dif = clamp(dot(n, L) * .5 + .5, 0., 1.);
        col = vec3(.95, .92, .86) * (.3 + .75 * dif) + uEye * .3 * open;
        col += pow(clamp(dot(n, normalize(L + v)), 0., 1.), 30.) * .3;
    } else if (h.y > .5) {
        // a burning orb: white-hot where it faces where he looks, his colour around it
        float s = p.x > 0. ? 1. : -1.;
        vec3 e = normalize(p - eyeP(s));
        float ca = dot(e, normalize(uLook));
        float hot = smoothstep(.35, .95, ca);
        col = uEye * (.5 + 1.7 * hot) * (1. + .6 * scare);
        col = mix(col, vec3(1., .96, .92) * 1.8, pow(hot, 4.) * .8);
        col *= mix(.25, 1., eo);
    } else {
        float sh = shadow(p + n * .006, L);
        float a = ao(p, n);
        float wrap = clamp((dot(n, L) + .3) / 1.3, 0., 1.);
        // light through the cloth: thin places (arms, hem, edges) glow from within
        float thick = clamp(-map(p - n * .07).x / .07, 0., 1.);
        vec3 base = uBody;
        col = base * (.13 + .1 * n.y) * a;
        col += base * .95 * wrap * mix(.35, 1., sh) * mix(.55, 1., a);
        col += base * mix(vec3(1.), uRim, .5) * (1. - thick) * .12 * (.5 + .5 * a);
        col += pow(clamp(dot(n, normalize(L + v)), 0., 1.), 24.) * .16 * sh;
        col += uRim * fr * .55;
        // the face holes: dark inside, lit by the eyes and the throat
        float sk = min(socket2(xy, 1.), socket2(xy, -1.));
        float inS = (1. - smoothstep(-.002, .01, sk)) * step(p.z, fz - .002) * onFace;
        float m = mouth2(xy, open);
        float inM = (1. - smoothstep(-.002, .008, m)) * step(p.z, fz - .002) * onFace;
        float eg = exp(-length(p - eyeP(1.)) * 34.) + exp(-length(p - eyeP(-1.)) * 34.);
        col = mix(col, vec3(.035, .01, .02) * base, inS * .95);
        col += uEye * eg * (.35 + 1.1 * inS) * mix(.15, 1., eo) * (1. + .6 * scare);
        float deep = clamp((fz - p.z) / .07, 0., 1.);
        vec3 mc = vec3(.03, .006, .012) + uEye * (.05 + .32 * open) * deep * deep * exp(-abs(xy.x) * 9.);
        col = mix(col, mc, inM * .97);
        col += uEye * .25 * open * exp(-length(p - vec3(0., .58, .24)) * 10.) * (1. - inM);
    }
    float alpha = uAlpha * (1. - .3 * fr) * smoothstep(-.24, -.08, p.y);
    gl_FragColor = vec4(col * alpha, alpha);
}
