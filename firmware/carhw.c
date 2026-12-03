/* Register-level hardware edge for the vehicle layer: gimbal + launcher.
   Same style as board.c: no HAL, no CMSIS, 8 MHz internal clock assumed. */
#include "carhw.h"
#if GIMBAL_H1H3 && GIMBAL_MODE == 2
#include "gimbal_bus.h"
#include "board.h"
#endif

#ifndef REG
#define REG(a) (*(volatile uint32_t *)(a))
#endif

#define RCC 0x40021000u
#define PA  0x40010800u
#define PB  0x40010C00u
#define TIM1 0x40012C00u
#define TIM3 0x40000400u
#define U3   0x40004800u

#ifndef CAR_BUS_ID_YAW
#if GIMBAL_H1H3
#define CAR_BUS_ID_YAW 255
#else
#define CAR_BUS_ID_YAW 1
#endif
#endif
#ifndef CAR_BUS_ID_PITCH
#if GIMBAL_H1H3
#define CAR_BUS_ID_PITCH 255
#else
#define CAR_BUS_ID_PITCH 2
#endif
#endif
#define CAR_PB14 14u
#define CAR_PB10 10u

static void mode(uint32_t port, unsigned pin, unsigned config) {
    uint32_t reg = port + 4u * (pin / 8u), shift = 4u * (pin % 8u);
    REG(reg) = (REG(reg) & ~(15u << shift)) | (config << shift);
}
static void level(uint32_t port, unsigned pin, int on) {
    REG(port + 0x10) = 1u << (on ? pin : pin + 16u);
}
static uint16_t pulse_of(int16_t deg10) {
    uint32_t span;
    if (deg10 < 0) deg10 = 0;
    if (deg10 > 1800) deg10 = 1800;
#if GIMBAL_H1H3 && GIMBAL_MODE == 2
    /* ZX20S 270 degree mode: logical 90 = physical 135 = P1500.
       Keep the existing logical +/-90 working span, physical 45..225 degrees. */
    span = (uint32_t)(deg10 + 450) * 2000u / 2700u;
#else
    span = (uint32_t)deg10 * 2000u / 1800u;
#endif
    return (uint16_t)(CARHW_PULSE_MIN_US + span);
}

#if GIMBAL_MODE == 2 && !GIMBAL_H1H3
static char bus_queue[64];
static uint8_t bus_head, bus_tail, bus_failed;
static void u3_send(const char *s, unsigned n) {
    unsigned i;
    unsigned space = (bus_tail - bus_head - 1u) & 63u;
    if (n > space) { bus_failed = 1; return; }
    for (i = 0; i < n; ++i) { bus_queue[bus_head] = s[i]; bus_head = (uint8_t)((bus_head + 1u) & 63u); }
}
#endif

void carhw_tick(void) {
#if GIMBAL_MODE == 2 && GIMBAL_H1H3
    gimbal_bus_tick(board_millis());
#elif GIMBAL_MODE == 2
    if (bus_tail != bus_head && (REG(U3) & (1u << 7))) {
        REG(U3 + 4) = (uint8_t)bus_queue[bus_tail];
        bus_tail = (uint8_t)((bus_tail + 1u) & 63u);
    }
#endif
}
uint8_t carhw_fault(void) {
#if GIMBAL_MODE == 2 && GIMBAL_H1H3
    return gimbal_bus_fault();
#elif GIMBAL_MODE == 2
    uint8_t fault = bus_failed;
    if (fault) { bus_head = bus_tail = 0; bus_failed = 0; }
    return fault;
#else
    return 0;
#endif
}

/* #001P1500T200! -- fixed width, no printf in the firmware. Exported so the
   host test can check the exact bytes without a serial port. */
