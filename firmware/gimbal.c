#include "gimbal.h"
#include "carhw.h"

static int16_t yaw_now, pitch_now;      /* what we have already sent out */
static int16_t yaw_aim, pitch_aim;      /* what the operator asked for */
static uint32_t last_ms;

static int16_t clamp(int16_t v, int16_t lo, int16_t hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

/* Move one axis towards its target by at most GIMBAL_SLEW10. */
static int16_t slew(int16_t now, int16_t aim, uint8_t axis) {
    int16_t step;
    if (now == aim) return now;
    if (aim > now) {
        step = (int16_t)(aim - now);
        if (step > GIMBAL_SLEW10) step = GIMBAL_SLEW10;
        now = (int16_t)(now + step);
    } else {
        step = (int16_t)(now - aim);
        if (step > GIMBAL_SLEW10) step = GIMBAL_SLEW10;
        now = (int16_t)(now - step);
    }
    gimbal_hw_set(axis, now, GIMBAL_TRAVEL_MS);
    return now;
}

void gimbal_init(void) {
    yaw_now = GIMBAL_CENTRE10;
    pitch_now = GIMBAL_PITCH_CENTRE10;
    yaw_aim = GIMBAL_CENTRE10;
    pitch_aim = GIMBAL_PITCH_CENTRE10;
    last_ms = 0;
}

void gimbal_set_yaw10(int16_t deg10) {
    yaw_aim = clamp(deg10, GIMBAL_MIN10, GIMBAL_MAX10);
}

void gimbal_set_pitch10(int16_t deg10) {
    pitch_aim = clamp(deg10, GIMBAL_PITCH_MIN10, GIMBAL_PITCH_MAX10);
}

int16_t gimbal_yaw10(void) { return yaw_now; }
int16_t gimbal_pitch10(void) { return pitch_now; }
int16_t gimbal_target_yaw10(void) { return yaw_aim; }
int16_t gimbal_target_pitch10(void) { return pitch_aim; }

void gimbal_centre(void) {
    yaw_aim = GIMBAL_CENTRE10;
    pitch_aim = GIMBAL_PITCH_CENTRE10;
}

void gimbal_hold(void) {
    yaw_aim = yaw_now;
    pitch_aim = pitch_now;
}

/* Called every pass; the slew only advances on the 20 ms grid. */
void gimbal_tick(uint32_t now) {
    if ((uint32_t)(now - last_ms) < GIMBAL_TICK_MS) return;
    last_ms = now;
    yaw_now = slew(yaw_now, yaw_aim, 0);
    pitch_now = slew(pitch_now, pitch_aim, 1);
}

void gimbal_set_id(uint8_t id) {
    char s[11];
    if (id > 254u) id = 254u;
    s[0] = '#';
    s[1] = '2';
    s[2] = '5';
    s[3] = '5';
    s[4] = 'P';
    s[5] = 'I';
    s[6] = 'D';
    s[7] = (char)('0' + id / 100u);
    s[8] = (char)('0' + (id / 10u) % 10u);
    s[9] = (char)('0' + id % 10u);
    s[10] = '!';
    carhw_bus_raw(s, 11);
}
