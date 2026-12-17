// Mabu 2 — JOINT MAPPER v2. Addresses motors by BITFIELD BIT (the real scheme).
// Sweeps each of the 7 channels one at a time so you can map bit -> physical joint.
// Watch Serial Monitor @115200.
#include <Arduino.h>
HardwareSerial& BOARD = Serial2;
const uint8_t HEADER=0xFA;
// {bit, app name}
struct Ch{uint8_t bit; const char* name;};
Ch CH[7]={
 {0x40,"EYELID_LEFT"},{0x20,"EYELID_RIGHT"},{0x10,"EYES_LEFT_RIGHT"},{0x08,"EYES_UP_DOWN"},
 {0x04,"NECK_ELEVATION"},{0x02,"NECK_ROTATION"},{0x01,"NECK_TILT"}
};
void frame(const uint8_t*p,uint16_t n){uint8_t k=0,pkt[32];pkt[k++]=HEADER;pkt[k++]=(n>>8)&255;pkt[k++]=n&255;
 for(uint16_t i=0;i<n;i++)pkt[k++]=p[i];uint16_t s1=0,s2=0;for(uint8_t i=0;i<k;i++){s1=(s1+pkt[i])%255;s2=(s2+s1)%255;}
 pkt[k++]=s2;pkt[k++]=s1;BOARD.write(pkt,k);}
void powerAll(bool on){uint8_t p[2]={0x4F,(uint8_t)(on?0x7F:0)};frame(p,2);}
void mv(uint8_t bit,uint8_t val){uint8_t p[4]={0x01,bit,0x01,val};frame(p,4);}

void setup(){
  Serial.begin(115200);delay(800);
  Serial.println("\n=== JOINT MAPPER v2 (bit addressing) ===");
  BOARD.begin(57600,SERIAL_8N1,16,17);delay(300);
  powerAll(true);delay(500);
}
void loop(){
  for(int i=0;i<7;i++){
    Serial.print("\n>>> CHANNEL bit 0x");Serial.print(CH[i].bit,HEX);
    Serial.print("  (app: ");Serial.print(CH[i].name);Serial.println(")  -- watch what moves");
    // gentle sweep around centre 0x80, +/- 0x30
    for(int rep=0;rep<2;rep++){
      for(int v=0x80; v<=0xB0; v+=2){ mv(CH[i].bit,v); delay(30);} 
      for(int v=0xB0; v>=0x50; v-=2){ mv(CH[i].bit,v); delay(30);} 
      for(int v=0x50; v<=0x80; v+=2){ mv(CH[i].bit,v); delay(30);} 
    }
    mv(CH[i].bit,0x80);
    Serial.println("    (pause 2s)");
    delay(2000);
  }
  Serial.println("\n=== cycle complete ===");
  delay(1500);
}
