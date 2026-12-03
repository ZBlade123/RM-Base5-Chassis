#ifndef CARHW_H
#define CARHW_H
#include <stdint.h>
/*
 * Hardware edge of the vehicle layer, mirroring how base.c is split from board.c:
 * the logic files stay chip-independent, this file owns the registers.
 *
 * GIMBAL_MODE == 1  PWM servos   yaw PA8 (TIM1_CH1), pitch PB0 (TIM3_CH3)
 * GIMBAL_MODE == 2  bus servos, frames #idPpwmTtime!
 *   GIMBAL_H1H3=1: PCB1103 H1/PB0 yaw, H3/PB1 pitch (TIM3/DMA).
 *   GIMBAL_H1H3=0: legacy PB10 (USART3 TX, 115200).
 */
#ifndef GIMBAL_MODE
#define GIMBAL_MODE 2
#endif
#ifndef GIMBAL_H1H3
#define GIMBAL_H1H3 0
#endif
#if GIMBAL_MODE != 1 && GIMBAL_MODE != 2
#error GIMBAL_MODE must be 1 (PWM) or 2 (bus)
#endif
#if GIMBAL_H1H3 && GIMBAL_MODE != 2
#error H1 H3 bus wiring requires GIMBAL_MODE=2
#endif

enum {
    GIMBAL_HW_YAW = 0,
    GIMBAL_HW_PITCH = 1,
    CARHW_PULSE_MIN_US = 500,
    CARHW_PULSE_MAX_US = 2500
};

void carhw_init(void);
void carhw_tick(void);
uint8_t carhw_fault(void);
/* axis: GIMBAL_HW_YAW / GIMBAL_HW_PITCH, deg10: 0..1800, travel_ms: bus hint. */
void gimbal_hw_set(uint8_t axis, int16_t deg10, uint16_t travel_ms);
void shooter_hw_level(uint8_t on);
/* Fills 15 bytes with "#<id>P<pwm>T<time>!"; exported for the host test. */
void carhw_bus_frame(char *out, unsigned id, uint16_t us, uint16_t travel);
/* Raw bus text (servo ID change); no-op in PWM mode. */
void carhw_bus_raw(const char *s, unsigned n);
#endif
