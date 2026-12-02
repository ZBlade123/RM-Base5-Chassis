#include "shooter.h"
#include "carhw.h"

enum { ST_IDLE = 0, ST_ON = 1, ST_GAP = 2, ST_COOL = 3 };

static uint8_t state, rounds_left;
static uint32_t phase_ms;      /* when the current phase began */
static uint32_t tick_ms;       /* previous tick, for on-time accounting */
static uint32_t window_ms;     /* start of the duty window */
static uint32_t on_ms;         /* on-time inside the window */
static uint16_t count;

static void begin_round(uint32_t now) {
    if (on_ms + SHOOTER_SHOT_MS > SHOOTER_BUDGET_MS) {
        /* Budget spent: rest until the window rolls over. */
        state = ST_COOL;
        phase_ms = now;
        return;
    }
    state = ST_ON;
    phase_ms = now;
    tick_ms = now;
    if (rounds_left) --rounds_left;
    ++count;
    shooter_hw_level(1);
}

void shooter_init(void) {
    state = ST_IDLE;
    rounds_left = 0;
    phase_ms = tick_ms = window_ms = on_ms = 0;
    count = 0;
    shooter_hw_level(0);
}

uint8_t shooter_fire(uint8_t rounds) {
    if (!rounds) { shooter_stop(); return 1; }
    if (rounds > SHOOTER_BURST_MAX) rounds = SHOOTER_BURST_MAX;
    /* A request while busy is ignored: the gearbox is already cycling. */
    if (state != ST_IDLE || rounds_left) return 0;
    rounds_left = rounds;
    return 1;
}

void shooter_stop(void) {
    shooter_hw_level(0);
    state = ST_IDLE;
    rounds_left = 0;
}

uint8_t shooter_busy(void) { return (uint8_t)(state != ST_IDLE || rounds_left); }
uint16_t shooter_count(void) { return count; }

void shooter_tick(uint32_t now) {
    uint32_t elapsed;

    if ((uint32_t)(now - window_ms) >= SHOOTER_WINDOW_MS) {
        window_ms = now;
        on_ms = 0;
    }

    switch (state) {
    case ST_ON:
        on_ms += (uint32_t)(now - tick_ms);
        tick_ms = now;
        elapsed = (uint32_t)(now - phase_ms);
        if (elapsed >= SHOOTER_SHOT_MS || elapsed >= SHOOTER_MAX_ON_MS) {
            shooter_hw_level(0);
            if (rounds_left) { state = ST_GAP; phase_ms = now; }
            else { state = ST_COOL; phase_ms = now; }
        }
        break;
    case ST_GAP:
        if ((uint32_t)(now - phase_ms) >= SHOOTER_GAP_MS) begin_round(now);
        break;
    case ST_COOL:
        if ((uint32_t)(now - phase_ms) >= SHOOTER_COOLDOWN_MS) state = ST_IDLE;
        break;
    default:
        if (rounds_left) begin_round(now);
        break;
    }
}
