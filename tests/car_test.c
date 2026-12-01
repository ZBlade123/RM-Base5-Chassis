/* Host test for the vehicle layer: routing, limits, slew, launcher timing.
   No chip, no serial port: the hardware edge (carhw.c) is replaced by doubles. */
#include "base.h"
#include "car.h"
#include "gimbal.h"
#include "shooter.h"
#include "carhw.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static const char H[] = "0123456789ABCDEF";
static uint8_t crc8(const char *p) {
    uint8_t c = 0;
    unsigned i, j;
    for (i = 0; i < 15; ++i) {
        c ^= (uint8_t)p[i];
        for (j = 0; j < 8; ++j) c = (uint8_t)((c << 1) ^ ((c & 128) ? 7 : 0));
    }
    return c;
}
static void build(char *f, char type, uint32_t session, uint16_t value) {
    unsigned i;
    uint8_t c;
    f[0] = '~'; f[1] = 'B'; f[2] = '5'; f[3] = type;
    for (i = 0; i < 8; ++i) f[4 + i] = H[(session >> (28 - 4 * i)) & 0xF];
    f[12] = H[(value >> 8) & 0xF];
    f[13] = H[(value >> 4) & 0xF];
    f[14] = H[value & 0xF];
    c = crc8(f);
    f[15] = H[c >> 4];
    f[16] = H[c & 0xF];
    f[17] = '\n';
}
static uint16_t value_of(const char *f) {
    unsigned v = 0;
    unsigned i;
    for (i = 12; i <= 14; ++i) {
        char c = f[i];
        unsigned d = (c <= '9') ? (unsigned)(c - '0') : (unsigned)(c - 'A' + 10);
        v = v * 16 + d;
    }
    return (uint16_t)v;
}

/* --- hardware doubles ---------------------------------------------------- */
static unsigned hw_calls, hw_axis;
static int16_t hw_deg10;
static uint8_t shot_level;
void carhw_init(void) { }
void gimbal_hw_set(uint8_t axis, int16_t deg10, uint16_t travel_ms) {
    (void)travel_ms;
    hw_calls++; hw_axis = axis; hw_deg10 = deg10;
}
void shooter_hw_level(uint8_t on) { shot_level = on; }
void carhw_bus_frame(char *out, unsigned id, uint16_t us, uint16_t travel) {
    (void)id; (void)us; (void)travel; out[0] = 0;
}
static char bus_text[16];
static unsigned bus_len;
void carhw_bus_raw(const char *s, unsigned n) {
    unsigned i;
    bus_len = (n > 15u) ? 15u : n;
    for (i = 0; i < bus_len; ++i) bus_text[i] = s[i];
    bus_text[bus_len] = 0;
}

static const uint32_t SESSION = 0x12345678u;

