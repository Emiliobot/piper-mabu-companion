// Mabu 2 motor driver — DEBUG/FIRST-TEST build.
// ESP32 DevKit (ESP-WROOM-32). Motor board on Serial2: TX2=GPIO17, RX2=GPIO16, 57600 8N1.
//  ESP32 TX2(GPIO17) -> motor board RX
//  ESP32 RX2(GPIO16) -> motor board TX
//  Common GND. Power: VUSB 5V -> VIN (or USB during bench test).
// Open Serial Monitor @ 115200 to watch. Gentle first-test motion (neck + one blink).

#include <Arduino.h>
HardwareSerial& BOARD = Serial2;

const uint8_t HEADER = 0xFA;
struct Motor { const char* name; uint8_t bit; float lo, hi; };
Motor M[7] = {
  {"EYELID_LEFT",    0x40,  10, -72}, {"EYELID_RIGHT",   0x20,  10, -72},
  {"EYES_LEFT_RIGHT",0x10,  15, -15}, {"EYES_UP_DOWN",   0x08, -15,  15},
  {"NECK_ELEVATION", 0x04,  14, -14}, {"NECK_ROTATION",  0x02, -45,  45},
  {"NECK_TILT",      0x01,  14, -14}
};
float centre[7] = {-31,-31, 0, 0, 0, 0, 0};   // eyelids open-ish, everything else mid

uint8_t angleToByte(int i, float a){
  long b = lround(255.0*(a - M[i].lo)/(M[i].hi - M[i].lo));
  return (uint8_t)constrain(b, 0, 255);
}
void printHex(const char* tag, const uint8_t* p, uint16_t n){
  Serial.print(tag); Serial.print(" ["); Serial.print(n); Serial.print("] ");
  for(uint16_t i=0;i<n;i++){ if(p[i]<16)Serial.print('0'); Serial.print(p[i],HEX); Serial.print(' ');}
  Serial.println();
}
void sendFrame(const uint8_t* payload, uint16_t n, const char* tag){
  uint8_t pkt[80]; uint16_t k=0;
  pkt[k++]=HEADER; pkt[k++]=(n>>8)&0xFF; pkt[k++]=n&0xFF;
  for(uint16_t i=0;i<n;i++) pkt[k++]=payload[i];
  uint16_t s1=0,s2=0;
  for(uint16_t i=0;i<k;i++){ s1=(s1+pkt[i])%255; s2=(s2+s1)%255; }
  pkt[k++]=s2; pkt[k++]=s1;
  BOARD.write(pkt,k);
  printHex(tag, pkt, k);
}
void moveAll(const float a[7], const char* tag){
  uint8_t p[10]; p[0]=0x01; p[1]=0x7F; p[2]=0x81;
  for(int i=0;i<7;i++) p[3+i]=angleToByte(i,a[i]);
  sendFrame(p,10,tag);
}
void power(bool on){ uint8_t p[2]={0x4F,(uint8_t)(on?0x7F:0x00)}; sendFrame(p,2,on?"POWER ON":"POWER OFF"); }
void calibrate(){    uint8_t p[2]={0x43,0x7F}; sendFrame(p,2,"CALIBRATE"); }
void stopAll(){      uint8_t p[2]={0xFF,0x7F}; sendFrame(p,2,"STOP"); }

void drainReplies(){                 // print anything the board sends back
  while(BOARD.available()){
    uint8_t b=BOARD.read();
    Serial.print("  <- RX "); if(b<16)Serial.print('0'); Serial.println(b,HEX);
  }
}

void setup(){
  Serial.begin(115200);
  delay(800);
  Serial.println("\n=== Mabu motor test (debug) ===");
  Serial.println("Serial2 57600 8N1 on TX2=GPIO17, RX2=GPIO16");
  BOARD.begin(57600, SERIAL_8N1, 16, 17);
  delay(300);

  Serial.println("-> CALIBRATE (wait ~3s for board to home)");
  calibrate(); 
  for(int i=0;i<30;i++){ drainReplies(); delay(100); }

  Serial.println("-> POWER ON");
  power(true); delay(400); drainReplies();

  Serial.println("-> move to centre");
  moveAll(centre,"MOVE centre"); delay(800); drainReplies();
}

void loop(){
  float f[7]; for(int i=0;i<7;i++) f[i]=centre[i];

  // 1) one slow blink (both eyelids open -> closed -> open)
  Serial.println("-- blink --");
  for(float e=-31; e>=-72; e-=4){ f[0]=e; f[1]=e; moveAll(f,"blink>"); delay(40); drainReplies(); }
  for(float e=-72; e<=-31; e+=4){ f[0]=e; f[1]=e; moveAll(f,"blink<"); delay(40); drainReplies(); }
  f[0]=centre[0]; f[1]=centre[1];
  delay(600);

  // 2) gentle neck rotation sweep (idx5), ±20 deg
  Serial.println("-- neck rotate --");
  for(float r=-20; r<=20; r+=1){ f[5]=r; moveAll(f,"neck>"); delay(45); drainReplies(); }
  for(float r=20; r>=-20; r-=1){ f[5]=r; moveAll(f,"neck<"); delay(45); drainReplies(); }
  f[5]=0;
  delay(1500);
}
