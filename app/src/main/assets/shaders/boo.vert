// Boo: the painted ghost as a deforming mesh. Positions are in "art px" (the 770x726 front view, y down).
attribute vec2 aP;
uniform vec4 uMap;     // xy: art px at the box centre, z: art px -> clip, w: 1 = mirror (reflection pass)
uniform vec2 uArm;     // left / right arm raise (radians)
uniform vec4 uWave;    // x: hem flutter, y: hem trail (sideways), z: time, w: breathing
uniform vec2 uLook;    // where the eyes look (-1..1), also turns the face a little
uniform vec4 uBodyK;
uniform vec2 uArmHide;  // sleeves pulled into the body (his hands are gripping the screen's edges instead)   // x,y: squash/stretch, z: lean, w: jaw open (the chin drops a little)
varying vec2 vUV;
varying float vH;
varying vec2 vArmW;   // how much each point belongs to the left / right sleeve

vec2 rot(vec2 p, vec2 c, float a) { vec2 d = p - c; float s = sin(a), k = cos(a); return c + vec2(k * d.x - s * d.y, s * d.x + k * d.y); }

void main() {
    vec2 p = aP;
    float t = uWave.z;
    // arms: cloth sleeves turning about the shoulders, curling a little more toward the tip
    vec2 pl = vec2(197., 294.), pr = vec2(573., 294.);
    // the sleeves: everything within a cone around each arm's axis, out from the shoulder
    vec2 al = normalize(vec2(17., 228.) - pl), ar = normalize(vec2(753., 228.) - pr);
    vec2 ql = p - pl, qr = p - pr;
    float wl = smoothstep(.4, .85, dot(ql, al) / (length(ql) + 1e-3)) * smoothstep(-25., 25., dot(ql, al));
    float wr = smoothstep(.4, .85, dot(qr, ar) / (length(qr) + 1e-3)) * smoothstep(-25., 25., dot(qr, ar));
    float dl = clamp(length(p - pl) / 175., 0., 1.4), dr = clamp(length(p - pr) / 195., 0., 1.4);
    float fl = .02 * sin(t * 3.1 + dl * 2.5) * dl, fr = .02 * sin(t * 2.9 + dr * 2.5 + 1.3) * dr;
    p = mix(p, rot(p, pl, (uArm.x + fl) * (.55 + .45 * dl)), wl);
    p = mix(p, rot(p, pr, -(uArm.y + fr) * (.55 + .45 * dr)), wr);
    p = mix(p, pl + (p - pl) * .1, wl * uArmHide.x);
    p = mix(p, pr + (p - pr) * .1, wr * uArmHide.y);
    // the hem: a flutter that runs down the sheet, and the trail when he moves
    float hw = smoothstep(430., 726., p.y); hw *= hw;
    p.x += hw * (uWave.x * 20. * sin(t * 2.1 - p.y * .03 + p.x * .011) + uWave.y * 120.);
    p.y += hw * hw * uWave.x * 9. * sin(t * 2.6 + p.x * .034);
    // the face slides toward where he looks, so the round head seems to turn
    vec2 fd = (p - vec2(385., 205.)) / vec2(175., 125.);
    float fw = exp(-dot(fd, fd) * 1.6);
    p += uLook * vec2(15., 8.) * fw;
    // breathing, squash/stretch and lean, all about the bottom of the sheet
    vec2 b = vec2(385., 700.);
    vec2 q = p - b;
    float br = 1. + uWave.w * .012 * smoothstep(700., 100., p.y);
    q *= vec2(uBodyK.x / br, uBodyK.y * br);
    q.x -= uBodyK.z * q.y;
    // jaw open: the lower face and body stretch down a touch
    q.y += uBodyK.w * 18. * smoothstep(240., 330., p.y);
    p = b + q;
    vUV = aP; vH = aP.y; vArmW = vec2(wl * smoothstep(.45, .85, dl), wr * smoothstep(.45, .85, dr)) * 0.;
    vec2 c = (p - uMap.xy) * uMap.z;
    gl_Position = vec4(c.x, (uMap.w > .5 ? 1. : -1.) * c.y, 0., 1.);
}
