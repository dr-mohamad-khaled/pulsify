precision highp float;
// Boo's skin: the painting, with a jaw that really opens, eyes that glow, look around, widen and close.
uniform sampler2D uTex;   // the painting (art px / uSize), straight alpha
uniform sampler2D uLid;   // closed-eye skin over the face box (rgb) + the socket mask (a)
uniform vec2 uSize;       // art px across the whole texture (the art sits in its top-left corner)
uniform vec4 uFace;       // jaw open 0..1, eyes open 0..1, eyes wide 0..1, scare 0..1
uniform vec2 uLook;       // -1..1
uniform vec3 uBody;       // body tint (also the beat brightness)
uniform vec3 uEye;        // eye colour
uniform vec2 uAlpha;      // x: body opacity, y: eye opacity (he can vanish and leave his eyes)
varying vec2 vUV;
varying float vH;
varying vec2 vArmW;
uniform vec2 uArmHide;    // sleeves taken out (his hands are gripping the screen's edges instead)

const vec4 FACE = vec4(265., 110., 240., 130.);   // the lid texture's box (x, y, w, h)
const vec2 EL = vec2(323., 178.), ER = vec2(447., 178.);
const float MID = 385.;   // he is symmetric about this line

vec4 tex(vec2 px) { return texture2D(uTex, px / uSize); }
vec4 lid(vec2 px) { vec2 u = (px - FACE.xy) / FACE.zw; return (u.x < 0. || u.y < 0. || u.x > 1. || u.y > 1.) ? vec4(0.) : texture2D(uLid, u); }

// the top of the mouth slit, its painted gap, and how wide the opening is across the grin
float lipU(float x) { float t = (x - MID) / 80.; t *= t; return 266.23 + t * (-19.85 - 12.80 * t); }
float prof(float x) { float d = (x - MID) / 79.; return sqrt(max(0., 1. - d * d)); }

