#ifndef BASE_H
#define BASE_H
#include <stdint.h>

enum {
    BASE_FRAME = 18,
    BASE_TIMEOUT_MS = 350,
    BASE_SPEED = 300,     /* fixed duty used by the seven discrete directions */
    BASE_DUTY_MAX = 999,  /* TIM2 ARR: 100 % of one PWM period */
    BASE_AXIS_MAX = 1000  /* analog joystick full deflection */
};
typedef struct {
    uint32_t session, last_ms;
    uint8_t sequence, armed, direction;
    int16_t vx, vy, wz;   /* analog demand: forward, left, counter-clockwise */
} Base;
typedef struct { char data[BASE_FRAME]; uint8_t used; } BaseReader;
/* Logical wheel order FL, RL, RR, FR. Positive means wheel forward. */
void base_wheels(uint8_t direction, int16_t wheel[4]);
/* Analog demand, each axis clamped to +-BASE_AXIS_MAX. Overrides direction. */
void base_vector(Base *base, int16_t vx, int16_t vy, int16_t wz);
/* Wheel duties for the current demand: discrete table or X-roller mix. */
void base_mix(const Base *base, int16_t wheel[4]);
void base_tick(Base *base, uint32_t now);
void base_drop(Base *base);
int base_receive(Base *base, const char frame[BASE_FRAME], uint32_t now, char reply[BASE_FRAME]);
int base_byte(BaseReader *reader, char byte);
#endif
