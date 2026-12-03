#ifndef GIMBAL_BUS_H
#define GIMBAL_BUS_H

#include <stdint.h>

/* PCB1103: H1/PB0 = yaw, H3/PB1 = pitch. One servo per independent bus. */
void gimbal_bus_init(void);
void gimbal_bus_queue(uint8_t axis, const char *frame, unsigned length);
void gimbal_bus_maintenance(const char *frame, unsigned length);
void gimbal_bus_tick(uint32_t now);
uint8_t gimbal_bus_fault(void);

#endif
