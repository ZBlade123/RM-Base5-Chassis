/* Standalone STM32F103C8, reset clock = internal HSI 8 MHz, no bootloader. */
#include "base.h"
/* Vehicle layer (gimbal + launcher). Off by default so this file still builds
   as the pure chassis: nothing below changes when CAR_EXT is 0. */
#ifndef CAR_EXT
#define CAR_EXT 0
#endif
#if CAR_EXT
#include "car.h"
#include "carhw.h"
#endif
#ifndef REG
#define REG(a) (*(volatile uint32_t *)(a))
#endif
#define RCC  0x40021000u
#define AFIO 0x40010000u
#define PA   0x40010800u
#define PB   0x40010C00u
#define TIM2 0x40000000u
#define U1   0x40013800u
#define IWDG 0x40003000u
#if !defined(RR_ALT) || (RR_ALT != 0 && RR_ALT != 1 && RR_ALT != 2)
#error Select a supported board profile
#endif
#if CAR_EXT && GIMBAL_MODE == 2 && RR_ALT == 0
#error PB10 is a motor direction output on RR-PB10; use PWM gimbal mode on that profile
#endif

static volatile uint32_t ms;
void SysTick_Handler(void) { ++ms; }
static void mode(uint32_t port, unsigned pin, unsigned config) {
    uint32_t reg=port+4u*(pin/8u), shift=4u*(pin%8u);
    REG(reg)=(REG(reg)&~(15u<<shift))|(config<<shift);
}
typedef struct { uint32_t a,b; uint8_t x,y,ch; int8_t sign; } Motor;
static const Motor motors[4]={
#if RR_ALT == 2
    /* PCB1103: U25/U24/U26/U27, B-channel connectors have M+ on BO2. */
    {PA,PA,5,4,1,1}, {PA,PA,6,7,2,-1}, {PB,PB,15,5,0,-1}, {PB,PB,12,13,3,1}
#else
    {PA,PA,4,5,1,1},{PA,PA,6,7,2,1},
#if RR_ALT
    {PA,PB,15,11,0,-1},
#else
    {PB,PB,10,11,0,-1},
#endif
    {PB,PB,12,13,3,-1}
#endif
};
static void pin(uint32_t port, unsigned n, int on) {
    REG(port+0x10)=1u<<(on?n:n+16u);
}
/* Wheel duties in, motor pins and PWM out. Kept separate from the demand so the
   discrete table and the analog mix share the reversal guard. */
static void drive(const int16_t wheels[4], uint32_t now) {
    static int8_t prior[4]; static uint32_t last_on[4];
    unsigned i;
    for(i=0;i<4;++i){
        const Motor *m=&motors[i]; int v=wheels[i]*m->sign;
        int sign=(v>0)-(v<0);
        if(sign && prior[i] && sign!=prior[i] && (uint32_t)(now-last_on[i])<70u) sign=0;
        if(!sign){REG(TIM2+0x34u+4u*m->ch)=0;pin(m->a,m->x,0);pin(m->b,m->y,0);}
        else {pin(m->a,m->x,sign>0);pin(m->b,m->y,sign<0);REG(TIM2+0x34u+4u*m->ch)=(uint32_t)(v<0?-v:v);prior[i]=(int8_t)sign;last_on[i]=now;}
    }
}
/* Discrete seven-direction request (the original chassis behaviour). */
static void outputs(uint8_t dir, uint32_t now) {
    int16_t wheels[4];
    base_wheels(dir,wheels);
    drive(wheels,now);
}
/* Analog request from the vehicle layer: same driver, continuous duty. */
static void outputs_base(const Base *base, uint32_t now) {
    int16_t wheels[4];
    base_mix(base,wheels);
    drive(wheels,now);
}
static void init(void) {
    unsigned i;
    REG(RCC+0x18)|=(1u<<0)|(1u<<2)|(1u<<3)|(1u<<14);
    REG(RCC+0x1C)|=1u;
#if RR_ALT == 1
    REG(AFIO+4)=2u<<24; /* Disable JTAG, preserve SWD; leave TIM2 unremapped. */
#endif
    for(i=0;i<4;++i){const Motor *m=&motors[i];pin(m->a,m->x,0);pin(m->b,m->y,0);mode(m->a,m->x,2);mode(m->b,m->y,2);}
    REG(TIM2+0x28)=7; REG(TIM2+0x2C)=999;
    REG(TIM2+0x18)=0x6060; REG(TIM2+0x1C)=0x6060;
    for(i=0;i<4;++i){REG(TIM2+0x34+4*i)=0;mode(PA,i,10);}
    REG(TIM2+0x20)=0x1111;REG(TIM2+0x14)=1;REG(TIM2)=1;
    pin(PA,9,1);mode(PA,9,10);mode(PA,10,8);pin(PA,10,1);
    REG(U1+0x08)=833;REG(U1+0x0C)=(1u<<13)|(1u<<3)|(1u<<2);
    REG(0xE000E014u)=7999; REG(0xE000E018u)=0; REG(0xE000E010u)=7;
    REG(IWDG)=0xCCCC; REG(IWDG)=0x5555;REG(IWDG+4)=3;REG(IWDG+8)=625;
    while(REG(IWDG+12)&3u){} REG(IWDG)=0xAAAA;
    outputs(0,0);   /* explicit all-stop before the loop takes over */
}
int main(void){
    Base b={0}; BaseReader reader={0}; char reply[BASE_FRAME];
    unsigned sent=BASE_FRAME; uint32_t last=0, last_byte=0;
    init();
#if CAR_EXT
    car_init();
#endif
    for(;;){
        uint32_t now=ms,sr=REG(U1); base_tick(&b,now);
#if CAR_EXT
        car_tick(&b,now);
        carhw_tick();
        if(carhw_fault()){base_drop(&b);car_lock();sent=BASE_FRAME;}
#endif
        if(sr & 0x2Fu){
            char c=(char)REG(U1+4);
            if(sr & 0x0Fu){reader.used=0;base_drop(&b);sent=BASE_FRAME;
#if CAR_EXT
                car_lock();
#endif
            }
            else {
                if((uint32_t)(now-last_byte)>60u) reader.used=0;
                last_byte=now;
                if(base_byte(&reader,c)){
                    /* There is one outstanding request at a time. Never keep moving on TX overrun. */
                    if(sent!=BASE_FRAME){base_drop(&b);sent=BASE_FRAME;}
                    #if CAR_EXT
                    /* Extension first: base_receive() drops the whole session when a
                       letter it does not know arrives with an unexpected sequence. */
                    else if(car_route(&b,reader.data,now,reply))sent=0;
#endif
                    else if(base_receive(&b,reader.data,now,reply)) {
                        sent=0;
#if CAR_EXT
                        if(reader.data[3]=='S' || reader.data[3]=='H') car_lock();
#endif
                    }
                }
            }
        }
        if(now!=last)REG(IWDG)=0xAAAA;
        if(now!=last){outputs_base(&b,now);last=now;}
        if(sent<BASE_FRAME && (REG(U1)&(1u<<7)))REG(U1+4)=(uint8_t)reply[sent++];
    }
}
