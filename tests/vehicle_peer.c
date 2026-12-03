/* Real base/car state machines behind a binary pipe; hardware outputs are inert. */
#include "base.h"
#include "car.h"
#include "carhw.h"
#include <stdio.h>
#include <io.h>
#include <fcntl.h>
#include <windows.h>
#include <string.h>

void carhw_init(void) {}
void gimbal_hw_set(uint8_t axis,int16_t value,uint16_t travel) {(void)axis;(void)value;(void)travel;}
void shooter_hw_level(uint8_t on) {(void)on;}
void carhw_bus_raw(const char *s,unsigned n) {(void)s;(void)n;}

int main(int argc,char **argv) {
    Base base={0};BaseReader reader={0};char reply[BASE_FRAME];
    HANDLE pipe=GetStdHandle(STD_INPUT_HANDLE);
    DWORD available=0,n=0;char c;
    int drop=argc>1 && strcmp(argv[1],"drop-fire")==0;
    int pure=argc>1 && strcmp(argv[1],"base-only")==0;
    int slow=argc>1 && strcmp(argv[1],"slow")==0;
    int drop_idle=argc>1 && strcmp(argv[1],"drop-idle-once")==0;
    int drop_vector=argc>1 && strcmp(argv[1],"drop-vector-once")==0;
    int late_vector=argc>1 && strcmp(argv[1],"late-vector-once")==0;
    int reset_vector=argc>1 && strcmp(argv[1],"reset-vector-once")==0;
    int old_wiring=argc>1 && strcmp(argv[1],"old-wiring")==0;
    int silent_drive=argc>1 && strcmp(argv[1],"silent-after-drive")==0;
    int drop_all=argc>1 && strcmp(argv[1],"drop-all-idle")==0;
    int dropped=0, idle_count=0;
    DWORD start=GetTickCount();
    _setmode(_fileno(stdout),_O_BINARY);
    car_init();
    for(;;) {
        uint32_t now=(uint32_t)(GetTickCount()-start);
        base_tick(&base,now);car_tick(&base,now);
        if(!PeekNamedPipe(pipe,0,0,0,&available,0))break;
        if(!available){Sleep(1);continue;}
        if(!ReadFile(pipe,&c,1,&n,0)||n!=1)break;
        if(base_byte(&reader,c)) {
            if(silent_drive && dropped)continue;
            if(old_wiring && reader.data[3]=='Q' && reader.data[14]=='9')continue;
            int accepted=(!pure && car_route(&base,reader.data,now,reply));
            if(!accepted) {
                accepted=base_receive(&base,reader.data,now,reply);
                if(accepted && (reader.data[3]=='S'||reader.data[3]=='H'))car_lock();
            }
            car_tick(&base,now);
            if(accepted && ((drop_all&&reader.data[3]=='M') || (!dropped && ((drop_idle && reader.data[3]=='M' && ++idle_count==4) ||
                    ((drop_vector||late_vector||reset_vector||silent_drive) && reader.data[3]=='V'))))) {
                dropped=1;
                if(reset_vector) { base_drop(&base); car_lock(); }
                if(!late_vector)continue;
                Sleep(400); /* A valid old-session ACK must not finish the new handshake. */
            }
            if(accepted && !(drop && reader.data[3]=='F')) {
                Sleep(slow?110:20); /* Simulate normal UART or a slower Bluetooth round trip. */
                fwrite(reply,1,BASE_FRAME,stdout);fflush(stdout);
            }
        }
    }
    return 0;
}
