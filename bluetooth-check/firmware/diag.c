#include "diag.h"

static void frame(unsigned char kind, unsigned char hi, unsigned char lo, unsigned char out[4]) {
    out[0]=kind; out[1]=0x80|hi; out[2]=0x80|lo; out[3]=0x90|((kind^hi^lo)&15);
}
void diag_beacon(unsigned char out[4]) { frame(0xF1,8,3,out); }
int diag_byte(DiagRx *rx, unsigned char b, unsigned char out[4]) {
    if(b==0xF2) { rx->used=1; return 0; }
    if(rx->used==1 && (b&0xF0)==0x80) { rx->hi=b&15; rx->used=2; return 0; }
    if(rx->used==2 && (b&0xF0)==0x80) { rx->lo=b&15; rx->used=3; return 0; }
    if(rx->used==3 && b==(0x90|((2^rx->hi^rx->lo)&15))) {
        rx->used=0; frame(0xF3,rx->hi,rx->lo,out); return 1;
    }
    rx->used=0; return 0;
}
