#include "base.h"
#include <string.h>

static const char hex[] = "0123456789ABCDEF";
static int digit(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}
static uint8_t checksum(const char *p) {
    uint8_t c = 0;
    unsigned i, j;
    for (i = 0; i < 15; ++i) {
        c ^= (uint8_t)p[i];
        for (j = 0; j < 8; ++j) c = (uint8_t)((c << 1) ^ ((c & 128) ? 7 : 0));
    }
    return c;
}
void base_drop(Base *b) { b->session = 0; b->armed = 0; b->direction = 0; b->vx = 0; b->vy = 0; b->wz = 0; }
void base_tick(Base *b, uint32_t now) {
    if (b->armed && (uint32_t)(now - b->last_ms) >= BASE_TIMEOUT_MS) base_drop(b);
}
int base_byte(BaseReader *r, char c) {
    if (c == '~') { r->used = 0; r->data[r->used++] = c; return 0; }
    if (!r->used) return 0;
    r->data[r->used++] = c;
    if (r->used == BASE_FRAME || c == '\n') {
        int complete = r->used == BASE_FRAME && c == '\n';
        r->used = 0;
        return complete;
    }
    return 0;
}
int base_receive(Base *b, const char f[BASE_FRAME], uint32_t now, char rep[BASE_FRAME]) {
    uint32_t session = 0;
    unsigned i;
    uint8_t seq, dir, crc;
    base_tick(b, now);
    if (f[0]!='~' || f[1]!='B' || f[2]!='5' || f[17]!='\n') return 0;
    for (i=4; i<=16; ++i) if (digit(f[i])<0) return 0;
    if (checksum(f) != (digit(f[15])*16 + digit(f[16]))) return 0;
    for (i=4; i<12; ++i) session = (session << 4) | (uint32_t)digit(f[i]);
    if (!session) return 0;
    seq = (uint8_t)(digit(f[12])*16 + digit(f[13]));
    dir = (uint8_t)digit(f[14]);
    if (f[3] == 'H' && dir == 0) {
        base_drop(b); b->session = session;
    } else {
        if (session != b->session || seq != (uint8_t)(b->sequence + 1)) return 0;
        switch (f[3]) {
        case 'S': if (dir) return 0; b->armed = 0; b->direction = 0; b->vx = b->vy = b->wz = 0; break;
        case 'A': if (dir || b->armed) return 0; b->armed = 1; b->direction = 0; break;
        case 'M': if (dir > 6 || (dir && !b->armed)) return 0; b->direction = dir; b->vx = b->vy = b->wz = 0; break;
        default: return 0;
        }
    }
    b->sequence = seq; b->last_ms = now;
    memcpy(rep, f, BASE_FRAME);
    rep[3] = b->armed ? 'R' : 'L'; rep[14] = hex[b->direction];
    crc = checksum(rep); rep[15] = hex[crc >> 4]; rep[16] = hex[crc & 15];
    return 1;
}
void base_wheels(uint8_t dir, int16_t wheel[4]) {
    /* X roller layout, vehicle forward/left and counterclockwise positive. */
    static const int8_t signs[7][4] = {
        {0,0,0,0}, {1,1,1,1}, {-1,-1,-1,-1}, {-1,1,-1,1},
        {1,-1,1,-1}, {-1,-1,1,1}, {1,1,-1,-1}
    };
    unsigned i;
    if (dir > 6) dir = 0;
    for (i=0; i<4; ++i) wheel[i] = (int16_t)(BASE_SPEED * signs[dir][i]);
}

static int16_t clamp_axis(int32_t v) {
    if (v > BASE_AXIS_MAX) return (int16_t)BASE_AXIS_MAX;
    if (v < -BASE_AXIS_MAX) return (int16_t)-BASE_AXIS_MAX;
    return (int16_t)v;
}
void base_vector(Base *b, int16_t vx, int16_t vy, int16_t wz) {
    b->vx = clamp_axis(vx); b->vy = clamp_axis(vy); b->wz = clamp_axis(wz);
    if (b->vx || b->vy || b->wz) b->direction = 0;   /* analog mode wins */
}
void base_mix(const Base *b, int16_t wheel[4]) {
    /* X-roller layout, wheel order FL, RL, RR, FR. */
    int32_t w[4], peak = 0;
    unsigned i;
    if (b->direction || (!b->vx && !b->vy && !b->wz)) { base_wheels(b->direction, wheel); return; }
    w[0] = (int32_t)b->vx - b->vy - b->wz;
    w[1] = (int32_t)b->vx + b->vy - b->wz;
    w[2] = (int32_t)b->vx - b->vy + b->wz;
    w[3] = (int32_t)b->vx + b->vy + b->wz;
    for (i = 0; i < 4; ++i) {
        int32_t a = w[i] < 0 ? -w[i] : w[i];
        if (a > peak) peak = a;
    }
    /* Normalise: the fastest wheel reaches full duty, so diagonals keep their
       direction instead of being clipped into a curve. */
    for (i = 0; i < 4; ++i) {
        if (peak > BASE_AXIS_MAX) wheel[i] = (int16_t)(w[i] * BASE_DUTY_MAX / peak);
        else wheel[i] = (int16_t)(w[i] * BASE_DUTY_MAX / BASE_AXIS_MAX);
    }
}
