// Mabu 2 motor driver — v2 (CORRECTED real-time move format).
// ESP32 DevKit. Motor board on Serial2: TX2=GPIO17, RX2=GPIO16, 57600 8N1.
//   ESP32 TX2(GPIO17) -> motor board RX ; ESP32 RX2(GPIO16) -> motor board TX ; common GND.
// Real-time move is PER MOTOR: CMD_MOVE(0x01), fields = [motorID, 0x01, setpointByte].
// Open Serial Monitor @115200.

#include <Arduino.h>
HardwareSerial& BOARD = Serial2;
const uint8_t HEADER = 0xFA;

struct Motor { const char* name; uint8_t idx; float lo, hi; };
Motor M[7] = {
  {"EYELID_L",0, 10,-72},{"EYELID_R",1, 10,-72},{"EYES_LR",2, 15,-15},
  {"EYES_UD", 3,-15, 15},{"NECK_EL", 4, 14,-14},{"NECK_ROT",5,-45, 45},{"NECK_TILT",6,14,-14}
};
uint8_t angleToByte(int i,float a){ long b=lround(255.0*(a-M[i].lo)/(M[i].hi-M[i].lo)); return (uint8_t)constrain(b,0,255);}

void printHex(const char* tag,const uint8_t* p,uint16_t n){
  Serial.print(tag);Serial.print(" ");
  for(uint16_t i=0;i<n;i++){if(p[i]<16)Serial.print('0');Serial.print(p[i],HEX);Serial.print(' ');}
  Serial.println();
}
void sendFrame(const uint8_t* payload,uint16_t n,const char* tag){
  uint8_t pkt[32];uint16_t k=0;
  pkt[k++]=HEADER;pkt[k++]=(n>>8)&0xFF;pkt[k++]=n&0xFF;
  for(uint16_t i=0;i<n;i++)pkt[k++]=payload[i];
  uint16_t s1=0,s2=0;for(uint16_t i=0;i<k;i++){s1=(s1+pkt[i])%255;s2=(s2+s1)%255;}
  pkt[k++]=s2;pkt[k++]=s1;
  BOARD.write(pkt,k); printHex(tag,pkt,k);
}
// ---- commands ----
void powerAll(bool on){ uint8_t p[2]={0x4F,(uint8_t)(on?0x7F:0x00)}; sendFrame(p,2,on?"POWER_ON":"POWER_OFF"); }
void calibrateAll(){ uint8_t p[2]={0x43,0x7F}; sendFrame(p,2,"CALIBRATE"); }
void moveMotorByte(uint8_t idx,uint8_t b){ uint8_t p[4]={0x01,idx,0x01,b}; char t[20]; sprintf(t,"MV m%d=%02X",idx,b); sendFrame(p,4,t); }
void moveMotorAngle(int idx,float a){ moveMotorByte(M[idx].idx, angleToByte(idx,a)); }

// ---- decode replies to plain English ----
const char* errName(uint8_t c){ switch(c){
  case 97:return"center V too low";case 98:return"center V too high";case 99:return"not centered";
  case 100:return"wrong direction";case 105:return"command does not exist";case 108:return"range too large";
  case 109:return"motor didn't move / no pot signal";case 110:return"didn't reach setpoint";
  case 111:return"MOTOR POWERED OFF";case 112:return"pot floating";case 115:return"range too small";
  default:return"?";}}
uint8_t rbuf[32]; int rlen=0;
void drainReplies(){
  while(BOARD.available()){
    uint8_t b=BOARD.read();
    if(rlen==0 && b!=HEADER){ Serial.print("  <-stray ");Serial.println(b,HEX); continue; }
    rbuf[rlen++]=b;
    if(rlen>=3){ int plen=rbuf[2]; int total=3+plen+2;
      if(rlen>=total){ 
        Serial.print("  <- "); for(int i=0;i<total;i++){if(rbuf[i]<16)Serial.print('0');Serial.print(rbuf[i],HEX);Serial.print(' ');}
        if(rbuf[3]==0x02) { Serial.print(" ERROR "); Serial.print(rbuf[4]); Serial.print(" = "); Serial.print(errName(rbuf[4])); if(plen>=3){Serial.print(" (byte3="); Serial.print(rbuf[5]); Serial.print(")");}}
        Serial.println(); rlen=0;
      }
    }
    if(rlen>=sizeof(rbuf)) rlen=0;
  }
}

void setup(){
  Serial.begin(115200); delay(800);
  Serial.println("\n=== Mabu motor test v2 (per-motor move) ===");
  BOARD.begin(57600,SERIAL_8N1,16,17); delay(300);
  Serial.println("-> POWER ON all"); powerAll(true);
  for(int i=0;i<10;i++){drainReplies();delay(100);}
  Serial.println("-> move NECK_ROT to centre"); moveMotorAngle(5,0);
  for(int i=0;i<10;i++){drainReplies();delay(100);}
}

void loop(){
  // gentle neck rotation sweep, per-motor moves
  Serial.println("-- neck sweep --");
  for(float r=-20;r<=20;r+=2){ moveMotorAngle(5,r); delay(60); drainReplies(); }
  for(float r=20;r>=-20;r-=2){ moveMotorAngle(5,r); delay(60); drainReplies(); }
  moveMotorAngle(5,0); delay(500);
  // blink both eyelids
  Serial.println("-- blink --");
  for(float e=-31;e>=-72;e-=6){ moveMotorAngle(0,e); moveMotorAngle(1,e); delay(50); drainReplies(); }
  for(float e=-72;e<=-31;e+=6){ moveMotorAngle(0,e); moveMotorAngle(1,e); delay(50); drainReplies(); }
  delay(1500);
}
