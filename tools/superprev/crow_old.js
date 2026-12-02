// A line-for-line port of engine/StatueCrow.kt (perched birds: the crow and the sitting parrots).
const WALK_MAX=0.45, WALK_SPEED=0.36, TURN_RATE=2.4, STEP_HZ=1.7;
const LEN={CAW:1.9,PEER:1.7,TILT:1.5,SHAKE:0.75,CHIRP:1.2,BOB:1.3};
export class StatueCrow {
  constructor(){ this.parrot=false; this.walkNear=2.7; this.bones=0; this.t=0; this.bass=0; this.seed=7; this.yaw=NaN; this.restAz=0;
    this.px=0; this.pz=0; this.goX=0; this.goZ=0; this.leg='IDLE'; this.legDelay=0; this.gait=0; this.gaitAmp=0; this.hopFrom=0; this.hopTo=0; this.hopT=-1; this.hopsLeft=0; this.hopDelay=0; this.landBob=0;
    this.gY=0; this.gP=0; this.gR=0; this.tgY=0; this.tgP=0; this.tgR=0; this.snap=20; this.holdT=1; this.glances=0;
    this.touching=false; this.touchX=0; this.touchY=0; this.act='NONE'; this.actT=0; this.actLen=0; this.nextAct=3.5; this.startle=0; this.dyBody=0; }
  rnd(){ this.seed=(this.seed*16807)%2147483647; return (this.seed-1)/2147483646; }
  r(a,b){ return a+this.rnd()*(b-a); }
  setRig(par,heads){ this.bones=par.length; this.parent=par; this.head=heads; this.mats=new Float32Array(this.bones*12); this.rot=new Float32Array(this.bones*3); this.world=[...Array(this.bones)].map(()=>new Float32Array(12)); this.yaw=NaN; }
  touch(x,y,down){ if(down&&!this.touching) this.holdT=0; this.touching=down; if(down){ this.touchX=x; this.touchY=y; } if(!down) this.holdT=0.4; }
  kick(dir){ if(!this.bones) return; this.startle=1; this.act='NONE'; if(this.parrot) this.legDelay=0.3; else this.hopDelay=0.28; }
  planHops(){ const d=wrap(this.restAz-(this.hopT>=0?this.hopTo:this.yaw)); this.hopsLeft=Math.abs(d)<0.2?0:Math.min(3,Math.max(1,Math.ceil(Math.abs(d)/1.35))); }
  rest(az,dist){ if(dist===undefined) dist=this.walkNear;
    if(!this.parrot){ if(Math.abs(wrap(az-this.restAz))<1e-3) return; this.restAz=az; if(isNaN(this.yaw)){ this.yaw=az; this.gY=az; this.tgY=az; return; }
      this.tgY=az; this.tgP=0; this.tgR=0; this.snap=26; this.holdT=this.r(1.2,2); this.glances=0; if(this.hopDelay<=0) this.hopDelay=0.35; this.hopsLeft=0; this.planHops(); return; }
    if(Math.abs(wrap(az-this.restAz))<1e-3 && this.leg!=='IDLE') return;
    const k=clamp((dist-this.walkNear)*0.45,0,WALK_MAX), nx=Math.sin(az)*k, nz=Math.cos(az)*k;
    if(Math.abs(wrap(az-this.restAz))<1e-3 && Math.abs(nx-this.goX)+Math.abs(nz-this.goZ)<0.01) return;
    this.restAz=az; this.goX=nx; this.goZ=nz;
    if(isNaN(this.yaw)){ this.yaw=az; this.gY=az; this.tgY=az; this.px=nx; this.pz=nz; return; }
    this.tgY=az; this.tgP=0; this.tgR=0; this.snap=26; this.holdT=this.r(1.2,2); this.glances=0;
    if(this.legDelay<=0) this.legDelay=0.35;
    this.leg=(Math.abs(this.goX-this.px)+Math.abs(this.goZ-this.pz)>0.04)?'TURN_TO_PATH':'TURN_TO_YOU'; }
  update(dt,time,musicBass){ this.t=time; this.bass+=(musicBass-this.bass)*Math.min(1,dt*14); if(!this.bones) return;
    if(isNaN(this.yaw)){ this.yaw=this.restAz; this.gY=this.restAz; this.tgY=this.restAz; }
    this.startle=Math.max(0,this.startle-dt/0.9);
    this.landBob=Math.max(0,this.landBob-dt/0.55); if(this.hopDelay>0) this.hopDelay-=dt;
    if(this.hopT>=0){ this.hopT+=dt/0.46; if(this.hopT>=1){ this.yaw=this.hopTo; this.hopT=-1; this.landBob=1; this.planHops(); this.hopDelay=this.hopsLeft>0?0.08:0; } }
    else if(this.hopsLeft>0&&this.hopDelay<=0){ const d=wrap(this.restAz-this.yaw); this.hopFrom=this.yaw; this.hopTo=this.yaw+Math.sign(d)*Math.min(Math.abs(d)/this.hopsLeft,1.35); this.hopT=0; this.hopsLeft--; }
    if(this.hopT>=0) this.yaw=this.hopFrom+(this.hopTo-this.hopFrom)*smooth(clamp((this.hopT-0.22)/0.56,0,1));
    if(this.legDelay>0) this.legDelay-=dt;
    let stepping=false;
    if(this.leg!=='IDLE' && this.legDelay<=0){ stepping=true;
      if(this.leg==='TURN_TO_PATH'||this.leg==='TURN_TO_YOU'){ const want=this.leg==='TURN_TO_PATH'?Math.atan2(this.goX-this.px,this.goZ-this.pz):this.restAz; const d=wrap(want-this.yaw), st=TURN_RATE*dt;
        if(Math.abs(d)<=st){ this.yaw+=d; this.leg=this.leg==='TURN_TO_PATH'?'WALK':'IDLE'; } else this.yaw+=Math.sign(d)*st; }
      else if(this.leg==='WALK'){ const dx=this.goX-this.px, dz=this.goZ-this.pz, dl=Math.hypot(dx,dz), v=WALK_SPEED*Math.min(1,this.gaitAmp+0.2)*dt;
        if(dl<=v){ this.px=this.goX; this.pz=this.goZ; this.leg='TURN_TO_YOU'; } else { this.px+=dx/dl*v; this.pz+=dz/dl*v; this.yaw+=wrap(Math.atan2(dx,dz)-this.yaw)*Math.min(1,dt*6); } } }
    this.gaitAmp+=((stepping?1:0)-this.gaitAmp)*Math.min(1,dt*7);
    if(this.gaitAmp>0.01) this.gait+=dt*2*Math.PI*STEP_HZ; else this.gait=0;
    this.holdT-=dt;
    const moving=this.leg!=='IDLE'||this.hopT>=0||this.hopsLeft>0||this.startle>0.4;
    if(moving){ this.tgY=this.restAz; this.tgP=0; this.tgR=0; this.snap=26; }
    else if(this.touching && this.act==='NONE'){ this.tgY=this.restAz+this.touchX*0.6; this.tgP=this.touchY*0.4; this.tgR=-this.touchX*0.1; this.snap=10; this.glances=0; }
    else if(this.act==='NONE' && this.holdT<=0){
      if(this.glances>0){ this.glances--; this.tgY=this.restAz+this.r(-1.3,1.3); this.tgP=this.r(-0.25,0.35); this.tgR=this.r(-0.15,0.15); this.snap=this.r(16,26); this.holdT=this.r(0.5,1.6); }
      else { this.tgY=this.restAz+this.r(-0.1,0.1); this.tgP=this.r(-0.06,0.08); this.tgR=this.rnd()<0.25?this.r(-0.3,0.3):this.r(-0.06,0.06); this.snap=this.r(14,24); this.holdT=this.r(0.7,1.8); if(this.rnd()<0.22) this.glances=1+Math.floor(this.rnd()*3); } }
    const k=1-Math.exp(-this.snap*dt); this.gY+=wrap(this.tgY-this.gY)*k; this.gP+=(this.tgP-this.gP)*k; this.gR+=(this.tgR-this.gR)*k;
    if(this.act!=='NONE'){ this.actT+=dt; if(this.actT>=this.actLen){ this.act='NONE'; this.nextAct=this.r(3,7); this.holdT=0; } }
    else if(!moving){ this.nextAct-=dt; if(this.nextAct<=0){ const n=Math.floor(this.rnd()*10);
      this.act=this.parrot?(n<=2?'CHIRP':n<=5?'BOB':n<=7?'PEER':'TILT'):(n<=3?'CAW':n<=6?'PEER':'TILT');
      this.actT=0; this.actLen=LEN[this.act]; this.tgY=this.restAz; this.tgP=0; this.tgR=0; this.snap=22; this.glances=0; } }
  }
  perform(a){ if(this.leg!=='IDLE') return; if(this.parrot&&a==='CAW') a='CHIRP'; this.act=a; this.actT=0; this.actLen=LEN[a]; this.tgY=this.restAz; this.tgP=0; this.tgR=0; this.snap=22; this.glances=0; }
  setRot(i,x,y,z){ if(i<this.bones){ this.rot[i*3]+=x; this.rot[i*3+1]+=y; this.rot[i*3+2]+=z; } }
  pose(camAz){ if(!this.bones) return; this.rot.fill(0); const by=isNaN(this.yaw)?0:this.yaw; this.dyBody=0; const t=this.t, S=(i,x,y,z)=>this.setRot(i,x,y,z), sin=Math.sin;
    const br=sin(t*2.3); S(2,0.012*br,0,0); S(3,-0.02*br,0,0); S(0,0,0,0.025*sin(t*0.37));
    for(let k=0;k<3;k++) S(8+k,0.02*sin(t*0.9-k*0.5),0.025*sin(t*0.43+k*0.7),0);
    let walkBob=0;
    if(this.gaitAmp>0.01){ const g=this.gait,a=this.gaitAmp,sg=sin(g),liftL=Math.max(0,sg)*a,liftR=Math.max(0,-sg)*a;
      S(11,-0.2*sg*a-0.12*liftL,0,0); S(12,0.32*liftL,0,0); S(13,-0.25*liftL,0,0);
      S(14,0.2*sg*a-0.12*liftR,0,0); S(15,0.32*liftR,0,0); S(16,-0.25*liftR,0,0);
      this.dyBody+=0.012*a*Math.abs(sin(2*g)); S(0,0.04*a,0,0.05*a*sg); S(8,0.04*a*sin(2*g),0,0); walkBob=0.08*a*sin(2*g); }
    if(this.hopT>=0){ const u=this.hopT; const crouch=u<0.22?smooth(u/0.22):u<0.32?1-smooth((u-0.22)/0.1):0;
      const air=(u>=0.22&&u<=0.78)?(()=>{const v=(u-0.22)/0.56;return 4*v*(1-v);})():0; const land=u>0.78?sin(Math.PI*(u-0.78)/0.22):0;
      this.dyBody+=-0.055*crouch+0.13*air-0.04*land; S(0,0.12*crouch-0.05*air+0.06*land,0,0);
      const bend=crouch+land*0.7; for(const q of [11,14]){ S(q,0.22*bend-0.1*air,0,0); S(q+1,-0.35*bend+0.25*air,0,0); S(q+2,0.15*bend-0.2*air,0,0); } S(8,0.18*air-0.08*crouch,0,0); }
    if(this.landBob>0){ const b=sin(this.landBob*Math.PI*2.2)*this.landBob; S(8,0.28*b,0,0); S(9,0.12*b,0,0); }
    if(this.startle>0){ const s=this.startle*this.startle; this.dyBody+=-0.02*s; S(4,-0.12*s,0,0); }
    let headP=0,headR=0,jaw=0,neckFwd=0; const u=this.act!=='NONE'?clamp(this.actT/this.actLen,0,1):0;
    const env=(a,b)=>smooth(Math.min(u/a,1))*smooth(Math.min((1-u)/b,1));
    if(this.act==='CAW'){ const e=env(0.15,0.15), c=Math.max(pulse(u,0.22,0.22),pulse(u,0.58,0.22));
      S(0,0.14*e+0.05*c,0,0); neckFwd=0.18*e+0.12*c; headP=-0.18*e-0.12*c; jaw=0.42*c; S(8,0.32*c,0,0); S(9,0.1*c,0,0); this.dyBody+=-0.015*c; }
    else if(this.act==='PEER'){ const e=env(0.18,0.2); neckFwd=0.22*e; headP=0.55*e; headR=0.2*e*clamp(sin(u*9)*3,-1,1); S(0,0.1*e,0,0); }
    else if(this.act==='TILT'){ const e=env(0.12,0.15); headR=(u<0.5?0.42:-0.38)*e; headP=-0.06*e; }
    else if(this.act==='SHAKE'){ const d=1-u, s=sin(u*2*Math.PI*9)*d; S(0,0,0.05*s,0.06*s); S(6,0,0.25*s,0.12*s); S(8,0.1*d,0.12*s,0); this.dyBody+=0.01*d; }
    else if(this.act==='CHIRP'){ const e=env(0.12,0.15), c=Math.max(pulse(u,0.25,0.1),pulse(u,0.48,0.1),pulse(u,0.71,0.1)); headP=-0.12*e-0.05*c; jaw=0.2*c; S(8,0.12*c,0,0); }
    else if(this.act==='BOB'){ const e=env(0.12,0.15), b=sin(u*2*Math.PI*4)*e; neckFwd=0.16*b; headP=-0.1*b; this.dyBody+=-0.01*b*b; }
    neckFwd+=walkBob;
    if(this.bass>0.02){ neckFwd+=0.1*this.bass; headP+=0.12*this.bass; }
    S(0,0,by,0); const ha=this.parrot?0.45:1; const rel=clamp(wrap(this.gY-by)*ha,-1.75*ha,1.75*ha); neckFwd*=ha; headP*=ha; headR*=ha; const gp=this.gP*ha, gr=this.gR*ha;
    S(4,neckFwd*0.5+gp*0.15,rel*0.2,0); S(5,neckFwd*0.5+gp*0.25,rel*0.3,0); S(6,gp*0.6+headP,rel*0.5,gr+headR); S(7,jaw,0,0);
    const L=new Float32Array(12);
    for(let i=0;i<this.bones;i++){ const rx=this.rot[i*3],ry=this.rot[i*3+1],rz=this.rot[i*3+2];
      const cx=Math.cos(rx),sx=sin(rx),cy=Math.cos(ry),sy=sin(ry),cz=Math.cos(rz),sz=sin(rz);
      const r0=cz*cy,r1=cz*sy*sx-sz*cx,r2=cz*sy*cx+sz*sx,r3=sz*cy,r4=sz*sy*sx+cz*cx,r5=sz*sy*cx-cz*sx,r6=-sy,r7=cy*sx,r8=cy*cx;
      const hx=this.head[i*3],hy=this.head[i*3+1],hz=this.head[i*3+2];
      L[0]=r0;L[1]=r1;L[2]=r2;L[3]=hx-(r0*hx+r1*hy+r2*hz)+(i===0?this.px:0); L[4]=r3;L[5]=r4;L[6]=r5;L[7]=hy-(r3*hx+r4*hy+r5*hz)+(i===0?this.dyBody:0);
      L[8]=r6;L[9]=r7;L[10]=r8;L[11]=hz-(r6*hx+r7*hy+r8*hz)+(i===0?this.pz:0);
      const p=this.parent[i], W=this.world[i]; if(p<0) W.set(L); else mul34(this.world[p],L,W); this.mats.set(W,i*12); }
  }
}
export function wrap(a){ return Math.atan2(Math.sin(a),Math.cos(a)); }
function clamp(x,a,b){ return Math.min(b,Math.max(a,x)); }
function smooth(x){ const c=clamp(x,0,1); return c*c*(3-2*c); }
function pulse(u,c,w){ const d=Math.abs(u-c)/w; if(d>=1) return 0; const q=1-d*d; return q*q; }
function mul34(a,b,o){ for(let r=0;r<3;r++){ const a0=a[r*4],a1=a[r*4+1],a2=a[r*4+2];
  o[r*4]=a0*b[0]+a1*b[4]+a2*b[8]; o[r*4+1]=a0*b[1]+a1*b[5]+a2*b[9]; o[r*4+2]=a0*b[2]+a1*b[6]+a2*b[10]; o[r*4+3]=a0*b[3]+a1*b[7]+a2*b[11]+a[r*4+3]; } }
