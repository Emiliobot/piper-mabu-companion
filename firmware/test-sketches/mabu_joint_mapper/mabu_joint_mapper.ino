// Mabu 2 — JOINT MAPPER. Moves one motor at a time so you can see which index
// drives which physical joint on YOUR unit. Watch the Serial Monitor (115200) and
// note what moves for each "MOTOR n" announcement.
#include <Arduino.h>
HardwareSerial& BOARD = Serial2;
const uint8_t HEADER=0xFA;
struct Motor{const char* appName;float lo,hi;};
Motor M[7]={
 {"EYELID_LEFT",10,-72},{"EYELID_RIGHT",10,-72},{"EYES_LEFT_RIGHT",15,-15},
 {"EYES_UP_DOWN",-15,15},{"NECK_ELEVATION",14,-14},{"NECK_ROTATION",-45,45},{"NECK_TILT",14,-14}
};
uint8_t a2b(int i,float a){long b=lround(255.0*(a-M[i].lo)/(M[i].hi-M[i].lo));return(uint8_t)constrain(b,0,255);}
void frame(const uint8_t*p,uint16_t n){uint8_t k=0,pkt[32];pkt[k++]=HEADER;pkt[k++]=(n>>8)&255;pkt[k++]=n&255;
 for(uint16_t i=0;i<n;i++)pkt[k++]=p[i];uint16_t s1=0,s2=0;for(uint8_t i=0;i<k;i++){s1=(s1+pkt[i])%255;s2=(s2+s1)%255;}
 pkt[k++]=s2;pkt[k++]=s1;BOARD.write(pkt,k);}
void powerAll(bool on){uint8_t p[2]={0x4F,(uint8_t)(on?0x7F:0)};frame(p,2);}
void mv(int i,float a){uint8_t p[4]={0x01,(uint8_t)i,0x01,a2b(i,a)};frame(p,4);}

void setup(){
  Serial.begin(115200);delay(800);
  Serial.println("\n=== JOINT MAPPER ===");
  BOARD.begin(57600,SERIAL_8N1,16,17);delay(300);
  powerAll(true);delay(500);
}
void loop(){
  for(int i=0;i<7;i++){
    float c=(M[i].lo+M[i].hi)/2.0, span=fabs(M[i].hi-M[i].lo)*0.30; // gentle ±30%
    Serial.print("\n>>> MOTOR ");Serial.print(i);Serial.print("  (app name: ");Serial.print(M[i].appName);Serial.println(")  -- watch what moves");
    for(int rep=0;rep<2;rep++){
      for(float a=c; a<=c+span; a+=1){ mv(i,a); delay(30);} 
      for(float a=c+span; a>=c-span; a-=1){ mv(i,a); delay(30);} 
      for(float a=c-span; a<=c; a+=1){ mv(i,a); delay(30);} 
    }
    mv(i,c);
    Serial.println("    (pausing 2s before next motor)");
    delay(2000);
  }
  Serial.println("\n=== cycle complete, repeating ===");
  delay(1500);
}
