/* 主控入口：只调度协议和输出；寄存器操作统一交给 board / carhw。 */
#include "app.h"
#include "board.h"

#ifndef CAR_EXT
#define CAR_EXT 0
#endif
#if CAR_EXT
#include "car.h"
#include "carhw.h"
#endif

void app_init(App *app) {
    App initial = {0};
    *app = initial;
    app->sent = BASE_FRAME;
    board_init();
#if CAR_EXT
    car_init();
#endif
}

/* 一帧一应答：保留原来的扩展优先路由与发送拥塞处理顺序。 */
static void receive_frame(App *app, uint32_t now) {
    if (app->sent != BASE_FRAME) {
        base_drop(&app->base);
        app->sent = BASE_FRAME;
    }
#if CAR_EXT
    else if (car_route(&app->base, app->reader.data, now, app->reply)) {
        app->sent = 0;
    }
#endif
    else if (base_receive(&app->base, app->reader.data, now, app->reply)) {
        app->sent = 0;
#if CAR_EXT
        if (app->reader.data[3] == 'S' || app->reader.data[3] == 'H') car_lock();
#endif
    }
}

static void receive_byte(App *app, uint32_t now, uint32_t status) {
    if (status & (BOARD_UART_RX_READY | BOARD_UART_ERROR)) {
        /* 必须读 DR：与之前读取 SR 配合，清除 STM32 的串口错误标志。 */
        char byte = board_uart_read();
        if (status & BOARD_UART_ERROR) {
            app->reader.used = 0;
            base_drop(&app->base);
            app->sent = BASE_FRAME;
#if CAR_EXT
            car_lock();
#endif
        } else {
            if ((uint32_t)(now - app->last_byte_ms) > 60u) app->reader.used = 0;
            app->last_byte_ms = now;
            if (base_byte(&app->reader, byte)) receive_frame(app, now);
        }
    }
}

/* 每次循环只接收/发送至多一个字节，避免阻塞云台、机构和超时保护。 */
void app_step(App *app) {
    uint32_t now = board_millis();
    uint32_t status = board_uart_status();
    base_tick(&app->base, now);
#if CAR_EXT
    car_tick(&app->base, now);
    carhw_tick();
    if (carhw_fault()) {
        base_drop(&app->base);
        car_lock();
        app->sent = BASE_FRAME;
    }
#endif
    receive_byte(app, now, status);
    if (now != app->last_output_ms) board_watchdog_feed();
    if (now != app->last_output_ms) {
        board_outputs(&app->base, now);
        app->last_output_ms = now;
    }
    if (app->sent < BASE_FRAME && (board_uart_status() & BOARD_UART_TX_READY)) {
        board_uart_write((uint8_t)app->reply[app->sent++]);
    }
}

int main(void) {
    App app;
    app_init(&app);
    for (;;) app_step(&app);
}
