/* ============================================================================
   Mabu 2 companion firmware  (ESP32 DevKit)  -- v2, expressive motion
   - Drives the head motor board on Serial2 (TX2=GPIO17, RX2=GPIO16, 57600 8N1)
     using the reverse-engineered Catalia protocol (bit-addressed MOVE).
   - Wi-Fi + HTTP API + a built-in control page.
   - Expressivity model:
       * Each EMOTION has its own eyes+lids+neck gesture, randomized every time
         so the same emotion never looks identical twice.
       * Most of the life comes from the EYES/EYELIDS (the quiet motors); the
         neck (the loud one) is used only as an occasional accent.
       * "Aliveness" between replies = tiny eye saccades + natural blinks, and a
         talking-motion loop while Mabu speaks -- all scaled by a Movement level.
   HTTP:
       /play?anim=happy|yes|greet|curious|think|no|neutral|excited|sad|confused
                    |blink|winkL|winkR|nod|shake|tilt|lookL|lookR|lookC|eyeroll|center
       /talk?on=1|0        subtle motion while speaking (app calls on TTS start/end)
       /live?set=0|1|2     Movement level: 0 Still, 1 Calm (default), 2 Lively
       /pose?lidL=..&pan=..  raw per-motor (0-255)
       /power?on=1|0
   Wiring: ESP32 TX2->board RX, RX2->board TX, GND common. Power VIN from VUSB 5V.
   ============================================================================ */
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>    // saves the center trims on the ESP32
#include <ArduinoOTA.h>     // wireless firmware updates from the Arduino IDE (Tools > Port > "piper at ...")

// ---------- Wi-Fi: lives in secrets.h (same folder), so firmware updates never touch it ----------
#if __has_include("secrets.h")
#include "secrets.h"
#else
#error "Put secrets.h (with your Wi-Fi name and password) in the same folder as this sketch."
#endif
// ---------------------------------------------------------------------------------------------

HardwareSerial& BOARD = Serial2;
WebServer server(80);
const uint8_t HEADER = 0xFA;

// motor index -> bit  (0x40..0x01), confirmed mapping
enum { LIDL=0, LIDR, EYELR, EYEUD, NECK_NOD, NECK_PAN, NECK_TILT };
const uint8_t BIT[7]  = {0x40,0x20,0x10,0x08,0x04,0x02,0x01};
const char*  NAME[7]  = {"lidL","lidR","eyeLR","eyeUD","nod","pan","tilt"};
uint8_t cur[7];                       // last commanded byte per motor
int8_t trim[7] = {0,0,0,0,0,0,0};    // center calibration per motor (added to every command, saved in flash)
Preferences prefs;
unsigned long manualUntil = 0;        // posing from the control page: hold all automatic motion

// nominal positions (raw 0-255; eyelid 0x20=open .. 0xE0=closed)
const uint8_t EYE_OPEN=0x20, EYE_WIDE=0x10, EYE_SHUT=0xE0, EYE_HALF=0x80, MID=0x80;

int  liveLevel = 2;                   // 0 Still, 1 Calm, 2 Lively (default lively; dial back via /live)
volatile bool talking = false;
unsigned long nextTalkMove = 0;

// idle only runs during an active "session": for idleTimeout ms after the last interaction.
bool idleEnabled = true; unsigned long idleTimeout = 120000, lastActivity = 0; bool wasAwake = false;
void act(){ lastActivity = millis(); }   // call on any interaction to keep her awake

// live face-tracking: app streams /look?x=..&y=.. ; we ease the gaze motors toward it (non-blocking)
bool tracking = false; int tgt[7]; unsigned long lastEase = 0, trackUntil = 0, gazeMovedAt = 0;

// ---------- small random helpers ----------
int R(int a,int b){ if(b<=a) return a; return a + (int)random(b-a+1); }
uint8_t pert(uint8_t base,int amp){ int v=(int)base + R(-amp,amp); return (uint8_t)constrain(v,0,255); }

// ---------- protocol ----------
void frameSend(const uint8_t* p, uint16_t n){
  uint8_t pkt[48]; uint16_t k=0;
  pkt[k++]=HEADER; pkt[k++]=(n>>8)&0xFF; pkt[k++]=n&0xFF;
  for(uint16_t i=0;i<n;i++) pkt[k++]=p[i];
  uint16_t s1=0,s2=0; for(uint16_t i=0;i<k;i++){s1=(s1+pkt[i])%255;s2=(s2+s1)%255;}
  pkt[k++]=s2; pkt[k++]=s1; BOARD.write(pkt,k);
}
void powerAll(bool on){ uint8_t p[2]={0x4F,(uint8_t)(on?0x7F:0x00)}; frameSend(p,2); }
void mvRaw(uint8_t bit,uint8_t v){ int t=0; for(int i=0;i<7;i++) if(BIT[i]==bit) t=trim[i];
  uint8_t o=(uint8_t)constrain((int)v+t,0,255); uint8_t p[4]={0x01,bit,0x01,o}; frameSend(p,4); }
void drainRx(){ while(BOARD.available()) BOARD.read(); }