void main() {
    vec2 s = vUV;
    float open = uFace.x, eo = uFace.y, wide = uFace.z, scare = uFace.w;
    // eyes widen: the sockets swell about their centres
    float k = 1. + .32 * wide;
    vec2 d0 = s - EL; s = EL + d0 / mix(1., k, exp(-dot(d0, d0) / 4600.));
    vec2 d1 = s - ER; s = ER + d1 / mix(1., k, exp(-dot(d1, d1) / 4600.));

    // the jaw: below the lip line everything slides down; the gap shows the mouth inside, the fangs stay up
    bool inMouth = false; float mDepth = 0., fangK = 0.; vec3 fangC = vec3(1.);
    float pr = prof(s.x);
    if (open > .002 && pr > 0.) {
        float U = lipU(s.x), o = open * 62. * pr, dd = s.y - U;
        if (dd > 0.) {
            float gap = 7. * pr;
            if (dd < o + gap) {
                // fangs hang from the upper jaw
                inMouth = true; mDepth = clamp(dd / (o + gap), 0., 1.);
                vec4 f = tex(vec2(s.x, U + dd));
                // the fangs: the painted ones, cut to a tapering point
                float fl = 1. - smoothstep(9., 14., dd);
                float fw = max(1. - abs(s.x - 349.) / (7.5 * (1. - dd / 15.)), 1. - abs(s.x - 421.) / (7.5 * (1. - dd / 15.)));
                fangK = clamp(fw * 4., 0., 1.) * fl * smoothstep(.35, .6, dot(f.rgb, vec3(.333)));
                fangC = f.rgb;
            } else {
                float fall = 1. - smoothstep(0., 260., dd - o);
                s.y -= o * fall;
                // the painted fang tips must not ride down with the chin: hide them in the dark of the mouth
                float ds = s.y - U;
                float fz = max(1. - abs(s.x - 349.) / 9., 1. - abs(s.x - 421.) / 9.);
                if (ds < 16. && fz > 0. && open > .05) {
                    // take the lip from the column just beside the fang instead
                    float fc = s.x < MID ? 349. : 421.;
                    s.x = fc + (s.x < fc ? -9.5 : 9.5);
                    s.y = lipU(s.x) + ds;
                }
            }
        }
    }

    vec4 c = tex(s);
    vec3 col = c.rgb * uBody;
    float a = c.a;

    // the eye sockets: dark hollows lit by a burning orb, closed by lids of his own skin
    vec4 L = lid(s);
    float m = smoothstep(.46, .54, L.a), eyeA = 0.;
    float shut = 1. - eo;
    bool left = s.x < MID;
    vec2 ec = left ? EL : ER;
    if (L.a > .02) {
        vec2 rad = vec2(16., 19.);
        rad *= 1. + .25 * wide;
        vec2 oc = ec + vec2(left ? 13. : -13., -1.) + uLook * vec2(10., 9.);
        vec2 q = (s - oc) / rad;
        float r2 = dot(q, q);
        float glow = (.55 + .45 * eo) * (1. + .6 * scare);
        vec3 hollow = uEye * (.045 + .30 * exp(-r2 * .35) * glow);
        hollow *= .55 + .45 * smoothstep(-1.2, 1.4, q.y);               // the brow shades the top
        float disc = 1. - smoothstep(.86, 1.06, sqrt(r2));
        vec3 hot = mix(uEye * 1.05, mix(uEye, vec3(1., .85, .7), .45), exp(-r2 * 2.6)) * (.9 + .25 * scare);
        vec3 inner = mix(hollow, hot, disc * smoothstep(.15, .6, eo));
        // lids: they come down from the brow; shut, the hollow fills with his own skin and a soft lash line
        float top = 172. - abs(s.x - MID - (left ? -21. : 21.)) * .49;
        float yl = mix(top - 6. - 26. * wide, 226., shut);
        float lidOn = smoothstep(yl + 1.2, yl - 1.2, s.y);
        vec3 skin = L.rgb * uBody;
        inner = mix(inner, skin, lidOn);
        col = mix(col, inner, m);
        // shut: the painted rim of the socket melts into the lid too
        col = mix(col, skin, (1. - m) * smoothstep(.04, .45, L.a) * smoothstep(.45, 1., shut));
        float hw = 31.;
        float dx = (s.x - ec.x) / hw;
        float arc = ec.y + 3. + 9. * (1. - dx * dx);
        float la = (s.y - arc) / 1.7; float lash = exp(-la * la) * smoothstep(1., .7, abs(dx)) * smoothstep(.6, 1., shut);
        col *= 1. - .72 * lash;
        float lb = (s.y - arc + 5.) / 4.;
        col *= 1. - .18 * exp(-lb * lb) * smoothstep(1., .6, abs(dx)) * smoothstep(.6, 1., shut);
        eyeA = m * (1. - lidOn) * (disc * .9 + .25);
    }
    if (inMouth) {
        float t = mDepth;
        vec3 throat = mix(vec3(.16, .015, .03), vec3(.02, .0, .008), smoothstep(.0, .7, t));
        float tw = (s.x - MID) / 40.;
        throat += uEye * .35 * exp(-tw * tw) * smoothstep(.35, 1., t) * (.5 + .5 * scare);
        throat *= .55 + .45 * smoothstep(.0, .25, t);                    // the upper lip's shadow
        col = mix(throat, fangC * uBody, fangK); a = 1.;
    }
    a *= 1. - smoothstep(.25, .75, vArmW.x) * uArmHide.x - smoothstep(.25, .75, vArmW.y) * uArmHide.y;
    a = max(a, 0.);
    float aa = max(a * uAlpha.x, eyeA * uAlpha.y);
    if (uAlpha.x < .999) col = mix(col * (m > .003 ? 1. : 0.), col, uAlpha.x);
    gl_FragColor = vec4(col * aa, aa);
}
