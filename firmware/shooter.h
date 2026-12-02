#ifndef SHOOTER_H
#define SHOOTER_H
#include <stdint.h>
/*
 * Water-ball launcher trigger logic. One digital output, no PWM: the MOSFET
 * module (high-level trigger) only needs a steady level while a shot is running.
 *
 * The state machine keeps the three things that actually break gearboxes out:
 * no endless on-time, no back-to-back shots faster than the gearbox can cycle,
 * and a total on-time budget so a stuck trigger cannot cook the motor.
 */
enum {
    SHOOTER_SHOT_MS = 70,        /* one ball leaves in this window */
    SHOOTER_GAP_MS = 90,         /* gearbox recovery between burst rounds */
    SHOOTER_COOLDOWN_MS = 400,   /* forced rest after a burst or a single */
    SHOOTER_MAX_ON_MS = 3000,    /* hard ceiling for any single on-phase */
    SHOOTER_WINDOW_MS = 5000,    /* sliding budget window */
    SHOOTER_BUDGET_MS = 1800,    /* on-time allowed inside that window */
    SHOOTER_BURST_MAX = 3
};

void shooter_init(void);
/* 0 = stop now, 1 = one round, up to SHOOTER_BURST_MAX rounds. */
uint8_t shooter_fire(uint8_t rounds);
void shooter_stop(void);
void shooter_tick(uint32_t now);
uint8_t shooter_busy(void);
uint16_t shooter_count(void);
#endif
