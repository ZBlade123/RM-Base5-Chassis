#ifndef APP_H
#define APP_H

#include "base.h"

/* 主循环私有状态集中保存，便于在电脑中逐步执行并验证真实调度逻辑。 */
typedef struct {
    Base base;
    BaseReader reader;
    char reply[BASE_FRAME];
    unsigned sent;
    uint32_t last_output_ms;
    uint32_t last_byte_ms;
} App;

void app_init(App *app);
void app_step(App *app);

#endif
