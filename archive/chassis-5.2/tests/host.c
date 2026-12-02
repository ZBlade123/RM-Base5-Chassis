#include "base.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
/* Record logical motor targets only. No serial, BLE or hardware access. */
int main(void){
    Base b={0}; BaseReader rdr={0}; char line[160],rep[BASE_FRAME];
    while(fgets(line,sizeof line,stdin)){
        unsigned long t; char *end; int16_t w[4]; int accepted=0;
        t=strtoul(line,&end,10); if(end==line||*end!=' ')return 2;
        base_tick(&b,(uint32_t)t);
        if(end[1]!='!') for(++end;*end;end++) if(base_byte(&rdr,*end))accepted=base_receive(&b,rdr.data,(uint32_t)t,rep);
        base_wheels(b.direction,w);
        printf("%d %d %d %d %d %d ",b.armed,b.direction,w[0],w[1],w[2],w[3]);
        if(accepted)fwrite(rep,1,BASE_FRAME-1,stdout);else putchar('-');putchar('\n');fflush(stdout);
    }
    return 0;
}
