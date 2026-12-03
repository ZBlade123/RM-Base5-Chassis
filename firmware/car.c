#include "car.h"
#include "gimbal.h"
#include "shooter.h"
#include "carhw.h"
#include <string.h>

/*
 * The chassis owns H/A/M/S and its own sequence counter. Everything below is a
 * new letter on the same envelope, so base.c never sees it and its rule
 * "seq must be the previous one plus one" is not disturbed: for the new letters
 * the seq + payload nibble carry a 12-bit value instead of a counter.
 */

static const char hex[] = "0123456789ABCDEF";
static uint8_t g_follow;   /* 0 = chassis frame, 1 = drive relative to the gimbal */

static int digit(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

/* Same CRC8 (poly 0x07, init 0, first 15 bytes) as base.c, kept local because
   base.c's copy is static and the chassis file is not to be edited. */
static uint8_t checksum(const char *p) {
    uint8_t c = 0;
    unsigned i, j;
    for (i = 0; i < 15; ++i) {
        c ^= (uint8_t)p[i];
        for (j = 0; j < 8; ++j) c = (uint8_t)((c << 1) ^ ((c & 128) ? 7 : 0));
    }
    return c;
}

/* cos(k degrees) in Q14 -- keeps the follow-mode rotation integer-only, so this
   bare-metal build needs no floating point library at all. */
static const int16_t cos_tab[91] = {
 16384, 16382, 16374, 16362, 16344, 16322, 16294, 16262,
 16225, 16182, 16135, 16083, 16026, 15964, 15897, 15826,
 15749, 15668, 15582, 15491, 15396, 15296, 15191, 15082,
 14968, 14849, 14726, 14598, 14466, 14330, 14189, 14044,
 13894, 13741, 13583, 13421, 13255, 13085, 12911, 12733,
 12551, 12365, 12176, 11982, 11786, 11585, 11381, 11174,
 10963, 10749, 10531, 10311, 10087,  9860,  9630,  9397,
  9162,  8923,  8682,  8438,  8192,  7943,  7692,  7438,
  7182,  6924,  6664,  6402,  6138,  5872,  5604,  5334,
  5063,  4790,  4516,  4240,  3964,  3686,  3406,  3126,
  2845,  2563,  2280,  1997,  1713,  1428,  1143,   857,
   572,   286,     0
};

static void sin_cos_deg(int deg, int32_t *sin_out, int32_t *cos_out)
{
    int d = deg % 360;
    int q;
    int32_t c, s;
    if (d < 0) { d += 360; }
    q = d / 90;
    d = d % 90;
    c = cos_tab[d];
    s = cos_tab[90 - d];
    switch (q) {
        case 1: *cos_out = -s; *sin_out = c; break;
        case 2: *cos_out = -c; *sin_out = -s; break;
        case 3: *cos_out = s;  *sin_out = -c; break;
        default: *cos_out = c; *sin_out = s; break;
    }
}

/* Follow mode: the stick means "away from the operator" relative to the gimbal
   heading instead of the chassis. CAR_FOLLOW_SIGN covers the gimbal direction. */
static void follow_rotate(int16_t *vx, int16_t *vy)
{
    int32_t s, c, x, y;
    int deg;
    if (!g_follow) return;
    deg = (((int)car_yaw10() - GIMBAL_CENTRE10) / 10) * CAR_FOLLOW_SIGN;
    sin_cos_deg(deg, &s, &c);
    x = *vx;
    y = *vy;
    *vx = (int16_t)((x * c - y * s) / 16384);
    *vy = (int16_t)((x * s + y * c) / 16384);
}
static uint16_t value_of(const char *f) {
    return (uint16_t)(((digit(f[12]) * 16 + digit(f[13])) * 16) + digit(f[14]));
}

static void reply_with(const char *request, char type, uint16_t value, char *rep) {
    uint8_t crc;
    memcpy(rep, request, BASE_FRAME);
    rep[3] = type;
    rep[12] = hex[(value >> 8) & 0x0F];
    rep[13] = hex[(value >> 4) & 0x0F];
    rep[14] = hex[value & 0x0F];
    rep[17] = '\n';
    crc = checksum(rep);
    rep[15] = hex[crc >> 4];
    rep[16] = hex[crc & 0x0F];
}

void car_init(void) {
    carhw_init();
    gimbal_init();
    shooter_init();
    gimbal_hw_set(GIMBAL_HW_YAW, gimbal_yaw10(), GIMBAL_TRAVEL_MS);
    gimbal_hw_set(GIMBAL_HW_PITCH, gimbal_pitch10(), GIMBAL_TRAVEL_MS);
    g_follow = 0;
}

void car_lock(void) {
    shooter_stop();
    gimbal_hold();
}

int16_t car_yaw10(void) { return gimbal_yaw10(); }
int16_t car_pitch10(void) { return gimbal_pitch10(); }
uint8_t car_shooter_busy(void) { return shooter_busy(); }

void car_tick(Base *base, uint32_t now) {
    if (!base->session || (uint32_t)(now - base->last_ms) >= CAR_LINK_MS) gimbal_hold();
    gimbal_tick(now);
    /* Check the lock before advancing the output state machine. */
    if (!base->session || !base->armed) shooter_stop();
    /* No fresh request for a whole chassis timeout: stop burning the gearbox. */
    else if (shooter_busy() && (uint32_t)(now - base->last_ms) >= CAR_LINK_MS)
        shooter_stop();
    else shooter_tick(now);
}

int car_route(Base *base, const char frame[BASE_FRAME], uint32_t now, char reply[BASE_FRAME]) {
    uint32_t session = 0;
    unsigned i;
    char type;
    uint16_t value;

    if (frame[0] != '~' || frame[1] != 'B' || frame[2] != '5' || frame[17] != '\n') return 0;
    for (i = 4; i <= 16; ++i) if (digit(frame[i]) < 0) return 0;
    if (checksum(frame) != (uint8_t)(digit(frame[15]) * 16 + digit(frame[16]))) return 0;

    type = frame[3];
    if (type == 'H' || type == 'A' || type == 'M' || type == 'S') return 0;  /* chassis */

    for (i = 4; i < 12; ++i) session = (session << 4) | (uint32_t)digit(frame[i]);
    if (!session || session != base->session) return 0;

    value = value_of(frame);
    /* Invalid requests must not extend the motion watchdog. */
    if (type != 'Y' && type != 'P' && type != 'X' && type != 'F' &&
        type != 'V' && type != 'Z' && type != 'G' && type != 'I' && type != 'Q') return 0;
    if ((type == 'F' && value > 2u) || (type == 'Q' && value > 9u) ||
        (type == 'X' && value != 0u) || (type == 'G' && value > 1u)) return 0;
    /* Any authenticated frame counts as a heartbeat: the analog drive streams
       nothing but V/Z, so the chassis watchdog must be fed from here as well. */
    base->last_ms = now;

    switch (type) {
    case 'Y':
        gimbal_set_yaw10((int16_t)value);
        reply_with(frame, 'y', (uint16_t)gimbal_target_yaw10(), reply);
        return 1;
    case 'P':
        gimbal_set_pitch10((int16_t)value);
        reply_with(frame, 'p', (uint16_t)gimbal_target_pitch10(), reply);
        return 1;
    case 'X':
        gimbal_centre();
        reply_with(frame, 'x', 0, reply);
        return 1;
    case 'F': {
        uint8_t rounds = 0;
        if (digit(frame[14]) == 1) rounds = 1;
        else if (digit(frame[14]) == 2) rounds = SHOOTER_BURST_MAX;
        if (!rounds) shooter_stop();
        else if (base->armed) { if (!shooter_fire(rounds)) rounds = 0; }
        else rounds = 0;                       /* locked chassis: refuse the shot */
        reply_with(frame, 'f', rounds, reply);
        return 1;
    }
    case 'V': {
        if (!base->armed) {              /* analog drive obeys the same lock as M */
            reply_with(frame, 'l', 0, reply);
            return 1;
        }
        /* Analog drive: 6 bits per axis, offset 31, 22*33+... = full deflection. */
        int vy_code = (int)(value & 0x3F);
        int vx_code = (int)((value >> 6) & 0x3F);
        int16_t vx = (int16_t)(((vx_code - 31) * BASE_AXIS_MAX) / 31);
        int16_t vy = (int16_t)(((vy_code - 31) * BASE_AXIS_MAX) / 31);
        follow_rotate(&vx, &vy);
        base_vector(base, vx, vy, base->wz);
        reply_with(frame, 'v', value, reply);
        return 1;
    }
    case 'Z': {
        if (!base->armed) {
            reply_with(frame, 'l', 0, reply);
            return 1;
        }
        int wz = (int)value - BASE_AXIS_MAX;
        base_vector(base, base->vx, base->vy, (int16_t)(wz < -BASE_AXIS_MAX ? -BASE_AXIS_MAX
                                                         : (wz > BASE_AXIS_MAX ? BASE_AXIS_MAX : wz)));
        reply_with(frame, 'z', (uint16_t)(base->wz + BASE_AXIS_MAX), reply);
        return 1;
    }
    case 'G': {
        g_follow = (uint8_t)(value ? 1u : 0u);
        reply_with(frame, 'g', g_follow, reply);
        return 1;
    }
    case 'I': {
        uint8_t id = (uint8_t)((value > 254u) ? 254u : value);
        gimbal_set_id(id);
        reply_with(frame, 'i', id, reply);
        return 1;
    }
    case 'Q':
        switch (digit(frame[14])) {
        case 1: reply_with(frame, 'j', (uint16_t)gimbal_yaw10(), reply); return 1;
        case 2: reply_with(frame, 'k', (uint16_t)gimbal_pitch10(), reply); return 1;
        case 3: reply_with(frame, 'l',
                    (uint16_t)((shooter_busy() ? 0x100 : 0) | (shooter_count() & 0xFF)),
                    reply); return 1;
        case 4: {
            int vx_code = (int)((base->vx * 31) / BASE_AXIS_MAX) + 31;
            int vy_code = (int)((base->vy * 31) / BASE_AXIS_MAX) + 31;
            if (vx_code < 0) { vx_code = 0; }
            if (vx_code > 63) { vx_code = 63; }
            if (vy_code < 0) { vy_code = 0; }
            if (vy_code > 63) { vy_code = 63; }
            reply_with(frame, 'm', (uint16_t)((vx_code << 6) | vy_code), reply);
            return 1;
        }
        case 5:
            reply_with(frame, 'n', (uint16_t)(base->wz + BASE_AXIS_MAX), reply);
            return 1;
        case 6:
            reply_with(frame, 'o', (uint16_t)((base->armed ? 0x100 : 0) | (base->session ? 1 : 0)), reply);
            return 1;
        case 7:
            reply_with(frame, 'g', g_follow, reply);
            return 1;
        case 8:
            /* Protocol revision 1 + gimbal + finite trigger. Low nibble is wiring mode. */
            reply_with(frame, 'c', (uint16_t)(0x130u | GIMBAL_MODE), reply);
            return 1;
        case 9:
            reply_with(frame, 'q', (uint16_t)(GIMBAL_H1H3 ? 1 : GIMBAL_MODE == 2 ? 2 : 3), reply);
            return 1;
        default:
            reply_with(frame, 'K',
                (uint16_t)((base->armed ? 0x10 : 0) | (base->direction & 0x0F)), reply);
            return 1;
        }
    default:
        return 0;
    }
}