// smooth ramp of one motor from its current byte to target
void moveTo(int i,uint8_t target,uint8_t stepMs=12){
  int v=cur[i], step=(target>=v)?2:-2;
  while(abs(v-target)>1){ v+=step; if((step>0&&v>target)||(step<0&&v<target))v=target;
    mvRaw(BIT[i],(uint8_t)v); cur[i]=v; delay(stepMs); drainRx(); server.handleClient(); }
  mvRaw(BIT[i],target); cur[i]=target;
}
void snap(int i,uint8_t v){ mvRaw(BIT[i],v); cur[i]=v; }

// eased (ease-in-out) moves -> organic acceleration/deceleration instead of robotic constant speed
int tempoPct = 150;                  // every eased move takes this % of its written time (smoother, calmer)
unsigned long blinkGap = 6000;       // never blink more often than this (ms)
unsigned long lastBlink = 0;
int trackPct = 100;                  // face-tracking speed (%)
int blinkPct = 100;
// Range of motion. Gestures were written small; rangePct scales every head/eye move away from centre.
// SAFE = furthest each joint may go from centre (bytes), kept inside what the factory animations use:
// eyes about +/-13 deg, neck turn about +/-37 deg, nod/tilt about +/-12 deg. Lids are never scaled.
int rangePct = 130;
const int SAFE[7] = { 0, 0, 0x6C, 0x6C, 0x6C, 0x6A, 0x6C };
int widen(int i,int v){ if(i<EYELR || v==cur[i]) return v;          // lids, and "hold where you are", untouched
  long off=(long)(v-MID)*rangePct/100; off=constrain(off,(long)-SAFE[i],(long)SAFE[i]); return MID+(int)off; }
int stretch(int durMs){ return (int)((long)durMs*(200+rangePct)/300); }   // bigger moves get a little more time                  // blink speed: % of the natural blink time (lower = quicker)
void easeMove(int i,int target,int durMs){
  target=widen(i,target); if(i>=EYELR) durMs=stretch(durMs);
  int start=cur[i], d=target-start; if(!d){ delay(4); return; }
  durMs = (int)((long)durMs*tempoPct/100);
  int steps=max(8,durMs/10);
  for(int s=1;s<=steps;s++){ float e=0.5f-0.5f*cos((float)s/steps*PI);
    snap(i,(uint8_t)constrain(start+(int)(d*e),0,255)); delay(durMs/steps); drainRx(); server.handleClient();
    if(!isGaze(i)) easeTick(); }                           // keep following a face while a nod/tilt/blink plays
  snap(i,(uint8_t)constrain(target,0,255));
}
void easeMulti(const int* ids,const int* targIn,int n,int durMs){   // several motors move together
  int targ[7]; bool body=false; for(int k=0;k<n;k++){ targ[k]=widen(ids[k],targIn[k]); if(ids[k]>=EYELR) body=true; }
  if(body) durMs=stretch(durMs);
  int start[7]; bool gz=false; for(int k=0;k<n;k++){ start[k]=cur[ids[k]]; if(isGaze(ids[k])) gz=true; }
  durMs = (int)((long)durMs*tempoPct/100);
  int steps=max(8,durMs/10);
  for(int s=1;s<=steps;s++){ float e=0.5f-0.5f*cos((float)s/steps*PI);
    for(int k=0;k<n;k++){ if(k) delay(2);                  // a breath between packets: back-to-back frames made the board drop one (one-eyed blinks)
      snap(ids[k],(uint8_t)constrain(start[k]+(int)((targ[k]-start[k])*e),0,255)); }
    delay(max(0,durMs/steps-2*(n-1))); drainRx(); server.handleClient();   // (the packet breaths come out of the step time)
    if(!gz) easeTick(); }
  for(int k=0;k<n;k++){ if(k) delay(2); snap(ids[k],(uint8_t)constrain(targ[k],0,255)); }
  delay(15); for(int k=0;k<n;k++){ if(k) delay(2); snap(ids[k],(uint8_t)constrain(targ[k],0,255)); }   // say the final position twice, so a dropped frame can't leave a lid behind
}
void gazeTo(int lr,int ud,int pan,int durMs){ int ids[3]={EYELR,EYEUD,NECK_PAN}; int tg[3]={lr,ud,pan}; easeMulti(ids,tg,3,durMs); }
// Eyes lead, head follows (how people turn): the eyes dart toward the new direction first -- a little past where they'll
// end up -- then the neck turns while the eyes settle back, so the gaze stays on target the whole way.
void leadGaze(int lr,int ud,int pan,int durMs){
  int dpan=widen(NECK_PAN,pan)-cur[NECK_PAN];                           // how far the head will actually turn
  if(abs(dpan)<6){ gazeTo(lr,ud,pan,durMs); return; }                 // barely any head turn: move together
  int lead=constrain(lr-dpan*45/100, MID-(int)SAFE[EYELR], MID+(int)SAFE[EYELR]);   // eyes go ahead in the turn direction
  int e[2]={EYELR,EYEUD}; int et[2]={lead,ud};
  easeMulti(e,et,2,max(90,durMs*35/100));                                // quick eye shift
  delay(R(60,140));                                                      // a beat, then the head comes along
  int ids[3]={EYELR,EYEUD,NECK_PAN}; int tg[3]={lr,ud,pan};
  easeMulti(ids,tg,3,durMs+durMs/3);                                     // head turns, eyes settle
}
// neck turn with the eyes leading it (for turns that had no gaze target of their own)
void leadTurn(int pan,int durMs){ int lr=constrain(MID-(pan-MID)*7/10, MID-(int)SAFE[EYELR], MID+(int)SAFE[EYELR]);
  leadGaze(lr,cur[EYEUD],pan,durMs); }

