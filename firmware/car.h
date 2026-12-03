#ifndef CAR_H
#define CAR_H
#include <stdint.h>
#include "base.h"
/*
 * Vehicle layer on top of the untouched chassis.
 *
 * The chassis keeps its four request types and its own state machine in base.c.
 * This layer only adds new request letters on the same 18-byte envelope, so the
 * motor driver, the PWM timing, the reversal guard and the 350 ms watchdog in
 * board.c / base.c are not touched at all.
 *
 *   ~B5 | letter | session(8 hex) | seq(2 hex) | payload(1 hex) | crc8(2 hex) | LF
 *
 * Chassis letters (unchanged, handled by base_receive):
 *   H  handshake, A  arm, M  move (0 stop, 1..6 directions), S  stop
 *
 * Vehicle letters (handled here):
 *   Y  set gimbal yaw    P  set gimbal pitch    X  gimbal to centre
 *   F  fire (0 stop, 1 single, 2 three-round burst)
 *   V  analog drive      (value = vx_code<<6 | vy_code, 6 bits each, 31 = centre)
 *   Z  analog rotation   (value = wz + 1000, so 1000 = no rotation)
 *   G  follow mode       (0 = chassis frame, 1 = drive relative to the gimbal)
 *   Q  query (0 chassis lock, 1 yaw, 2 pitch, 3 shooter,
 *             4 drive vector, 5 rotation, 6 armed+session, 7 follow,
 *             8 vehicle capability, 9 servo wiring: 1 H1H3, 2 H4, 3 PWM)
 *   I  bus servo id
 *
 * For the new letters the seq+payload nibble carry a 12-bit value (0..4095);
 * replies echo the letter in lower case and carry the accepted value the same
 * way. Chassis sequence numbering is left completely alone.
 */
enum { CAR_VALUE_MAX = 4095, CAR_LINK_MS = BASE_TIMEOUT_MS };
/* Flip to -1 when follow mode drives the wrong way on the real chassis. */
enum { CAR_FOLLOW_SIGN = 1 };

void car_init(void);
void car_tick(Base *base, uint32_t now);
/* Returns 1 when it produced a reply, 0 when the frame is not ours. */
int car_route(Base *base, const char frame[BASE_FRAME], uint32_t now, char reply[BASE_FRAME]);
/* Drop motion authority for the vehicle parts: shooter off, gimbal holds. */
void car_lock(void);

int16_t car_yaw10(void);
int16_t car_pitch10(void);
uint8_t car_shooter_busy(void);
#endif
