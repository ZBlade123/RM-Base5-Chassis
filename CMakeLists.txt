cmake_minimum_required(VERSION 3.20)
project(RMBase5 C ASM)

set(CMAKE_C_STANDARD 99)
set(CMAKE_C_STANDARD_REQUIRED ON)
if(NOT CMAKE_C_COMPILER_ID STREQUAL "GNU" OR NOT CMAKE_SYSTEM_NAME STREQUAL "Generic")
    message(FATAL_ERROR "Configure with -DCMAKE_TOOLCHAIN_FILE=cmake/arm-none-eabi.cmake")
endif()

set(vehicle_sources
    firmware/startup_gcc.s firmware/app.c firmware/board.c firmware/base.c
    firmware/car.c firmware/carhw.c firmware/gimbal.c firmware/shooter.c)

function(add_vehicle name mode h1h3)
    add_executable(${name} ${vehicle_sources})
    if(h1h3)
        target_sources(${name} PRIVATE firmware/gimbal_bus.c)
    endif()
    set_target_properties(${name} PROPERTIES SUFFIX ".elf")
    target_include_directories(${name} PRIVATE firmware)
    target_compile_definitions(${name} PRIVATE RR_ALT=2 CAR_EXT=1 GIMBAL_MODE=${mode} GIMBAL_H1H3=${h1h3})
    target_compile_options(${name} PRIVATE -mcpu=cortex-m3 -mthumb -Os -g3
        -ffunction-sections -fdata-sections -Wall -Wextra -Werror)
    target_link_options(${name} PRIVATE -mcpu=cortex-m3 -mthumb -nostartfiles
        --specs=nano.specs --specs=nosys.specs
        "-T${CMAKE_SOURCE_DIR}/firmware/stm32f103c8.ld"
        -Wl,--gc-sections,--build-id=none,--print-memory-usage,-z,noexecstack
        "-Wl,-Map=${CMAKE_CURRENT_BINARY_DIR}/${name}.map")
    set_property(TARGET ${name} APPEND PROPERTY LINK_DEPENDS "${CMAKE_SOURCE_DIR}/firmware/stm32f103c8.ld")
    add_custom_command(TARGET ${name} POST_BUILD
        COMMAND "${CMAKE_OBJCOPY}" -O ihex "$<TARGET_FILE:${name}>" "${CMAKE_CURRENT_BINARY_DIR}/${name}.hex"
        COMMAND "${CMAKE_SIZE}" "$<TARGET_FILE:${name}>"
        VERBATIM)
endfunction()

add_vehicle(Base5-Car-PCB1103-H1H3 2 1)
add_vehicle(Base5-Car-PCB1103 2 0)
add_vehicle(Base5-Car-PCB1103-PWM 1 0)