// ---------- primitives (eased, lifelike) ----------
void centerAll(){ int ids[7]={LIDL,LIDR,EYELR,EYEUD,NECK_NOD,NECK_PAN,NECK_TILT};
  int tg[7]={EYE_OPEN,EYE_OPEN,MID,MID,MID,MID,MID}; easeMulti(ids,tg,7,400); }
void lidsEase(uint8_t v,int durMs){ int ids[2]={LIDL,LIDR}; int tg[2]={v,v}; easeMulti(ids,tg,2,durMs); }
bool blinkOk(){ if(lastBlink && millis()-lastBlink < blinkGap) return false; lastBlink=millis(); return true; }   // rate limit
void blinkNow(){ lastBlink=millis();                       // unconditional (manual /play?anim=blink)
  int keep=tempoPct; tempoPct=blinkPct;                      // blinks ignore the smoothness setting: a slow blink looks drowsy, not smooth
  lidsEase(EYE_SHUT,R(90,130)); delay(R(40,80)); lidsEase(EYE_OPEN,R(120,170));
  tempoPct=keep; }
void blink(){ if(blinkOk()) blinkNow(); }                                                                            // softened; skipped if she blinked recently
void slowBlink(){ if(!blinkOk()) return; lidsEase(EYE_SHUT,R(190,250)); delay(R(130,230)); lidsEase(EYE_OPEN,R(210,290)); } // sleepy
void doubleBlink(){ blink(); }                                                                                       // double blinks read as twitchy -> single
// one-eye close: only for a manual /play?anim=winkL|winkR now (no emotion uses it) -- at blink speed, with a held beat so it reads as a wink
void wink(bool left){ int lid=left?LIDL:LIDR; int keep=tempoPct; tempoPct=blinkPct;
  easeMove(lid,EYE_SHUT,120); delay(R(220,320)); easeMove(lid,EYE_OPEN,170); tempoPct=keep; lastBlink=millis(); }
void eyesCenter(){ int ids[2]={EYELR,EYEUD}; int tg[2]={MID,MID}; easeMulti(ids,tg,2,R(160,240)); }
void gazeShift(int amp){ int ids[2]={EYELR,EYEUD}; int tg[2]={pert(MID,amp),pert(MID,amp/2)}; easeMulti(ids,tg,2,R(120,190)); }

// neck accents (used freely now -- all servos are similar noise, so motion reads as life)
void nod(int times){ for(int k=0;k<times;k++){ easeMove(NECK_NOD,pert(0x9E,0x08),R(150,210)); easeMove(NECK_NOD,pert(0x60,0x08),R(150,210)); } easeMove(NECK_NOD,MID,170); }
void shake(int times){ for(int k=0;k<times;k++){ easeMove(NECK_PAN,pert(0xA2,0x08),R(140,190)); easeMove(NECK_PAN,pert(0x5E,0x08),R(140,190)); } easeMove(NECK_PAN,MID,160); }
void tilt(bool pos){ easeMove(NECK_TILT, pos?pert(0xA4,0x06):pert(0x5C,0x06), R(220,320)); }
void tiltHome(){ easeMove(NECK_TILT,MID,R(240,340)); }
void eyeRoll(){ easeMove(EYELR,0xB0,120); easeMove(EYEUD,0xB0,120); easeMove(EYELR,0x50,120); easeMove(EYEUD,0x50,120); easeMove(EYELR,0xB0,120); eyesCenter(); }
void lookLeft(){  leadGaze(0xAB,MID,0x60,R(300,420)); }
void lookRight(){ leadGaze(0x55,MID,0xA0,R(300,420)); }
void lookCenter(){ leadGaze(MID,MID,MID,R(260,360)); }
void sleepPose(){                                    // drift off to sleep: settle, eyes grow heavy, slowly close
  int ids[5]={EYELR,EYEUD,NECK_NOD,NECK_PAN,NECK_TILT}; int tg[5]={MID,MID,MID,MID,MID};
  easeMulti(ids,tg,5,500);                            // center the head
  lidsEase(EYE_HALF,700); delay(250);                // eyelids grow heavy
  if(random(2)){ lidsEase(EYE_OPEN,300); delay(150); lidsEase(EYE_HALF,400); }  // a last sleepy flutter
  lidsEase(EYE_SHUT,1100);                            // slowly close
  easeMove(NECK_NOD,MID+0x08,700);                    // head gently nods down to rest
}
void wakePose(){                                     // wake up: stir, crack the eyes, stretch, look around
  easeMove(NECK_NOD,MID,500);                         // lift the head
  lidsEase(EYE_HALF,800); delay(300);                // eyes crack open
  lidsEase(EYE_SHUT,250); delay(150); lidsEase(EYE_HALF,400);  // a sleepy flutter
  lidsEase(EYE_OPEN,700);                             // fully open
  tilt(random(2)); delay(220); tiltHome();            // little stretch
  gazeShift(0x14); delay(300); eyesCenter(); blink(); // glance around and settle
}

