#ifndef BOARD_H
#define BOARD_H

#include "base.h"

/* 板级边界：只有 board.c 接触底盘、蓝牙串口、时钟和看门狗寄存器。 */
enum {
    BOARD_UART_ERROR = 0x0F,
    BOARD_UART_RX_READY = 0x20,
    BOARD_UART_TX_READY = 0x80
};

void board_init(void);
uint32_t board_millis(void);
uint32_t board_uart_status(void);
char board_uart_read(void);
void board_uart_write(uint8_t byte);
void board_watchdog_feed(void);
void board_outputs(const Base *base, uint32_t now);

#endif
