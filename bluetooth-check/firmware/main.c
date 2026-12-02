#include <stdint.h>
#include "diag.h"

#define REG(a) (*(volatile uint32_t *)(a))
#define GPIOA 0x40010800u
#define USART 0x40013800u
static volatile uint32_t ticks;
void SysTick_Handler(void) { ++ticks; }

int main(void) {
    DiagRx rx={0}; unsigned char out[4],pending[4]; unsigned pos=4, have=0;
    uint32_t last=0u-500u;
    /* Standalone reset image: only GPIOA, USART1 and the 1 ms clock are used. */
    REG(0x40021018u) |= (1u<<2)|(1u<<14);
    REG(GPIOA+0x10)=1u<<10;
    REG(GPIOA+4)=(REG(GPIOA+4)&~0xFF0u)|0x8A0u;
    REG(USART+8)=833; REG(USART+12)=(1u<<13)|(1u<<3)|(1u<<2);
    REG(0xE000E014u)=7999; REG(0xE000E018u)=0; REG(0xE000E010u)=7;
    for(;;) {
        uint32_t now=ticks, sr=REG(USART);
        if(sr&0x2Fu) {
            unsigned char b=(unsigned char)REG(USART+4);
            if(sr&15) rx.used=0;
            else if(diag_byte(&rx,b,pending)) have=1;
        }
        if(pos==4 && have) {
            unsigned i; for(i=0;i<4;i++) out[i]=pending[i]; pos=0; have=0;
        } else if(pos==4 && (uint32_t)(now-last)>=500u) {
            diag_beacon(out); pos=0; last=now;
        }
        if(pos<4 && (sr&(1u<<7))) REG(USART+4)=out[pos++];
    }
}
