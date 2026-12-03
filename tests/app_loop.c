/* Exercise the real scheduler and protocol without a serial port or a board. */
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "board.h"
#include "carhw.h"

static uint32_t clock_ms, uart_status;
static char incoming;
static char transmitted[BASE_FRAME];
static unsigned tx_count, feeds, hardware_inits;
static uint8_t fault, trigger;
static int16_t wheels[4];

void board_init(void) { ++hardware_inits; }
uint32_t board_millis(void) { return clock_ms; }
uint32_t board_uart_status(void) { return uart_status; }
char board_uart_read(void) { uart_status &= ~BOARD_UART_RX_READY; return incoming; }
void board_uart_write(uint8_t byte) {
    assert(tx_count < BASE_FRAME);
    transmitted[tx_count++] = (char)byte;
}
void board_watchdog_feed(void) { ++feeds; }
void board_outputs(const Base *base, uint32_t now) { (void)now; base_mix(base, wheels); }
void carhw_init(void) { }
void carhw_tick(void) { }
uint8_t carhw_fault(void) { return fault; }
void gimbal_hw_set(uint8_t axis, int16_t angle, uint16_t travel) {
    (void)axis; (void)angle; (void)travel;
}
void shooter_hw_level(uint8_t on) { trigger = on; }
void carhw_bus_raw(const char *s, unsigned n) { (void)s; (void)n; }

#define main firmware_main_not_executed
#include "../firmware/app.c"
#undef main

static void make_frame(char *out, char op, unsigned value) {
    static const char hex[] = "0123456789ABCDEF";
    uint8_t crc = 0;
    unsigned i, bit;
    memcpy(out, "~B5H12345678000", 15);
    out[3] = op;
    out[12] = hex[(value >> 8) & 15];
    out[13] = hex[(value >> 4) & 15];
    out[14] = hex[value & 15];
    for (i = 0; i < 15; ++i) {
        crc ^= (uint8_t)out[i];
        for (bit = 0; bit < 8; ++bit) crc = (uint8_t)((crc << 1) ^ ((crc & 128) ? 7 : 0));
    }
    out[15] = hex[crc >> 4];
    out[16] = hex[crc & 15];
    out[17] = '\n';
}

static void send_request(App *app, char op, unsigned value, int tx_ready) {
    char request[BASE_FRAME];
    unsigned i;
    make_frame(request, op, value);
    tx_count = 0;
    for (i = 0; i < BASE_FRAME; ++i) {
        incoming = request[i];
        uart_status = BOARD_UART_RX_READY | (tx_ready ? BOARD_UART_TX_READY : 0);
        app_step(app);
    }
    if (tx_ready) {
        uart_status = BOARD_UART_TX_READY;
        for (i = 1; i < BASE_FRAME; ++i) app_step(app);
        assert(tx_count == BASE_FRAME);
    }
}

int main(void) {
    App app;
    char expected[BASE_FRAME];
    unsigned i, fed;
    app_init(&app);
    assert(hardware_inits == 1 && app.sent == BASE_FRAME && !app.base.armed);
    clock_ms = 1;
    send_request(&app, 'H', 0, 1);
    make_frame(expected, 'L', 0);
    assert(!memcmp(transmitted, expected, BASE_FRAME));
#if CAR_EXT
    send_request(&app, 'Q', 8, 1);
    make_frame(expected, 'c', 0x130 | GIMBAL_MODE);
    assert(!memcmp(transmitted, expected, BASE_FRAME));
#endif
    send_request(&app, 'A', 0x10, 1);
    send_request(&app, 'M', 0x21, 1);
    clock_ms = 2;
    app_step(&app);
    assert(app.base.armed && wheels[0] != 0);
#if CAR_EXT
    send_request(&app, 'F', 1, 1);
    clock_ms = 3;
    app_step(&app);
    assert(trigger);
#endif
    /* UART receive errors clear the session, output and partial frame. */
    incoming = '?';
    uart_status = BOARD_UART_ERROR;
    clock_ms = 4;
    app_step(&app);
    assert(!app.base.armed && !app.reader.used && app.sent == BASE_FRAME);
    assert(!trigger);
    for (i = 0; i < 4; ++i) assert(!wheels[i]);

    /* A new complete request cannot overwrite an unsent response. */
    send_request(&app, 'H', 0, 1);
    send_request(&app, 'A', 0x10, 0);
    assert(app.base.armed && app.sent == 0);
    send_request(&app, 'M', 0x21, 0);
    assert(!app.base.armed && app.sent == BASE_FRAME);

    /* Stale partial input cannot complete a frame after the byte timeout. */
    uart_status = BOARD_UART_RX_READY;
    incoming = '~';
    app_step(&app);
    assert(app.reader.used == 1);
    clock_ms += 61;
    incoming = 'B';
    uart_status = BOARD_UART_RX_READY;
    app_step(&app);
    assert(!app.reader.used);

    send_request(&app, 'H', 0, 1);
    send_request(&app, 'A', 0x10, 1);
    send_request(&app, 'M', 0x21, 1);
    clock_ms += BASE_TIMEOUT_MS + 1;
    app_step(&app);
    assert(!app.base.armed);
    for (i = 0; i < 4; ++i) assert(!wheels[i]);

    fed = feeds;
    app_step(&app);
    assert(feeds == fed);
    ++clock_ms;
    app_step(&app);
    assert(feeds == fed + 1);
#if CAR_EXT
    send_request(&app, 'H', 0, 1);
    send_request(&app, 'A', 0x10, 1);
    fault = 1;
    ++clock_ms;
    app_step(&app);
    assert(!app.base.armed && !trigger && app.sent == BASE_FRAME);
#endif
    puts("PASS: app scheduler, handshake, UART faults, TX overrun, partial input, timeout and watchdog");
    return 0;
}
