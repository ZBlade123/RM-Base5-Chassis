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
    assert(car_route(&b, req, 410, rep) == 1 && gimbal_target_pitch10() == 200);
    for (i = 0; i < 40; ++i) gimbal_tick(500u + 20u * i);
    assert(gimbal_pitch10() == 200);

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
    /* 16. analog drive: V carries 6 bits per axis with 31 as centre */
    {
        Base c;
        char r2[BASE_FRAME];
        int16_t w[4];
        memset(&c, 0, sizeof c);
        build(req, 'H', SESSION, 0);
        assert(base_receive(&c, req, 10, r2) == 1);
        /* a locked chassis must not be drivable through the analog letters */
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
        assert(car_route(&c, req, 15, r2) == 1 && r2[3] == 'l');
        assert(c.vx == 0 && c.vy == 0);
        build(req, 'A', SESSION, 0x010);                        /* seq 1, unlock */
        assert(base_receive(&c, req, 15, r2) == 1 && c.armed == 1);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));   /* vx = +1000 */
        assert(car_route(&c, req, 20, r2) == 1 && r2[3] == 'v');
        assert(c.vx == 1000 && c.vy == 0 && c.direction == 0);
        base_mix(&c, w);
        assert(w[0] == 999 && w[1] == 999 && w[2] == 999 && w[3] == 999);
        build(req, 'V', SESSION, (uint16_t)((31 << 6) | 62));   /* vy = +1000 (left) */
        assert(car_route(&c, req, 30, r2) == 1);
        base_mix(&c, w);
        assert(w[0] == -999 && w[1] == 999 && w[2] == -999 && w[3] == 999);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 62));   /* forward-left */
        assert(car_route(&c, req, 40, r2) == 1);
        base_mix(&c, w);
        assert(w[0] == 0 && w[1] == 999 && w[2] == 0 && w[3] == 999);   /* normalised */
        build(req, 'Z', SESSION, (uint16_t)(BASE_AXIS_MAX + 1000));     /* wz = +1000 */
        assert(car_route(&c, req, 50, r2) == 1 && r2[3] == 'z');
        assert(c.wz == 1000 && c.vx == 1000 && c.vy == 1000);
        base_mix(&c, w);
        assert(w[0] == -333 && w[1] == 333 && w[2] == 333 && w[3] == 999);   /* peak 3000 */
        build(req, 'V', SESSION, (uint16_t)((31 << 6) | 31));   /* stick centred */
        assert(car_route(&c, req, 60, r2) == 1);
        build(req, 'Z', SESSION, (uint16_t)BASE_AXIS_MAX);
        assert(car_route(&c, req, 70, r2) == 1);
        assert(c.vx == 0 && c.vy == 0 && c.wz == 0);
        base_mix(&c, w);
        assert(w[0] == 0 && w[1] == 0 && w[2] == 0 && w[3] == 0);
        /* the discrete table still wins when a direction is set */
        c.direction = 1;
        base_mix(&c, w);
        assert(w[0] == 300 && w[1] == 300 && w[2] == 300 && w[3] == 300);
        c.direction = 0;

        /* 17. analog echo and lock state */
        build(req, 'Q', SESSION, 4);
        assert(car_route(&c, req, 80, r2) == 1 && r2[3] == 'm');
        build(req, 'Q', SESSION, 5);
        assert(car_route(&c, req, 90, r2) == 1 && r2[3] == 'n');
        build(req, 'Q', SESSION, 6);
        assert(car_route(&c, req, 100, r2) == 1 && r2[3] == 'o');

        /* 18. an extension frame also feeds the chassis watchdog */
        {
            Base hb;
            memset(&hb, 0, sizeof hb);
            hb.session = SESSION; hb.armed = 1; hb.last_ms = 5000;
            build(req, 'Q', SESSION, 0);
            assert(car_route(&hb, req, 5200, r2) == 1);
            assert(hb.last_ms == 5200);
            base_tick(&hb, 5500);
            assert(hb.session == SESSION);          /* 300 ms: still alive */
            base_tick(&hb, 5560);
            assert(hb.session == 0);                /* 360 ms: dropped */
        }
        /* 19. base_receive() must not accept an analog frame (dispatch order) */
        {
            Base probe;
            memset(&probe, 0, sizeof probe);
            build(req, 'H', SESSION, 0);
            assert(base_receive(&probe, req, 10, r2) == 1);
            build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
            assert(base_receive(&probe, req, 20, r2) == 0);
            assert(probe.vx == 0);
        }
    }
    /* 20. follow mode: the same stick push is interpreted against the gimbal */
    {
        /* Independent scenario: earlier timeout tests deliberately froze the axes. */
        car_init();
        Base c;
        char r2[BASE_FRAME];
        int16_t w[4];
        uint32_t t;
        int i;
        memset(&c, 0, sizeof c);
        build(req, 'H', SESSION, 0);
        assert(base_receive(&c, req, 10, r2) == 1);
        build(req, 'A', SESSION, 0x010);                        /* seq 1, unlock */
        assert(base_receive(&c, req, 15, r2) == 1 && c.armed == 1);
        build(req, 'G', SESSION, 1);
        assert(car_route(&c, req, 20, r2) == 1 && r2[3] == 'g' && value_of(r2) == 1);
        build(req, 'Q', SESSION, 7);
        assert(car_route(&c, req, 30, r2) == 1 && r2[3] == 'g' && value_of(r2) == 1);
        /* gimbal straight ahead: follow changes nothing */
        build(req, 'Y', SESSION, 900);
        assert(car_route(&c, req, 40, r2) == 1);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
        assert(car_route(&c, req, 50, r2) == 1);
        assert(c.vx > 990 && c.vx <= 1000 && c.vy >= -1 && c.vy <= 1);
        /* gimbal 90 deg: forward becomes a sideways drive (900 -> 1800 takes 15 ticks) */
        t = 60;
        build(req, 'Y', SESSION, 1800);
        assert(car_route(&c, req, t, r2) == 1);
        for (i = 0; i < 15; ++i) { t += 20; car_tick(&c, t); }
        assert(car_yaw10() == 1800);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
        assert(car_route(&c, req, t, r2) == 1);
        assert(c.vx >= -2 && c.vx <= 2 && c.vy >= 990 && c.vy <= 1000);
        base_mix(&c, w);
        assert(w[0] == -999 && w[1] == 999 && w[2] == -999 && w[3] == 999);
        /* 45 deg: the push splits evenly */
        build(req, 'Y', SESSION, 1350);
        assert(car_route(&c, req, t, r2) == 1);
        for (i = 0; i < 8; ++i) { t += 20; car_tick(&c, t); }
        assert(car_yaw10() == 1350);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
        assert(car_route(&c, req, t, r2) == 1);
        assert(c.vx >= 700 && c.vx <= 712 && c.vy >= 700 && c.vy <= 712);
        /* follow off: back to the chassis frame */
        build(req, 'G', SESSION, 0);
        assert(car_route(&c, req, t, r2) == 1 && value_of(r2) == 0);
        build(req, 'V', SESSION, (uint16_t)((62 << 6) | 31));
        assert(car_route(&c, req, t, r2) == 1);
        assert(c.vx > 990 && c.vy >= -1 && c.vy <= 1);
    }
    printf("PASS: vehicle layer routing, analog drive, follow frame, watchdog, launcher timing\n");
    return 0;
}

