// Boo, the ghost: a signed-distance sculpture ray-marched per pixel (GhostScene renders it into a small offscreen
// buffer around him and composites it). Local space: y up, base of the sheet at y = 0, about 1 unit tall, face to +z.
// The face is carved into the sheet itself: slanted eye sockets with glowing slit eyes inside, a heavy brow, and a
// grin that is a real cut in the head and opens into a lit mouth with fangs.
precision highp float;
varying vec2 vS;                 // screen units (min(w,h) = 1)
uniform vec3 uCam;               // camera, world
uniform vec3 uView;              // S, shift u, shift v
uniform vec3 uG;                 // his base, world
uniform mat3 uR;                 // world -> local rotation
uniform float uT;
uniform vec4 uPose;              // arm left, arm right, mouth open, eyes open (0 shut .. 1)
uniform vec4 uPose2;             // eye size, lean of the sheet (cloth lag), squash, scare (0..1)
uniform vec3 uLook;              // where the eyes look (local, unit)
uniform vec3 uBody;
uniform vec3 uRim;
uniform vec3 uEye;
uniform float uAlpha;

const vec3 EYE_L = vec3(.106, .78, .19);
const vec3 EYE_R = vec3(-.106, .78, .19);
const vec3 MOUTH = vec3(0., .60, .262);

float smin(float a, float b, float k) { float h = clamp(.5 + .5 * (b - a) / k, 0., 1.); return mix(b, a, h) - k * h * (1. - h); }
float smax(float a, float b, float k) { return -smin(-a, -b, k); }
float sdEll(vec3 p, vec3 r) { float k0 = length(p / r); float k1 = length(p / (r * r)); return k0 * (k0 - 1.) / k1; }
float sdRC(vec3 p, vec3 a, vec3 b, float r1, float r2) {
    vec3 ba = b - a; float l2 = dot(ba, ba); float rr = r1 - r2; float a2 = l2 - rr * rr; float il2 = 1. / l2;
    vec3 pa = p - a; float y = dot(pa, ba); float z = y - l2; vec3 xv = pa * l2 - ba * y; float x2 = dot(xv, xv);
    float y2 = y * y * l2; float z2 = z * z * l2; float k = sign(rr) * rr * rr * x2;
    if (sign(z) * a2 * z2 > k) return sqrt(x2 + z2) * il2 - r2;
    if (sign(y) * a2 * y2 < k) return sqrt(x2 + y2) * il2 - r1;
    return (sqrt(x2 * a2 * il2) + y * rr) * il2 - r1;
}
vec2 rot(vec2 v, float a) { float c = cos(a), s = sin(a); return vec2(c * v.x - s * v.y, s * v.x + c * v.y); }

// the eye socket, slanted down towards the nose: that slant is the whole evil look
// sharp: a straight top edge driven down hard towards the nose, a pointed outer corner, a curved bottom
float socket(vec3 p, float s) {
    vec3 e = p - vec3(s * .108, .79, .228);
    float d = sdEll(e, vec3(.092, .062, .075));
    float top = dot(e.xy, normalize(vec2(s * .62, 1.))) - .012;
    float bot = dot(e.xy, normalize(vec2(s * .38, -1.))) - .04;
    return max(max(d, top), bot);
}
// the grin: a cut that curls up at the corners; open, it drops into a mouth
float mouthCut(vec3 p, float open) {
    vec3 m = p - MOUTH;
    m.y -= 2.4 * m.x * m.x;
    m.y += .045 * open;
    return sdEll(m, vec3(.155 + .01 * open, .013 + .075 * open, .11));
}