// ---------- idle behaviors (presence between replies) ----------
void idleGlance(){ gazeShift(R(0x14,0x24)); delay(R(400,900)); if(random(100)<45) blink(); eyesCenter(); }
void lookAround(){ int n=R(2,3); for(int i=0;i<n;i++){ int lr=pert(MID,R(0x16,0x2A)); int pan=constrain(MID-((lr-MID)*0x18)/0x2B,0,255);
    leadGaze(lr,pert(MID,R(0x08,0x12)),pan,R(240,360)); delay(R(300,650)); if(random(100)<35) blink(); }
  leadGaze(MID,MID,MID,R(260,360)); }
void headCock(){ bool s=random(2); tilt(s); gazeShift(0x12); delay(R(500,900)); eyesCenter(); tiltHome(); }
void weightShift(){ int d=random(2)?0x0C:-0x0C; leadTurn(constrain(MID+d,0,255),R(500,700)); delay(R(300,600)); leadTurn(MID,R(500,700)); }
void noticeSomething(){ bool s=random(2); int lr=s?pert(0x5C,0x08):pert(0xA4,0x08);
  leadGaze(lr,pert(MID-0x08,0x06),constrain(MID-((lr-MID)*0x12)/0x2B,0,255),R(120,180));   // eyes snap toward it, head follows
  if(random(100)<60) blink(); delay(R(500,900)); leadGaze(MID,MID,MID,R(300,420)); }

// ---------- EMOTION gestures (layered, eased, varied) ----------
void emHappy(){ gazeTo(MID,MID-0x10,cur[NECK_PAN],180); lidsEase(EYE_WIDE,120);
  int v=R(0,2); if(v==0) nod(1); else if(v==1) nod(2); else { nod(1); gazeShift(0x10); }
  if(random(100)<40) blink(); lidsEase(EYE_OPEN,140); eyesCenter(); }
void emExcited(){ lidsEase(EYE_WIDE,110); gazeTo(MID,MID-0x16,MID,140);
  nod(1); easeMove(NECK_PAN,pert(MID,0x10),120); easeMove(NECK_PAN,pert(MID,0x10),120); easeMove(NECK_PAN,MID,120);
  nod(1); gazeShift(0x16); lidsEase(EYE_OPEN,130); eyesCenter(); }
void emYes(){ gazeTo(MID,MID-0x06,cur[NECK_PAN],140); nod(R(1,2)); eyesCenter(); }
void emGreet(){ lidsEase(EYE_WIDE,140); gazeTo(MID,MID-0x08,MID,220);
  nod(1); lidsEase(EYE_OPEN,160); eyesCenter(); }
void emCurious(){ bool s=random(2); tilt(s); int lr=s?0x62:0x9E;
  gazeTo(lr,MID-0x0E,constrain(MID-((lr-MID)*0x14)/0x2B,0,255),R(260,360));
  easeMove(NECK_NOD,MID-0x0A,R(220,320));                               // slight lean-in
  delay(R(350,650)); blink(); easeMove(NECK_NOD,MID,260); eyesCenter(); tiltHome(); }
void emThink(){ int lr=random(2)?0x64:0x9C; gazeTo(lr,MID-0x10,cur[NECK_PAN],R(260,360));
  lidsEase(EYE_HALF,180); delay(R(300,500)); gazeShift(0x0A); delay(R(300,500));   // eyes drift, pondering
  lidsEase(EYE_OPEN,200); eyesCenter(); }
void emNo(){ gazeTo(MID,MID+0x08,cur[NECK_PAN],160); easeMove(NECK_NOD,MID+0x08,200);  // lean back, glance down
  shake(R(1,2)); easeMove(NECK_NOD,MID,200); eyesCenter(); }
void emSad(){ lidsEase(EYE_HALF,240); gazeTo(MID,MID+0x12,MID,R(300,420));
  easeMove(NECK_NOD,0x66,R(400,600)); delay(R(500,800));                // head sinks
  if(random(2)) shake(1); easeMove(NECK_NOD,MID,R(500,700)); lidsEase(EYE_OPEN,240); eyesCenter(); }
void emConfused(){ tilt(random(2)); gazeShift(0x14); delay(R(180,300)); gazeShift(0x14);
  slowBlink(); tilt(random(2)); eyesCenter(); tiltHome(); }
void emWink(){ bool left=random(2);                                    // cheeky: cock the head, sidelong look, wink, little nod
  tilt(left); int lr=left?0x70:0x90;
  gazeTo(lr,MID-0x06,constrain(MID+(left?-0x0A:0x0A),0,255),R(220,300));
  delay(R(150,250)); slowBlink(); delay(R(120,200));                     // a knowing blink with both eyes (a one-eye wink read as a glitch)
  easeMove(NECK_NOD,MID+0x0A,150); easeMove(NECK_NOD,MID,180);            // tiny knowing nod
  eyesCenter(); tiltHome(); easeMove(NECK_PAN,MID,220); }
