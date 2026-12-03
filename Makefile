CMAKE ?= cmake
OPENOCD ?= openocd
BUILD_DIR ?= build/arm-gcc
ifneq ($(or $(filter Windows_NT,$(OS)),$(findstring .exe,$(MAKE))),)
CMAKE_GENERATOR ?= MinGW Makefiles
else
CMAKE_GENERATOR ?= Unix Makefiles
endif

.PHONY: all configure build inspect
all: build

configure:
	$(CMAKE) -S . -B "$(BUILD_DIR)" -G "$(CMAKE_GENERATOR)" -DCMAKE_TOOLCHAIN_FILE=cmake/arm-none-eabi.cmake

build: configure
	$(CMAKE) -E env --unset=MAKEFLAGS --unset=MFLAGS $(CMAKE) --build "$(BUILD_DIR)" --parallel

# Read running target registers only. No halt, reset, flash, or motor writes.
inspect:
	$(OPENOCD) -f openocd/pcb1103-dap.cfg -f openocd/wheels-read.cfg