// x: distance, y: what (0 sheet, 1 eye, 2 tooth)
vec2 map(vec3 p) {
    float t = uT;
    float sq = uPose2.z;
    p.y /= 1. + sq; p.xz *= 1. + .5 * sq;
    float lag = smoothstep(.85, 0., p.y);
    p.x += uPose2.y * lag * lag * .35 + .02 * sin(t * 1.7 - p.y * 3.) * lag;
    float th = atan(p.x, p.z);
    // the sheet: a round head on a robe that flares out towards the bottom
    float d = sdRC(p, vec3(0., -.02, 0.), vec3(0., .74, 0.), .31, .262);
    d = smin(d, length(p - vec3(0., .775, -.005)) - .272, .09);
    d -= .06 * smoothstep(.45, -.12, p.y);
    // folds hanging down the robe
    float fold = smoothstep(.6, -.05, p.y);
    d += .011 * fold * sin(th * 6. + p.y * 4. - t * 1.2) + .006 * fold * sin(th * 11. - t * 1.9);
    // the hem: pointed tails, rippling
    float w = abs(sin(th * 3.5 + .6 * sin(t * 1.5 + th * 2.)));
    float cut = -.2 + .17 * (1. - (1. - w) * (1. - w));
    // it's a sheet, not a pillar: hollow inside, so under the hem you see into the dark
    float inner = d + .04 + smoothstep(.15, .4, p.y);
    d = smax(d, -inner, .012);
    d = smax(d, (cut - p.y) * .45, .02);
    // arms: stubby, tapering, swinging from the shoulders
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        float a = i == 0 ? uPose.x : uPose.y;
        float ph = -.5 + .85 * a + .06 * sin(t * 2.3 + s);
        vec3 sh = vec3(s * .235, .55, -.01);
        vec3 dir = normalize(vec3(s * cos(ph), sin(ph), .18));
        vec3 tip = sh + dir * .31 + vec3(0., .015 * sin(t * 3.1 + s * 2.), 0.);
        d = smin(d, sdRC(p, sh, tip, .092, .036), .08);
    }
    // the face
    float open = uPose.z;
    float br = 0.;
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        // a heavy brow over each eye, pressing down on it
        vec3 b0 = vec3(s * .035, .812, .268), b1 = vec3(s * .17, .875, .215);
        br = smin(i == 0 ? 1. : br, sdRC(p, b0, b1, .02, .007), .02);
    }
    d = smin(d, br, .045);
    d = smax(d, -socket(p, 1.), .009);
    d = smax(d, -socket(p, -1.), .009);
    // a deep nose-crease between the brows
    d = smax(d, -sdRC(p, vec3(0., .80, .29), vec3(0., .86, .28), .012, .006), .02);
    d = smax(d, -mouthCut(p, open), .016);
    vec2 r = vec2(d, 0.);
    // the eyes, sunk in the sockets
    float eb = .036 * uPose2.x;
    float de = min(length(p - EYE_L) - eb, length(p - EYE_R) - eb);
    if (de < r.x) r = vec2(de, 1.);
    // fangs: grow out of the upper lip (their roots are buried in it), hang over the bottom lip
    for (int i = 0; i < 2; i++) {
        float s = i == 0 ? 1. : -1.;
        float x = s * .058;
        float lip = MOUTH.y + 2.4 * x * x - .045 * open + .013 + .075 * open;     // the upper edge of the cut
        float zs = MOUTH.z - 1.25 * x * x;
        vec3 a = vec3(x, lip + .01, zs - .004), b = vec3(x * 1.04, lip - .042 - .018 * open, zs + .018 - .012 * open);
        float dt = sdRC(p, a, b, .0135, .0015);
        if (dt < r.x - .002) r.y = 2.;
        r.x = smin(r.x, dt, .006);
    }
    return r;
}

vec3 nrm(vec3 p) {
    vec2 k = vec2(1., -1.) * .0015;
    return normalize(k.xyy * map(p + k.xyy).x + k.yyx * map(p + k.yyx).x + k.yxy * map(p + k.yxy).x + k.xxx * map(p + k.xxx).x);
}
float ao(vec3 p, vec3 n) {
    float o = 0., w = 1.;
    for (int i = 1; i < 5; i++) { float h = .012 + .03 * float(i * i) * .25; o += w * (h - map(p + n * h).x); w *= .62; }
    return clamp(1. - 2.6 * o, 0., 1.);
}

