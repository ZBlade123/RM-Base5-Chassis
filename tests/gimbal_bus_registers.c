/* Decode the actual DMA words as two independent 115200 8N1 bus streams.
   Catches swapped H1/H3, UART bit order, stale targets and stuck-low faults. */
#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

static volatile uint32_t rcc[16], gpio[16], timer[32], dma[32];
static volatile uint32_t *fake_register(uint32_t address) {
    if (address >= 0x40021000u && address < 0x40021040u) return &rcc[(address-0x40021000u)/4];
    if (address >= 0x40010C00u && address < 0x40010C40u) return &gpio[(address-0x40010C00u)/4];
    if (address >= 0x40000400u && address < 0x40000480u) return &timer[(address-0x40000400u)/4];
    if (address >= 0x40020000u && address < 0x40020080u) return &dma[(address-0x40020000u)/4];
    assert(0); return 0;
}
#define REG(a) (*fake_register(a))
#include "../firmware/gimbal_bus.c"

static void decode(unsigned pin, char *out, unsigned length) {
    unsigned byte, bit;
    for (byte=0; byte<length; ++byte) {
        unsigned value=0;
        assert(wave[byte*10] & (1u << (pin+16))); /* start bit low */
        assert(wave[byte*10+9] & (1u << pin));    /* stop bit released */
        for (bit=0; bit<8; ++bit) if (wave[byte*10+1+bit] & (1u<<pin)) value |= 1u<<bit;
        out[byte]=(char)value;
    }
}

int main(void) {
    char decoded[15];
    gimbal_bus_init();
    assert((gpio[0] & 255u) == 0x77u); /* PB0/PB1 50 MHz general-purpose open drain */
    assert(gpio[4] == 3u);             /* idle high: both outputs released */
    assert(timer[10] == 0 && timer[11] == 68); /* 8 MHz / 69 */
    assert(!(timer[0]&1u) && !(dma[12]&1u));
    gimbal_bus_queue(0,"#255P1500T0200!",15);
    gimbal_bus_queue(1,"#255P1700T0200!",15);
    gimbal_bus_tick(1);
    assert(dma[13] == 151 && dma[14] == 0x40010C10u);
    assert((dma[12] & ((1u<<4)|(1u<<7)|(3u<<8)|(3u<<10))) ==
           ((1u<<4)|(1u<<7)|(2u<<8)|(2u<<10)));
    decode(0,decoded,15); assert(!memcmp(decoded,"#255P1500T0200!",15));
    decode(1,decoded,15); assert(!memcmp(decoded,"#255P1700T0200!",15));
    for (unsigned i=0;i<151;++i) {
        assert(!(wave[i] & ~0x00030003u)); /* never touches wheels or trigger PB14 */
        assert((((wave[i]>>16) ^ wave[i]) & 3u) == 3u);
    }
    assert(wave[150] == 3u);
    /* An upper servo on H3 must receive its own frame with H1 entirely idle. */
    dma[13]=0;
    gimbal_bus_queue(1,"#255P1900T0200!",15);
    gimbal_bus_tick(2);
    decode(1,decoded,15); assert(!memcmp(decoded,"#255P1900T0200!",15));
    for(unsigned i=0;i<151;++i)assert(wave[i]&1u);
    dma[13]=0;
    gimbal_bus_queue(0,"#255P1500T0200!",15);
    gimbal_bus_tick(2);
    /* Pending updates coalesce while DMA owns an immutable active waveform. */
    gimbal_bus_queue(0,"#255P1600T0200!",15);
    gimbal_bus_queue(0,"#255P1800T0200!",15);
    gimbal_bus_tick(2);
    decode(0,decoded,15); assert(!memcmp(decoded,"#255P1500T0200!",15));
    /* A slew update cannot replace an already accepted maintenance command. */
    gimbal_bus_maintenance("#255PID007!",11);
    gimbal_bus_queue(0,"#255P1800T0200!",15);
    dma[13]=0;
    gimbal_bus_tick(3);
    decode(0,decoded,11); assert(!memcmp(decoded,"#255PID007!",11));
    decode(1,decoded,11); assert(!memcmp(decoded,"#255PID007!",11));
    for (unsigned i=110;i<151;++i) assert((wave[i]&3u)==3u);
    dma[13]=0;
    gimbal_bus_tick(4);
    decode(0,decoded,15); assert(!memcmp(decoded,"#255P1800T0200!",15));
    for (unsigned i=0;i<151;++i) assert(wave[i]&2u); /* H3 stays idle */
    /* A DMA transfer error releases both lines and discards stale targets. */
    gimbal_bus_queue(1,"#255P2000T0200!",15);
    dma[0]=1u<<11;
    gimbal_bus_tick(5);
    assert(gimbal_bus_fault());
    assert(!gimbal_bus_fault());
    assert(!(dma[12]&1u) && !(timer[0]&1u) && gpio[4]==3u);
    dma[0]=0;
    gimbal_bus_tick(6);
    assert(!(dma[12]&1u));
    /* Lost DMA requests must fault, rather than leave a bus driven low. */
    gimbal_bus_queue(1,"#255P1500T0200!",15);
    gimbal_bus_tick(10);
    gimbal_bus_tick(21);
    assert(gimbal_bus_fault() && gpio[4]==3u && !(dma[12]&1u));
    gimbal_bus_queue(2,"?",1);
    assert(gimbal_bus_fault());
    puts("PASS: H1/H3 independent DMA serial, 8N1, latest target, isolated pins, error/timeout release");
    return 0;
}
