#include "base.h"
#include "car.h"
#include "carhw.h"
#include "gimbal.h"
#include "shooter.h"
#include <assert.h>
#include <string.h>
#include <stdio.h>

static int level;
void carhw_init(void) {}
void gimbal_hw_set(uint8_t a,int16_t v,uint16_t t) {(void)a;(void)v;(void)t;}
void carhw_bus_raw(const char *s,unsigned n) {(void)s;(void)n;}
void shooter_hw_level(uint8_t on) {level=on;}
static void frame(char *f,char op,unsigned value) {
    static const char h[]="0123456789ABCDEF";
    unsigned i,j; unsigned char c=0;
    memcpy(f,"~B5H1234567800000\n",18);f[3]=op;
    for(i=0;i<3;i++) f[14-i]=h[(value>>(i*4))&15];
    for(i=0;i<15;i++) {c^=(unsigned char)f[i];for(j=0;j<8;j++)c=(unsigned char)((c<<1)^((c&128)?7:0));}
    f[15]=h[c>>4];f[16]=h[c&15];
}
int main(void) {
    Base b={0};char f[18],reply[18];int16_t wheels[4];unsigned i;
    car_init();frame(f,'H',0);assert(base_receive(&b,f,0,reply));
    frame(f,'Q',8);assert(car_route(&b,f,1,reply) && reply[3]=='c');
    frame(f,'Q',9);assert(car_route(&b,f,1,reply) && reply[3]=='q');
    assert(reply[14]=='0'+(GIMBAL_H1H3?1:GIMBAL_MODE==2?2:3));
    frame(f,'Q',10);assert(!car_route(&b,f,1,reply));
    frame(f,'A',0x10);assert(base_receive(&b,f,2,reply));
    frame(f,'F',1);assert(car_route(&b,f,3,reply) && reply[14]=='1');
    car_tick(&b,4);assert(level);
    frame(f,'F',1);assert(car_route(&b,f,5,reply) && reply[14]=='0');
    frame(f,'S',0x20);assert(base_receive(&b,f,6,reply));
    car_tick(&b,7);assert(!level && !shooter_busy());
    frame(f,'A',0x30);assert(base_receive(&b,f,8,reply));
    base_vector(&b,1000,0,500);
    frame(f,'S',0x40);assert(base_receive(&b,f,9,reply));base_mix(&b,wheels);
    for(i=0;i<4;i++)assert(wheels[i]==0);
    frame(f,'A',0x50);assert(base_receive(&b,f,10,reply));
    frame(f,'Y',1500);assert(car_route(&b,f,11,reply));
    gimbal_tick(20);car_lock();gimbal_tick(40);
    assert(gimbal_yaw10()==960 && gimbal_target_yaw10()==960);
    b.last_ms=12;
    frame(f,'?',0);assert(!car_route(&b,f,200,reply));assert(b.last_ms==12);
    frame(f,'F',0x101);assert(!car_route(&b,f,201,reply));assert(b.last_ms==12);
    base_tick(&b,400);car_tick(&b,400);assert(!b.session && !level);
    /* Chassis M refreshes count for a burst too, not only extension requests. */
    car_init();frame(f,'H',0);assert(base_receive(&b,f,500,reply));
    frame(f,'A',0x10);assert(base_receive(&b,f,501,reply));
    frame(f,'F',2);assert(car_route(&b,f,502,reply));
    for(i=503;i<870;i++) {
        if(i==750){frame(f,'M',0x20);assert(base_receive(&b,f,i,reply));}
        base_tick(&b,i);car_tick(&b,i);
    }
    assert(level && shooter_count()==3);
    puts("PASS: capability, busy refusal, immediate stop, no residual motion, servo hold, invalid-frame timeout");
    return 0;
}