int main(void) {
    Base b;
    char req[BASE_FRAME], rep[BASE_FRAME];
    unsigned i;
    uint32_t t;

    memset(&b, 0, sizeof b);
    car_init();

    /* 1. handshake through the untouched chassis parser */
    build(req, 'H', SESSION, 0);
    assert(base_receive(&b, req, 10, rep) == 1);
    assert(b.session == SESSION);
    assert(rep[3] == 'L');

    /* 2. arm through the untouched chassis parser (seq must advance to 1) */
    build(req, 'A', SESSION, 16);
    assert(base_receive(&b, req, 20, rep) == 1);
    assert(b.armed == 1);

    /* 3. a chassis letter never reaches the vehicle layer */
    build(req, 'M', SESSION, 16 | 3);
    assert(car_route(&b, req, 30, rep) == 0);

    /* 4. envelope and session checks */
    build(req, 'Y', SESSION, 1200);
    req[16] = (req[16] == 'A') ? 'B' : 'A';            /* break the CRC */
    assert(car_route(&b, req, 40, rep) == 0);
    build(req, 'Y', SESSION + 1, 1200);                /* foreign session */
    assert(car_route(&b, req, 40, rep) == 0);

    /* 5. yaw reaches the target only through the 20 ms slew */
    build(req, 'Y', SESSION, 1200);
    assert(car_route(&b, req, 50, rep) == 1);
    assert(rep[3] == 'y' && value_of(rep) == 1200);
    assert(gimbal_target_yaw10() == 1200 && gimbal_yaw10() == 900);
    gimbal_tick(70);                                    /* +20 ms: one step */
    assert(gimbal_yaw10() == 960 && hw_axis == GIMBAL_HW_YAW && hw_deg10 == 960);
    for (i = 0; i < 10; ++i) gimbal_tick(90u + 20u * i);
    assert(gimbal_yaw10() == 1200);
    assert(hw_calls > 0);

    /* 6. limits clamp instead of wrapping */
    build(req, 'Y', SESSION, 4095);
    assert(car_route(&b, req, 400, rep) == 1 && gimbal_target_yaw10() == 1800);
    build(req, 'P', SESSION, 0);
    assert(car_route(&b, req, 410, rep) == 1 && gimbal_target_pitch10() == 0);
    for (i = 0; i < 40; ++i) gimbal_tick(500u + 20u * i);
    assert(gimbal_pitch10() == 0);

    /* 7. centre both axes */
    build(req, 'X', SESSION, 0);
    assert(car_route(&b, req, 1400, rep) == 1 && rep[3] == 'x');
    assert(gimbal_target_yaw10() == 900 && gimbal_target_pitch10() == 900);

    /* 8. firing needs the chassis to be armed */
    b.armed = 0;
    build(req, 'F', SESSION, 0x001);
    assert(car_route(&b, req, 1500, rep) == 1);
    assert(rep[3] == 'f' && value_of(rep) == 0 && !shooter_busy());
    b.armed = 1;

    /* 9. one round: level high for SHOOTER_SHOT_MS, then rest */
    build(req, 'F', SESSION, 0x001);
    assert(car_route(&b, req, 1600, rep) == 1 && value_of(rep) == 1);
    car_tick(&b, 1601);
    assert(shooter_busy() && shot_level == 1);
    car_tick(&b, 1601 + SHOOTER_SHOT_MS);
    assert(shot_level == 0);
    car_tick(&b, 1601 + SHOOTER_SHOT_MS + SHOOTER_COOLDOWN_MS);
    assert(!shooter_busy());

    /* 10. burst of three, counted by the module */
    {
        uint16_t before = shooter_count();
        build(req, 'F', SESSION, 0x002);
        assert(car_route(&b, req, 3000, rep) == 1 && value_of(rep) == 3);
        t = 3000;
        for (i = 0; i < 800; ++i) { t += 1; car_tick(&b, t); }
        assert(shooter_count() == (uint16_t)(before + 3));
        assert(!shooter_busy());
    }

    /* 11. no fresh request for a chassis timeout stops the launcher */
    build(req, 'F', SESSION, 0x001);
    assert(car_route(&b, req, 9000, rep) == 1);
    car_tick(&b, 9001);
    assert(shooter_busy());
    car_tick(&b, 9001 + CAR_LINK_MS);
    assert(!shooter_busy() && shot_level == 0);

    /* 12. servo ID broadcast goes out as #255PID<nnn>! */
    build(req, 'I', SESSION, 2);
    assert(car_route(&b, req, 9500, rep) == 1 && rep[3] == 'i' && value_of(rep) == 2);
    assert(bus_len == 11 && memcmp(bus_text, "#255PID002!", 11) == 0);
    build(req, 'I', SESSION, 300);                    /* clamped to 254 */
    assert(car_route(&b, req, 9501, rep) == 1 && memcmp(bus_text, "#255PID254!", 11) == 0);

    /* 13. queries report chassis lock state, angles and shooter */
    b.direction = 4;
    build(req, 'Q', SESSION, 0x000);
    assert(car_route(&b, req, 10000, rep) == 1 && rep[3] == 'K' && value_of(rep) == 0x14);
    build(req, 'Q', SESSION, 0x001);
    assert(car_yaw10() < 1800);                      /* centre already slewing back */
    assert(car_route(&b, req, 10001, rep) == 1 && rep[3] == 'j'
           && value_of(rep) == (uint16_t)car_yaw10());
    build(req, 'Q', SESSION, 0x002);
    assert(car_route(&b, req, 10002, rep) == 1 && rep[3] == 'k'
           && value_of(rep) == (uint16_t)car_pitch10());
    build(req, 'Q', SESSION, 0x003);
    assert(car_route(&b, req, 10003, rep) == 1 && rep[3] == 'l');

    /* 13. the chassis session drop switches the launcher off immediately */
    build(req, 'F', SESSION, 0x001);
    assert(car_route(&b, req, 11000, rep) == 1);
    car_tick(&b, 11001);
    assert(shooter_busy());
    b.session = 0;                                   /* what base_drop() does */
    car_tick(&b, 11002);
    assert(!shooter_busy() && shot_level == 0);

    /* 14. explicit lock */
    b.session = SESSION;
    build(req, 'F', SESSION, 0x001);
    car_route(&b, req, 12000, rep);
    car_tick(&b, 12001);
    assert(shooter_busy());
    car_lock();
    assert(!shooter_busy() && shot_level == 0);

    /* 15. ordering invariant: fed to base_receive() first, an extension letter with
       a stale sequence wipes the chassis session -- so board.c tries car_route()
       first. Keep this assertion as the reason that order exists. */
    {
        Base fresh;
        char rep2[BASE_FRAME];
        memset(&fresh, 0, sizeof fresh);
        build(req, 'H', SESSION, 0);
        assert(base_receive(&fresh, req, 10, rep2) == 1 && fresh.session == SESSION);
        build(req, 'Y', SESSION, 1200);        /* seq 0, but the chassis wants 1 */
        assert(car_route(&fresh, req, 20, rep2) == 1);
        assert(fresh.session == SESSION);      /* the vehicle layer leaves it alone */
        assert(base_receive(&fresh, req, 20, rep2) == 0);   /* the chassis parser no */
    }
    printf("PASS: vehicle layer routing, session guard, slew limits, launcher timing\n");
    return 0;
}