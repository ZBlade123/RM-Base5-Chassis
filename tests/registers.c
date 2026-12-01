/* Exercise the real board driver against RAM in place of peripheral registers. */
#include <stdint.h>
#include <assert.h>
#include <stdio.h>
static volatile uint32_t slots[7][32];
static volatile uint32_t *fake_register(uint32_t addr){
    const uint32_t start[]={0x40021000,0x40010000,0x40010800,0x40010C00,0x40000000,0x40013800,0x40003000};
    static volatile uint32_t systick[4]; unsigned i;
    if(addr>=0xE000E010u && addr<0xE000E020u)return &systick[(addr-0xE000E010u)/4];
    for(i=0;i<7;i++)if(addr>=start[i] && addr<start[i]+128)return &slots[i][(addr-start[i])/4];
    assert(0);return 0;
}
#define REG(a) (*fake_register(a))
#define main board_main_not_executed
#include "../firmware/board.c"
#undef main
static unsigned nibble(uint32_t port,int pinno){return (REG(port+4*(pinno/8))>>(4*(pinno%8)))&15u;}
int main(void){
    unsigned i; REG(PA)=REG(PA+4)=REG(PB)=REG(PB+4)=0x44444444u; init();
#if RR_ALT == 2
    /* U11-A, U11-B, U12-A, U12-B, joined by symbol pin numbers to PCB PAD_NET. */
    const Motor actual[4]={{PA,PA,5,4,1,1},{PA,PA,6,7,2,-1},{PB,PB,15,5,0,-1},{PB,PB,12,13,3,1}};
    for(i=0;i<4;i++){
        assert(motors[i].a==actual[i].a && motors[i].b==actual[i].b);
        assert(motors[i].x==actual[i].x && motors[i].y==actual[i].y && motors[i].ch==actual[i].ch && motors[i].sign==actual[i].sign);
        assert(nibble(actual[i].a,actual[i].x)==2 && nibble(actual[i].b,actual[i].y)==2);
    }
    assert(nibble(PB,10)==4 && nibble(PB,11)==4 && nibble(PA,15)==4 && REG(AFIO+4)==0);
    assert(nibble(PA,9)==10 && nibble(PA,10)==8 && nibble(PA,0)==10);
#else
    assert(motors[2].x==(RR_ALT?15:10) && motors[2].a==(RR_ALT?PA:PB));
    assert(motors[2].y==11 && motors[2].b==PB && motors[2].ch==0);
    assert(nibble(PA,0)==10 && nibble(RR_ALT?PA:PB,RR_ALT?15:10)==2);
    assert(nibble(PB,11)==2);
#endif
    assert(nibble(PB,14)==4);
    assert(REG(U1+8)==833 && REG(TIM2+0x28)==7 && REG(TIM2+0x2C)==999);
    for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==0);
    outputs(1,10);for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==300);
    outputs(2,11);for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==0);
    outputs(2,79);for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==0);
    outputs(2,80);for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==300);
    outputs(0,81);for(i=0;i<4;i++)assert(REG(TIM2+0x34+4*i)==0);
    printf("PASS: board profile %d, all four PWM outputs, neutral on reset/stop, reversal guard\n",RR_ALT);return 0;
}