void main() {
    // the ray, world -> local
    vec3 ro = uCam;
    vec3 rd = normalize(vec3((vS.x - uView.y) / uView.x, (vS.y - uView.z) / uView.x, -1.));
    ro = uR * (ro - uG); rd = uR * rd;
    // the box he lives in
    vec3 bmin = vec3(-.72, -.26, -.5), bmax = vec3(.72, 1.18, .5);
    vec3 ir = 1. / rd; vec3 t0 = (bmin - ro) * ir, t1 = (bmax - ro) * ir;
    vec3 tn = min(t0, t1), tf = max(t0, t1);
    float tA = max(max(tn.x, tn.y), tn.z), tB = min(min(tf.x, tf.y), tf.z);
    if (tB < max(tA, 0.)) { gl_FragColor = vec4(0.); return; }
    float t = max(tA, 0.); vec2 h = vec2(1., 0.); bool hit = false;
    for (int i = 0; i < 90; i++) {
        h = map(ro + rd * t);
        if (h.x < .0007 * t) { hit = true; break; }
        t += h.x * .9;
        if (t > tB) break;
    }
    if (!hit) { gl_FragColor = vec4(0.); return; }
    for (int i = 0; i < 3; i++) t += map(ro + rd * t).x;
    vec3 p = ro + rd * t; vec3 n = nrm(p);
    vec3 L = normalize(uR * vec3(-.35, .75, .55));
    float open = uPose.z, eo = uPose.w, scare = uPose2.w;
    float fr = pow(1. - clamp(dot(n, -rd), 0., 1.), 3.);
    vec3 col;
    if (h.y > 1.5) {
        // a fang: bone white, lit by the mouth
        float dif = clamp(dot(n, L) * .5 + .5, 0., 1.);
        col = vec3(.93, .9, .84) * (.35 + .75 * dif) + uEye * .25 * open;
    } else if (h.y > .5) {
        // an eye: a burning orb, white-hot in the middle, turned to where he looks
        vec3 c = p.x > 0. ? EYE_L : EYE_R;
        vec3 e = normalize(p - c);
        float ca = dot(e, normalize(uLook));
        float core = smoothstep(.55, .97, ca);
        float scareK = 1. + .6 * scare;
        col = uEye * (.04 + 1.5 * smoothstep(.15, .9, ca)) * scareK;
        col = mix(col, mix(uEye, vec3(1., .95, .9), .6) * 1.5, core * core * core);
        // the wet glint
        vec3 gl = normalize(vec3(-.35, .5, .8));
        col += vec3(1.) * pow(clamp(dot(reflect(rd, n), gl), 0., 1.), 80.) * .5;
        // the lid: comes down over the eye; it is the sheet itself, dark in the socket
        float s = p.x > 0. ? 1. : -1.;
        vec2 q = rot((p - c).xy, s * .42);
        q.y += 6. * q.x * q.x * (1. - eo);                       // shut, the lids meet in a sly curve
        float lidY = mix(-.004, .07, eo), lowY = mix(-.004, -.08, eo);
        float lid = max(smoothstep(lidY - .004, lidY + .004, q.y), 1. - smoothstep(lowY - .004, lowY + .004, q.y));
        // the lid is his own sheet: lit like it, a touch darker in the socket
        vec3 lc = uBody * (.35 + .45 * clamp(dot(n, L) * .5 + .5, 0., 1.));
        col = mix(col, lc, lid);
        // shut, the seam: a dark line with a thread of his light leaking through
        float seam = (1. - smoothstep(0., .007, abs(q.y - lidY))) * (1. - eo);
        col = mix(col, vec3(.04, .02, .05), seam * .9);
        col += uEye * .5 * (1. - smoothstep(0., .0025, abs(q.y - lidY))) * (1. - eo);
    } else {
        // the sheet: soft wrapped light, rim in his rim colour, his own eyes and mouth lighting his face
        float dif = clamp(dot(n, L) * .55 + .45, 0., 1.);
        float a = ao(p, n);
        col = uBody * (.16 + .9 * dif) * mix(.35, 1., a);
        col += uRim * fr * .85;
        col += uBody * .05;
        // in the sockets and the mouth: shadow, then their glow
        float inS = 1. - smoothstep(-.004, .012, min(socket(p, 1.), socket(p, -1.)));
        float inM = 1. - smoothstep(-.004, .01, mouthCut(p, open));
        col = mix(col, uBody * .05 + vec3(.02, 0., .01), inS * .92);
        float eg = exp(-length(p - EYE_L) * 22.) + exp(-length(p - EYE_R) * 22.);
        col += uEye * eg * (.2 + .6 * eo) * (1. + .5 * scare) * (1. - .4 * inS);
        if (inM > 0.) {
            // a dark throat, lit from deep inside by the same fire as his eyes
            vec2 mq = (p - MOUTH).xy; mq.y -= 2.4 * mq.x * mq.x;
            float deep = clamp((MOUTH.z - .02 - p.z) / .08, 0., 1.);
            float glow = exp(-dot(mq, mq) * 160.) * deep;
            vec3 mc = vec3(.03, .004, .02) + uEye * (.08 + .55 * open) * glow + vec3(.2, .02, .04) * .25 * deep;
            col = mix(col, mc, inM);
        }
        col += uEye * .35 * open * exp(-length(p - MOUTH) * 9.);
    }
    // a little see-through at the edges, and fading where the hem tails thin out
    float a = uAlpha * (1. - .35 * fr) * smoothstep(-.21, -.06, p.y);
    gl_FragColor = vec4(col * a, a);
}