void carhw_bus_frame(char *out, unsigned id, uint16_t us, uint16_t travel) {
    out[0] = '#';
    out[1] = (char)('0' + id / 100u);
    out[2] = (char)('0' + (id / 10u) % 10u);
    out[3] = (char)('0' + id % 10u);
    out[4] = 'P';
    out[5] = (char)('0' + (us / 1000u) % 10u);
    out[6] = (char)('0' + (us / 100u) % 10u);
    out[7] = (char)('0' + (us / 10u) % 10u);
    out[8] = (char)('0' + us % 10u);
    out[9] = 'T';
    out[10] = (char)('0' + (travel / 1000u) % 10u);
    out[11] = (char)('0' + (travel / 100u) % 10u);
    out[12] = (char)('0' + (travel / 10u) % 10u);
    out[13] = (char)('0' + travel % 10u);
    out[14] = '!';
}

void carhw_bus_raw(const char *s, unsigned n) {
#if GIMBAL_MODE == 2 && GIMBAL_H1H3
    /* Explicit maintenance retains broadcast semantics on both ports. */
    gimbal_bus_maintenance(s, n);
#elif GIMBAL_MODE == 2
    u3_send(s, n);
#else
    (void)s; (void)n;
#endif
}

void carhw_init(void) {
#if GIMBAL_MODE == 2 && !GIMBAL_H1H3
    bus_head = bus_tail = bus_failed = 0;
#endif
    REG(RCC + 0x18) |= (1u << 11) | (1u << 2) | (1u << 3);   /* TIM1, IOPA, IOPB */
    REG(RCC + 0x1C) |= (1u << 1);                            /* TIM3 */
    level(PB, CAR_PB14, 0);
    mode(PB, CAR_PB14, 2);                                   /* launcher trigger */

#if GIMBAL_MODE == 2 && GIMBAL_H1H3
    gimbal_bus_init();
#elif GIMBAL_MODE == 2
    REG(RCC + 0x1C) |= (1u << 18);                           /* USART3 */
    level(PB, CAR_PB10, 1);
    mode(PB, CAR_PB10, 0xF);                                 /* single-wire bus: AF open drain */
    REG(U3 + 0x08) = 69;                                     /* 115200 @ 8 MHz (+0.2 %) */
    REG(U3 + 0x0C) = (1u << 13) | (1u << 3);                 /* UE | TE */
#else
    /* 1 MHz counter, 20 ms period, PWM mode 1 on both channels. */
    REG(TIM1 + 0x28) = 7; REG(TIM1 + 0x2C) = 19999;
    REG(TIM1 + 0x18) = 0x68;                                 /* OC1M=110, OC1PE */
    REG(TIM1 + 0x20) = 0x0001;                               /* CC1E */
    REG(TIM1 + 0x44) = 0x8000;                               /* BDTR: MOE */
    REG(TIM1 + 0x14) = 1; REG(TIM1) = 1;
    mode(PA, 8, 0xB);

    REG(TIM3 + 0x28) = 7; REG(TIM3 + 0x2C) = 19999;
    REG(TIM3 + 0x1C) = 0x68;                                 /* OC3M=110, OC3PE */
    REG(TIM3 + 0x20) = 0x0100;                               /* CC3E */
    REG(TIM3 + 0x14) = 1; REG(TIM3) = 1;
    mode(PB, 0, 0xB);
#endif
    level(PB, CAR_PB14, 0);
}

void gimbal_hw_set(uint8_t axis, int16_t deg10, uint16_t travel_ms) {
    uint16_t us = pulse_of(deg10);
#if GIMBAL_MODE == 2
    char frame[15];
    unsigned id = (axis == GIMBAL_HW_YAW) ? CAR_BUS_ID_YAW : CAR_BUS_ID_PITCH;
    if (travel_ms > 9999u) travel_ms = 9999u;
    carhw_bus_frame(frame, id, us, travel_ms);
#if GIMBAL_H1H3
    gimbal_bus_queue(axis, frame, 15);
#else
    u3_send(frame, 15);
#endif
#else
    if (axis == GIMBAL_HW_YAW) REG(TIM1 + 0x34) = us;
    else REG(TIM3 + 0x3C) = us;
    (void)travel_ms;
#endif
}

void shooter_hw_level(uint8_t on) {
    level(PB, CAR_PB14, on ? 1 : 0);
}
