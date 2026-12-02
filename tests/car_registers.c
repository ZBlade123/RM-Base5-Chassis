/* Exercise carhw.c against RAM in place of peripheral registers, the same way
   tests/registers.c does for board.c. Compiled twice: bus mode and PWM mode. */
#include <stdint.h>
#include <assert.h>
#include <stdio.h>
#include <string.h>

static volatile uint32_t slots[6][64];
static volatile uint32_t *fake_register(uint32_t addr) {
    static const uint32_t start[6] = {
        0x40021000u, 0x40010800u, 0x40010C00u, 0x40012C00u, 0x40000400u, 0x40004800u
    };
    unsigned i;
    for (i = 0; i < 6; ++i)
        if (addr >= start[i] && addr < start[i] + 256u) return &slots[i][(addr - start[i]) / 4u];
    assert(0); return 0;
}
#define REG(a) (*fake_register(a))
#include "../firmware/carhw.c"

static unsigned nibble(uint32_t port, int pin) {
    return (REG(port + 4 * (pin / 8)) >> (4 * (pin % 8))) & 15u;
}

int main(void) {
#if GIMBAL_MODE == 2
    char buf[16];
#endif

    REG(0x40004800u) = 0x80u;            /* USART3 SR: TXE set, so sends never spin */
    carhw_init();

    assert(REG(0x40021000u + 0x18) & (1u << 11));    /* TIM1 clock */
    assert(REG(0x40021000u + 0x1C) & (1u << 1));     /* TIM3 clock */
    assert(nibble(0x40010C00u, 14) == 2);            /* PB14 launcher trigger */
    assert(REG(0x40010C00u + 0x10) == (1u << 30));   /* BSRR: trigger reset low */

    shooter_hw_level(1);
    assert(REG(0x40010C00u + 0x10) == (1u << 14));
    shooter_hw_level(0);
    assert(REG(0x40010C00u + 0x10) == (1u << 30));

#if GIMBAL_MODE == 2
    assert(REG(0x40021000u + 0x1C) & (1u << 18));    /* USART3 clock */
    assert(nibble(0x40010C00u, 10) == 0xF);          /* PB10 AF open drain */
    assert(REG(0x40004800u + 0x08) == 69);           /* 115200 @ 8 MHz */
    assert(REG(0x40004800u + 0x0C) == ((1u << 13) | (1u << 3)));

    memset(buf, 0, sizeof buf);
    carhw_bus_frame(buf, 1, 1500, 200);
    assert(memcmp(buf, "#001P1500T0200!", 15) == 0);
    memset(buf, 0, sizeof buf);
    carhw_bus_frame(buf, 12, 500, 0);
    assert(memcmp(buf, "#012P0500T0000!", 15) == 0);
    memset(buf, 0, sizeof buf);
    carhw_bus_frame(buf, 2, 2500, 9999);
    assert(memcmp(buf, "#002P2500T9999!", 15) == 0);
    /* Queue both axes without spinning on the UART, then drain incrementally. */
    REG(0x40004800u) = 0;
    gimbal_hw_set(0,900,200); gimbal_hw_set(1,900,200);
    assert(!carhw_fault()); carhw_tick();
    REG(0x40004800u) = 0x80;
    for (unsigned i=0; i<30; ++i) carhw_tick();
    assert(bus_head==bus_tail && !carhw_fault());
    for (unsigned i=0;i<5;++i) carhw_bus_raw(buf,15);
    assert(carhw_fault() && bus_head==bus_tail);
    printf("PASS: carhw bus mode, USART3 115200 on PB10, frame format, PB14 trigger\n");
#else
    assert(REG(0x40012C00u + 0x28) == 7 && REG(0x40012C00u + 0x2C) == 19999);
    assert(REG(0x40012C00u + 0x18) == 0x68 && REG(0x40012C00u + 0x20) == 0x0001);
    assert(REG(0x40012C00u + 0x44) == 0x8000);       /* MOE: advanced timer output */
    assert(REG(0x40000400u + 0x28) == 7 && REG(0x40000400u + 0x2C) == 19999);
    assert(REG(0x40000400u + 0x1C) == 0x68 && REG(0x40000400u + 0x20) == 0x0100);
    assert(nibble(0x40010800u, 8) == 0xB);           /* PA8 AF push-pull */
    assert(nibble(0x40010C00u, 0) == 0xB);           /* PB0  AF push-pull */

    gimbal_hw_set(GIMBAL_HW_YAW, 900, 200);
    assert(REG(0x40012C00u + 0x34) == 1500);
    gimbal_hw_set(GIMBAL_HW_YAW, 0, 200);
    assert(REG(0x40012C00u + 0x34) == 500);
    gimbal_hw_set(GIMBAL_HW_PITCH, 1800, 200);
    assert(REG(0x40000400u + 0x3C) == 2500);
    gimbal_hw_set(GIMBAL_HW_PITCH, 5000, 200);       /* clamped, not wrapped */
    assert(REG(0x40000400u + 0x3C) == 2500);
    printf("PASS: carhw PWM mode, TIM1 CH1 / TIM3 CH3 20 ms, pulse 500..2500 us\n");
#endif
    return 0;
}
