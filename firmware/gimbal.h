#ifndef GIMBAL_H
#define GIMBAL_H
#include <stdint.h>
/*
 * Two-axis gimbal logic. No register access here: pulses go out through
 * gimbal_hw_set(), which carhw.c implements for either wiring style.
 *
 * Logical angles are tenths of a degree, centered on 900.
 * Legacy/PWM maps 0..1800 to 500..2500; H1H3 maps to a centered
 * 180 degree working span of the ZX20S configured in 270 degree mode.
 */
enum {
    GIMBAL_MIN10 = 0,
    GIMBAL_MAX10 = 1800,
    GIMBAL_CENTRE10 = 900,
    GIMBAL_PITCH_MIN10 = 200,
    GIMBAL_PITCH_MAX10 = 1600,
    GIMBAL_PITCH_CENTRE10 = 900,
    GIMBAL_SLEW10 = 60,          /* tenths of a degree per 20 ms tick */
    GIMBAL_TICK_MS = 20,
    GIMBAL_TRAVEL_MS = 200       /* time the servo is told to use */
};

void gimbal_init(void);
void gimbal_set_yaw10(int16_t deg10);
void gimbal_set_pitch10(int16_t deg10);
int16_t gimbal_yaw10(void);
int16_t gimbal_pitch10(void);
int16_t gimbal_target_yaw10(void);
int16_t gimbal_target_pitch10(void);
void gimbal_centre(void);
void gimbal_hold(void);
/* Bus servos leave the factory on ID 0; call once per servo with only that
   servo on the wire. No effect in PWM mode. */
void gimbal_set_id(uint8_t id);
void gimbal_tick(uint32_t now);
#endif