void emNeutral(){ int r=random(100); if(r<40) blink(); else if(r<75) idleGlance(); else headCock(); }

// ---------- live gaze (face tracking) ----------
// x,y in -100..100, robot's perspective (+x = face toward robot's LEFT, +y = face lower).
void setGaze(int x,int y){
  x=constrain(x,-100,100); y=constrain(y,-100,100);
  // eyes lead, the neck follows and does most of the turning; up/down uses eyes plus a little nod
  long r=rangePct; int raw[4];
  raw[0]= MID + constrain((long)x*0x28*r/10000, -(long)SAFE[EYELR],   (long)SAFE[EYELR]);
  raw[1]= MID + constrain((long)y*0x26*r/10000, -(long)SAFE[EYEUD],   (long)SAFE[EYEUD]);
  raw[2]= MID - constrain((long)x*0x38*r/10000, -(long)SAFE[NECK_PAN],(long)SAFE[NECK_PAN]);
  raw[3]= MID + constrain((long)y*0x2A*r/10000, -(long)SAFE[NECK_NOD],(long)SAFE[NECK_NOD]);   // more head nod up/down
  const int ids[4]={EYELR,EYEUD,NECK_PAN,NECK_NOD};
  // only a real jump (someone moved, not camera jitter) makes the eyes go first and the neck wait a moment
  bool jump = !tracking || abs(raw[0]-tgt[EYELR])>22 || abs(raw[1]-tgt[EYEUD])>22;
  if(jump && tracking) gazeMovedAt=millis();
  for(int k=0;k<4;k++){
    if(!tracking || jump) tgt[ids[k]]=raw[k];                        // new place to look: go there
    else tgt[ids[k]]=(tgt[ids[k]]*2+raw[k])/3;                       // small changes are smoothed (removes detector jitter)
  }
  tracking=true; trackUntil=millis()+4000;               // release if no fresh target for 4s
}
void easeTick(){
  if(!tracking) return;
  if(millis()-lastEase < 20) return; lastEase=millis();
  // each joint closes a share of its remaining error per tick (fast when far, soft landing)
  const int g[4]={EYELR,EYEUD,NECK_PAN,NECK_NOD}; const int gain[4]={30,30,14,12}; const int cap[4]={14,14,8,7};
  const int dead[4]={3,3,4,4};                            // deadband: ignore tiny corrections (they read as twitching)
  // after a jump the neck eases in: still for ~120 ms while the eyes move, then ramps up to full speed over ~250 ms
  long t=(long)(millis()-gazeMovedAt); int neckPct = (int)constrain((t-120)*100/250, 0L, 100L);
  for(int k=0;k<4;k++){ int i=g[k], d=tgt[i]-cur[i];
    if(abs(d)<dead[k]) continue;
    long gk = (long)gain[k]*trackPct/100; if(k>=2) gk = gk*neckPct/100;
    if(gk<=0) continue;
    int s=(int)((long)d*gk/100); int c=max(1,cap[k]*trackPct/100);
    if(s==0) s=(d>0)?1:-1; s=constrain(s,-c,c);
    snap(i,(uint8_t)constrain(cur[i]+s,0,255)); }
  if(millis()>trackUntil) tracking=false;                // auto-release to idle
}
bool isGaze(int i){ return i==EYELR||i==EYEUD||i==NECK_PAN||i==NECK_NOD; }

// ---------- dispatch ----------
bool asleep=false;                       // napping: eyes shut, no idle motion, no tracking, until "wake" (or any other gesture)
void playAnim(const String& a){
  if(asleep && a!="wake" && a!="sleep") return;      // asleep: a stray gesture can't open her eyes; only "wake" does
  if(a!="sleep") asleep=false;
  if(a=="wake"){ powerAll(true); delay(150); }   // make sure the motor board is energized before the wake-up moves
  if(a=="happy") emHappy();
  else if(a=="yes") emYes();
  else if(a=="greet") emGreet();
  else if(a=="curious") emCurious();
  else if(a=="think") emThink();
  else if(a=="no") emNo();
  else if(a=="excited") emExcited();
  else if(a=="sad") emSad();
  else if(a=="confused") emConfused();
  else if(a=="neutral") emNeutral();
  // raw/debug names still available:
  else if(a=="blink") blinkNow();
  else if(a=="wink") emWink();
  else if(a=="winkL") wink(true);
  else if(a=="winkR") wink(false);
  else if(a=="nod") nod(2);
  else if(a=="shake") shake(2);
  else if(a=="tilt"){ tilt(true); delay(400); tiltHome(); }
  else if(a=="lookL") lookLeft();
  else if(a=="lookR") lookRight();
  else if(a=="lookC") lookCenter();
  else if(a=="eyeroll") eyeRoll();
  else if(a=="center") centerAll();
  else if(a=="sleep"){ tracking=false; sleepPose(); asleep=true; }   // gradual drift-off (wind-down or a nap)
  else if(a=="wake") wakePose();         // gradual wake-up
}

