/* Wire test firmware (Base5-Echo.hex)
 *
 * Purpose: prove the USART1 wire between the Bluetooth module and the MCU
 * without any framing, CRC, session or parser in the way.
 *
 *   - every byte received on PA10 is echoed back on PA9 within a few us
 *   - "ECHO\r\n" is sent once at boot, so a terminal that sees nothing at all
 *     still knows the chip is alive (or not)
 *
 * Nothing else is initialised: no PWM, no watchdog, no timer. If the echo
 * firmware does not echo, the fault is wiring / level / baud, not firmware.
 * Flash it, test, then flash release\Base5-Car-PCB1103.hex back.
 */

#include <stdint.h>

#define REG(a) (*(volatile uint32_t *)(a))

#define RCC_APB2ENR REG(0x40021018u)
#define GPIOA_CRH   REG(0x40010804u)
#define U1_SR       REG(0x40013800u)   /* status  */
#define U1_DR       REG(0x40013804u)   /* data    */
#define U1_BRR      REG(0x40013808u)   /* baud    */
#define U1_CR1      REG(0x4001380Cu)   /* control */

/* startup.s always references the SysTick vector, even here. */
void SysTick_Handler(void) { }

static void put(uint8_t c)
{
    while (!(U1_SR & (1u << 7))) { }   /* TXE */
    U1_DR = c;
}

int main(void)
{
    RCC_APB2ENR |= (1u << 2) | (1u << 14);          /* GPIOA + USART1 */
    GPIOA_CRH = (GPIOA_CRH & ~((0xFu << 4) | (0xFu << 8)))
              | (0xBu << 4)                          /* PA9  AF push-pull 50 MHz */
              | (0x4u << 8);                         /* PA10 floating input      */
    U1_BRR = 833u;                                   /* 9600 baud at 8 MHz HSI   */
    U1_CR1 = (1u << 13) | (1u << 3) | (1u << 2);     /* UE | TE | RE             */

    /* Boot banner: seeing these 6 bytes means MCU TX -> module RX is intact. */
    put('E'); put('C'); put('H'); put('O'); put('\r'); put('\n');

    for (;;) {
        if (U1_SR & (1u << 5)) {                     /* RXNE */
            uint32_t c = U1_DR & 0xFFu;
            put((uint8_t)c);                         /* echo straight back */
        }
    }
}
