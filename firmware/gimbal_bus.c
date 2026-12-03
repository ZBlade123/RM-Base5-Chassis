/* TIM3 update -> DMA1 channel 3 -> GPIOB BSRR.
   Emits two 115200 8N1 streams without per-bit interrupts or busy waiting.
   RM0008 DMA1 mapping: TIM3_UP is channel 3; no other DMA request is enabled. */
#include "carhw.h"
#if GIMBAL_H1H3 && GIMBAL_MODE == 2
#include "gimbal_bus.h"

#ifndef REG
#define REG(a) (*(volatile uint32_t *)(a))
#endif
#define BUS_RCC   0x40021000u
#define BUS_GPIO  0x40010C00u
#define BUS_TIMER 0x40000400u
#define BUS_DMA   0x40020000u
#define BUS_CH3   (BUS_DMA + 0x30u)

enum { BUS_BYTES = 15, BUS_WORDS = BUS_BYTES * 10 + 1, BUS_STALL_MS = 10 };
static uint32_t wave[BUS_WORDS];
static char pending_frame[2][BUS_BYTES];
static char maintenance_frame[BUS_BYTES];
static uint8_t maintenance_length;
static uint8_t pending_length[2], pending, active, failed;
static uint32_t started_ms;

static void bus_stop(void) {
    REG(BUS_TIMER) = 0;
    REG(BUS_TIMER + 0x0C) = 0;
    REG(BUS_CH3) = 0;
    REG(BUS_DMA + 4) = 15u << 8;
    REG(BUS_GPIO + 0x10) = 3u; /* release both open-drain lines */
    active = 0;
}

static void bus_fail(void) {
    bus_stop();
    pending = 0;
    maintenance_length = 0;
    failed = 1;
}

void gimbal_bus_init(void) {
    REG(BUS_RCC + 0x14) |= 1u;       /* DMA1 */
    REG(BUS_RCC + 0x18) |= 1u << 3; /* GPIOB */
    REG(BUS_RCC + 0x1C) |= 1u << 1; /* TIM3, separate from chassis TIM2 */
    pending = active = failed = 0;
    maintenance_length = 0;
    bus_stop();
    /* Preload idle before enabling outputs; preserve PB2..PB7 motor pins. */
    REG(BUS_GPIO) = (REG(BUS_GPIO) & ~255u) | 0x77u;
    REG(BUS_TIMER + 0x28) = 0;
    REG(BUS_TIMER + 0x2C) = 68;
    REG(BUS_TIMER + 0x14) = 1;
    REG(BUS_TIMER + 0x10) = 0;
}

/* Latest target wins only in the pending copy. DMA's active wave is immutable. */
void gimbal_bus_queue(uint8_t axis, const char *frame, unsigned length) {
    unsigned i;
    if (axis > 1 || !length || length > BUS_BYTES) {
        bus_fail();
        return;
    }
    for (i = 0; i < length; ++i) pending_frame[axis][i] = frame[i];
    pending_length[axis] = (uint8_t)length;
    pending |= (uint8_t)(1u << axis);
}

/* ID maintenance is a command, not a coalescible target. Keep it separate. */
void gimbal_bus_maintenance(const char *frame, unsigned length) {
    unsigned i;
    if (!length || length > BUS_BYTES || maintenance_length) {
        bus_fail();
        return;
    }
    for (i = 0; i < length; ++i) maintenance_frame[i] = frame[i];
    maintenance_length = (uint8_t)length;
}

void gimbal_bus_tick(uint32_t now) {
    unsigned byte, bit, index = 0;
    uint8_t sending;
    const char *frames[2];
    unsigned lengths[2];
    if (active) {
        if (REG(BUS_DMA) & (1u << 11)) { /* TEIF3 */
            bus_fail();
            return;
        }
        if (REG(BUS_CH3 + 4) == 0) bus_stop();
        else {
            if ((uint32_t)(now - started_ms) >= BUS_STALL_MS) bus_fail();
            return;
        }
    }
    if (failed || (!pending && !maintenance_length)) return;
    if (maintenance_length) {
        sending = 3;
        frames[0] = frames[1] = maintenance_frame;
        lengths[0] = lengths[1] = maintenance_length;
        maintenance_length = 0;
    } else {
        sending = pending;
        pending = 0;
        frames[0] = pending_frame[0];
        frames[1] = pending_frame[1];
        lengths[0] = pending_length[0];
        lengths[1] = pending_length[1];
    }
    for (byte = 0; byte < BUS_BYTES; ++byte) {
        uint16_t yaw = ((sending & 1u) && byte < lengths[0])
            ? (uint16_t)(((uint16_t)(uint8_t)frames[0][byte] << 1) | 0x200u) : 0x3FFu;
        uint16_t pitch = ((sending & 2u) && byte < lengths[1])
            ? (uint16_t)(((uint16_t)(uint8_t)frames[1][byte] << 1) | 0x200u) : 0x3FFu;
        for (bit = 0; bit < 10; ++bit) {
            uint32_t high = (yaw & 1u) | ((pitch & 1u) << 1);
            wave[index++] = high | ((3u ^ high) << 16);
            yaw >>= 1;
            pitch >>= 1;
        }
    }
    wave[index] = 3u; /* explicit final idle after the last stop bit */
    REG(BUS_TIMER) = 0;
    REG(BUS_TIMER + 0x24) = 0;
    REG(BUS_TIMER + 0x10) = 0;
    REG(BUS_DMA + 4) = 15u << 8;
    REG(BUS_CH3 + 4) = BUS_WORDS;
    REG(BUS_CH3 + 8) = BUS_GPIO + 0x10;
    REG(BUS_CH3 + 12) = (uint32_t)(uintptr_t)wave;
    /* Very high priority, 32-bit memory/peripheral, memory increment, M->P. */
    REG(BUS_CH3) = (3u << 12) | (2u << 10) | (2u << 8) | (1u << 7) | (1u << 4) | 1u;
    started_ms = now;
    active = 1;
    REG(BUS_TIMER + 0x0C) = 1u << 8; /* UDE */
    REG(BUS_TIMER) = 1u;            /* CEN */
}

uint8_t gimbal_bus_fault(void) {
    uint8_t result = failed;
    failed = 0;
    return result;
}
#endif
