#ifndef BASE_H
#define BASE_H
#include <stdint.h>

enum { BASE_FRAME = 18, BASE_TIMEOUT_MS = 350, BASE_SPEED = 300 };
typedef struct {
    uint32_t session, last_ms;
    uint8_t sequence, armed, direction;
} Base;
typedef struct { char data[BASE_FRAME]; uint8_t used; } BaseReader;
/* Logical wheel order FL, RL, RR, FR. Positive means wheel forward. */
void base_wheels(uint8_t direction, int16_t wheel[4]);
void base_tick(Base *base, uint32_t now);
void base_drop(Base *base);
int base_receive(Base *base, const char frame[BASE_FRAME], uint32_t now, char reply[BASE_FRAME]);
int base_byte(BaseReader *reader, char byte);
#endif