// ---------- web ----------
const char* PAGE = R"rawliteral(<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>
<style>body{font-family:sans-serif;background:#111;color:#eee;text-align:center;max-width:640px;margin:auto;padding:8px}
button{font-size:1em;margin:5px;padding:10px 14px;border:0;border-radius:10px;background:#2a6;color:#fff}
.e{background:#36c}.w{background:#844}h3{margin:22px 0 6px}
.r{display:flex;align-items:center;gap:10px;margin:8px 0}.r label{width:70px;text-align:right}.r input{flex:1}.r span{width:44px;text-align:left}
p{opacity:.7;font-size:.9em;margin:4px}</style>
<h2>Piper control</h2><div id=b></div>
<h3>Servos</h3><p>Moving a slider holds her still for 30 s so you can pose her.</p><div id=s></div>
<button onclick="fetch('/play?anim=center').then(load)">Center all</button><button class=w onclick="fetch('/pose?release=1')">Release</button>
<h3>Center trim</h3><p>Press Center all, then nudge each until she looks straight ahead. Saved on the ESP32 when you let go.</p><div id=t></div>
<div id=saved style='position:fixed;bottom:16px;left:50%;transform:translateX(-50%);background:#2a6;color:#fff;padding:8px 16px;border-radius:12px;opacity:0;transition:opacity .4s'></div>
<button class=w onclick="if(confirm('Reset all trims to 0?'))fetch('/trim?reset=1').then(function(){saved('All trims reset');load();})">Reset trims</button>
<h3>System</h3><button class=w onclick="if(confirm('Restart the ESP32?')){fetch('/reboot');document.body.insertAdjacentHTML('beforeend','<p>Restarting... reload in ~15 s</p>');}">Restart ESP32</button>
<script>
var E=['happy','yes','greet','curious','think','no','excited','sad','confused','neutral'];
var A=['blink','wink','nod','shake','tilt','lookL','lookR','lookC','eyeroll','center','sleep','wake'];
var N=['lidL','lidR','eyeLR','eyeUD','nod','pan','tilt'];
var L=['Lid L','Lid R','Eyes L/R','Eyes U/D','Nod','Pan','Tilt'];
var h='';E.forEach(function(a){h+="<button class=e onclick=\"fetch('/play?anim="+a+"').then(load)\">"+a+"</button>";});
h+='<br>';A.forEach(function(a){h+="<button onclick=\"fetch('/play?anim="+a+"').then(load)\">"+a+"</button>";});
document.getElementById('b').innerHTML=h;
var s='',t='';N.forEach(function(n,i){
 s+="<div class=r><label>"+L[i]+"</label><input type=range min=0 max=255 id=s"+i+" oninput=pose("+i+",this.value)><span id=sv"+i+"></span></div>";
 t+="<div class=r><label>"+L[i]+"</label><input type=range min=-80 max=80 id=t"+i+" oninput=trim("+i+",this.value) onchange=saveTrim("+i+",this.value)><span id=tv"+i+"></span></div>";});
document.getElementById('s').innerHTML=s;document.getElementById('t').innerHTML=t;
var last={},tm={};
function send(k,u){var now=Date.now();clearTimeout(tm[k]);if(!last[k]||now-last[k]>60){last[k]=now;fetch(u);}else tm[k]=setTimeout(function(){last[k]=Date.now();fetch(u);},70);}
function pose(i,v){document.getElementById('sv'+i).textContent=v;send('p'+i,'/pose?'+N[i]+'='+v);}
function trim(i,v){document.getElementById('tv'+i).textContent=(v>0?'+':'')+v;send('t'+i,'/trim?j='+i+'&v='+v);}
function saveTrim(i,v){clearTimeout(tm['t'+i]);fetch('/trim?j='+i+'&v='+v).then(function(r){if(r.ok)saved(L[i]+' trim saved ('+(v>0?'+':'')+v+')');}).catch(function(){saved('Not saved - is she online?');});}
var sv=null;function saved(m){var e=document.getElementById('saved');e.textContent=m;e.style.opacity=1;clearTimeout(sv);sv=setTimeout(function(){e.style.opacity=0;},1800);}
function load(){setTimeout(function(){fetch('/state').then(function(r){return r.json();}).then(function(d){
 for(var i=0;i<7;i++){document.getElementById('s'+i).value=d.cur[i];document.getElementById('sv'+i).textContent=d.cur[i];
  document.getElementById('t'+i).value=d.trim[i];document.getElementById('tv'+i).textContent=(d.trim[i]>0?'+':'')+d.trim[i];}});},400);}
load();
</script>)rawliteral";

void handleRoot(){ server.send(200,"text/html",PAGE); }
// /reboot  restart the ESP32 (same as pressing its EN button)
void handleReboot(){ server.send(200,"text/plain","restarting"); delay(300); ESP.restart(); }
// /state -> {"cur":[...],"trim":[...]}  for the control page sliders
void handleState(){ String j="{\"cur\":["; for(int i=0;i<7;i++){ j+=String(cur[i]); if(i<6) j+=","; }
  j+="],\"trim\":["; for(int i=0;i<7;i++){ j+=String(trim[i]); if(i<6) j+=","; } j+="]}";
  server.send(200,"application/json",j); }
// /trim?j=<0-6>&v=<-80..80>  set one motor's center trim (saved);  /trim?reset=1  all back to 0
void handleTrim(){
  if(server.hasArg("reset")){ for(int i=0;i<7;i++) trim[i]=0; }
  else if(server.hasArg("j")){ int i=server.arg("j").toInt(); if(i>=0&&i<7) trim[i]=(int8_t)constrain(server.arg("v").toInt(),-80,80); }
  prefs.putBytes("trim",trim,7);
  manualUntil=millis()+30000UL; tracking=false;
  for(int i=0;i<7;i++) snap(i,cur[i]);                 // re-send so the change shows right away
  server.send(200,"text/plain","trim saved"); }
void handlePlay(){ act(); String a=server.arg("anim"); playAnim(a); server.send(200,"text/plain","ok "+a); }
void handleTalk(){ if(asleep){ talking=false; server.send(200,"text/plain","asleep"); return; }
                   act(); talking = server.arg("on")!="0"; if(!talking){ eyesCenter(); } nextTalkMove=0;
                   server.send(200,"text/plain",talking?"talk on":"talk off"); }
// /tune?tempo=150&blink=6000&blinkspeed=100 -> tempo: % stretch applied to every eased move (100 = original speed, higher = slower/smoother)
//                              blink: minimum ms between blinks
void handleTune(){ if(server.hasArg("tempo")) tempoPct = constrain(server.arg("tempo").toInt(),80,300);
                   if(server.hasArg("range")) rangePct = constrain(server.arg("range").toInt(),60,250);
                   if(server.hasArg("track")) trackPct = constrain(server.arg("track").toInt(),30,300);
                   if(server.hasArg("blinkspeed")) blinkPct = constrain(server.arg("blinkspeed").toInt(),50,250);
                   if(server.hasArg("blink")) blinkGap = (unsigned long)constrain(server.arg("blink").toInt(),0,60000);
                   server.send(200,"text/plain","tempo "+String(tempoPct)+" blink "+String(blinkGap)+" range "+String(rangePct)); }
void handleLive(){ liveLevel = constrain(server.arg("set").toInt(),0,2); server.send(200,"text/plain","live "+String(liveLevel)); }
// /hold?on=1 : freeze all motion while the tablet is listening (servo noise drowns out speech); on=0 releases.
// Safety: a hold lasts at most 20 s even if the release never arrives.
bool holdAll=false; unsigned long holdUntil=0;
void handleHold(){ holdAll = server.arg("on")!="0"; holdUntil = millis()+20000UL;
  if(holdAll){ tracking=false; talking=false; for(int i=0;i<7;i++) tgt[i]=cur[i]; }
  server.send(200,"text/plain",holdAll?"hold":"free"); }
void handleLook(){ if(holdAll||asleep) { server.send(200,"text/plain","held"); return; } setGaze(server.arg("x").toInt(), server.arg("y").toInt()); server.send(200,"text/plain","look"); }
void handlePose(){ act(); if(server.hasArg("release")){ manualUntil=0; server.send(200,"text/plain","released"); return; }
  manualUntil=millis()+30000UL; tracking=false; talking=false;
  for(int i=0;i<7;i++){ if(server.hasArg(NAME[i])){ int v=constrain(server.arg(NAME[i]).toInt(),0,255); snap(i,(uint8_t)v);} }
                   server.send(200,"text/plain","posed"); }
void handlePower(){ bool on=server.arg("on")!="0"; powerAll(on); server.send(200,"text/plain",on?"on":"off"); }
void handleIdle(){ if(server.hasArg("on")) idleEnabled = server.arg("on")!="0";
                   if(server.hasArg("timeout")) idleTimeout = (unsigned long)max(0L,server.arg("timeout").toInt())*1000UL;
                   if(server.hasArg("wake")) act();                 // app can poke "still in a session"
                   if(server.hasArg("up")) asleep=false;             // app is awake: never stay stuck in the nap state
                   server.send(200,"text/plain","idle "+String(idleEnabled)+" to="+String(idleTimeout)); }

// ---------- idle + talking liveliness ----------
unsigned long nextIdle=0;
void scheduleIdle(){
  unsigned long gap = (liveLevel==2) ? R(2500,7000)
                    : (liveLevel==1) ? R(5000,12000)
                                     : R(20000,45000);     // Still = rare
  nextIdle = millis() + gap;
}

void setup(){
  Serial.begin(115200); delay(500);
  BOARD.begin(57600,SERIAL_8N1,16,17); delay(300);
  for(int i=0;i<7;i++) cur[i]=MID;
  prefs.begin("piper",false);                       // load the saved center trims
  if(prefs.getBytesLength("trim")==7) prefs.getBytes("trim",trim,7);
  Serial.print("trims:"); for(int i=0;i<7;i++){ Serial.print(' '); Serial.print(trim[i]); } Serial.println();
  Serial.print("WiFi connecting"); WiFi.mode(WIFI_STA); WiFi.setHostname("piper"); WiFi.setAutoReconnect(true); WiFi.begin(WIFI_SSID,WIFI_PASS);
  for(int t=0;t<40 && WiFi.status()!=WL_CONNECTED;t++){ delay(300); Serial.print("."); }
  Serial.println();
  if(WiFi.status()==WL_CONNECTED){ Serial.print("IP: "); Serial.println(WiFi.localIP()); }
  else Serial.println("WiFi not up yet - will keep retrying (and restart if it never connects)");
  server.on("/",handleRoot); server.on("/play",handlePlay); server.on("/talk",handleTalk);
  server.on("/live",handleLive); server.on("/look",handleLook); server.on("/pose",handlePose);
  server.on("/power",handlePower); server.on("/idle",handleIdle); server.on("/tune",handleTune); server.on("/hold",handleHold); server.on("/state",handleState); server.on("/trim",handleTrim); server.on("/reboot",handleReboot);
  server.begin();
  // ---- wireless updates: Arduino IDE > Tools > Port > network port "piper" ----
  // Optional password: add  #define OTA_PASSWORD "something"  to secrets.h (the IDE asks for it on upload).
  ArduinoOTA.setHostname("piper");
#ifdef OTA_PASSWORD
  ArduinoOTA.setPassword(OTA_PASSWORD);
#endif
  ArduinoOTA.onStart([](){ holdAll=true; holdUntil=millis()+600000UL; Serial.println("OTA update starting - holding still"); });
  ArduinoOTA.onEnd([](){ Serial.println("OTA done - restarting"); });
  ArduinoOTA.onError([](ota_error_t e){ holdAll=false; Serial.printf("OTA error %u\n", e); });
  ArduinoOTA.begin();
  powerAll(true); delay(400); centerAll();
  for(int i=0;i<7;i++) tgt[i]=MID;
  randomSeed(micros()); scheduleIdle();
}

unsigned long wifiLostAt = 0, wifiRetryAt = 0; bool bootRecheck = false, everOnline = false;
// Self-healing: keep Wi-Fi up, restart if it can't come back, and repeat motor start-up once after boot
void health(){
  if(WiFi.status()==WL_CONNECTED){ wifiLostAt=0; everOnline=true; }
  else {
    if(!wifiLostAt) wifiLostAt=millis();
    if(millis()>wifiRetryAt){ wifiRetryAt=millis()+10000UL; WiFi.reconnect(); Serial.println("WiFi down - reconnecting"); }
    // a bad start (never got online) is fixed by a restart; a router outage isn't, so then just keep retrying
    if(!everOnline && millis()-wifiLostAt > 60000UL){ Serial.println("WiFi never came up - restarting"); delay(200); ESP.restart(); }
  }
  if(!bootRecheck && millis()>5000UL){ bootRecheck=true; powerAll(true); delay(200); for(int i=0;i<7;i++) snap(i,cur[i]); }   // motor board may boot slower than the ESP32
}
void loop(){
  ArduinoOTA.handle();
  server.handleClient();
  health();
  if(holdAll){ if(millis()>holdUntil) holdAll=false; else { delay(2); return; } }   // listening: stay perfectly still
  if(asleep){ delay(2); return; }                       // napping: eyes stay shut, nothing moves
  if(millis()<manualUntil){ delay(2); return; }         // being posed from the control page
  easeTick();                                           // glide gaze toward the tracked face

  bool awake = idleEnabled && lastActivity && (millis()-lastActivity < idleTimeout);

  // lifelike motion while speaking -- nods on emphasis, gaze shifts, brow flickers
  if(talking && millis()>nextTalkMove){
    int r=random(100);
    if(r<40 && !tracking){ int ids[2]={EYELR,EYEUD}; int tg[2]={pert(MID,0x16),pert(MID,0x0C)}; easeMulti(ids,tg,2,150); } // glance
    else if(r<74){ easeMove(NECK_NOD,pert(MID,0x10),180); easeMove(NECK_NOD,MID,200); }   // emphasis nod
    else if(r<94 && !tracking){ leadTurn(pert(MID,0x0E),220); }                           // slight turn, eyes first
    else { lidsEase(EYE_WIDE,180); lidsEase(EYE_OPEN,220); }                              // occasional brow lift (rare: lids are the loud, fast motors)
    nextTalkMove = millis() + R(500,1100);
  }

  // idle "presence" -- only during a session (awake), never when nobody's engaging
  if(awake && !talking && !tracking && millis()>nextIdle){
    int r=random(100);
    if(liveLevel==0){ if(r<55) blink(); else idleGlance(); }
    else if(liveLevel==1){
      if(r<25) blink(); else if(r<62) idleGlance();
      else if(r<84) headCock(); else lookAround();
    } else {                                              // lively
      if(r<14) blink(); else if(r<20) slowBlink();
      else if(r<50) idleGlance(); else if(r<68) lookAround();
      else if(r<85) headCock(); else if(r<93) weightShift(); else noticeSomething();
    }
    scheduleIdle();
  }

  // when a session times out, settle to a calm rest pose once, then hold still
  if(wasAwake && !awake && !talking && !tracking){ centerAll(); }
  wasAwake = awake;
}
