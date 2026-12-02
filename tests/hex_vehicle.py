"""Optional: execute both released ARM images with Unicorn, not a C rebuild.

Requires unicorn, intelhex and capstone. No device access, all MMIO stays in RAM.
"""
import collections
import struct
import re
import sys
from pathlib import Path
from capstone import Cs, CS_ARCH_ARM, CS_MODE_THUMB
from intelhex import IntelHex
from unicorn import Uc, UC_ARCH_ARM, UC_MODE_THUMB, UC_MODE_MCLASS, UC_HOOK_MEM_READ, UC_HOOK_MEM_WRITE
from unicorn.arm_const import UC_ARM_REG_SP, UC_ARM_REG_PC


def frame(op, value):
    data = bytearray(f"~B5{op}12345678{value:03X}".encode())
    crc = 0
    for byte in data:
        crc ^= byte
        for _ in range(8):
            crc = ((crc << 1) ^ (7 if crc & 128 else 0)) & 255
    return bytes(data) + f"{crc:02X}\n".encode()


def verify(path, mode):
    flash, uart, bus = 0x08000000, 0x40013800, 0x40004800
    ih = IntelHex(str(path))
    image = bytes(ih.tobinarray(start=flash, end=ih.maxaddr()))
    cpu = Uc(UC_ARCH_ARM, UC_MODE_THUMB | UC_MODE_MCLASS)
    for address, size in ((0, 0x10000), (flash, 0x10000), (0x20000000, 0x5000),
                          (0x40000000, 0x22000), (0xE000E000, 0x2000)):
        cpu.mem_map(address, size)
    cpu.mem_write(flash, image)
    cpu.mem_write(0, image)
    sp, pc = struct.unpack_from("<II", image)
    cpu.reg_write(UC_ARM_REG_SP, sp)
    rx, tx = collections.deque(), bytearray()
    bus_bytes = bytearray()
    trigger = [False]

    def read(uc, access, address, size, value, data):
        if address == uart:
            uc.mem_write(address, struct.pack("<I", 0x80 | (0x20 if rx else 0)))
        elif address == uart + 4 and rx:
            uc.mem_write(address, struct.pack("<I", rx.popleft()))
        elif address == bus:
            uc.mem_write(address, struct.pack("<I", 0x80))

    def write(uc, access, address, size, value, data):
        if address == uart + 4:
            tx.append(value & 255)
        elif address == bus + 4:
            bus_bytes.append(value & 255)
        elif address == 0x40010C10:
            if value & (1 << 14): trigger[0] = True
            if value & (1 << 30): trigger[0] = False

    cpu.hook_add(UC_HOOK_MEM_READ, read, begin=0x40000000, end=0x40021FFF)
    cpu.hook_add(UC_HOOK_MEM_WRITE, write, begin=0x40000000, end=0x40021FFF)
    cpu.emu_start(pc, 0, count=18000)
    tick_handler = struct.unpack_from("<I", image, 60)[0] & ~1
    instructions=list(Cs(CS_ARCH_ARM, CS_MODE_THUMB).disasm(image[tick_handler-flash:tick_handler-flash+10], tick_handler))
    first=instructions[0]
    assert first.mnemonic == "ldr" and "[pc, #" in first.op_str
    literal = ((tick_handler + 4) & ~3) + int(first.op_str.split("#")[1].split("]")[0], 0)
    tick_address = struct.unpack_from("<I", image, literal-flash)[0]
    # ARMCC can address ms relative to a shared static-data base, not directly.
    access=re.search(r'\[r0(?:, #(0x[0-9a-f]+|[0-9]+))?\]',instructions[1].op_str)
    assert instructions[1].mnemonic=='ldr' and access
    tick_address+=int(access.group(1),0) if access.group(1) else 0
    assert 0x20000000 <= tick_address < 0x20005000

    def step(ms):
        cpu.mem_write(tick_address, struct.pack("<I", ms))
        cpu.emu_start(cpu.reg_read(UC_ARM_REG_PC) | 1, 0, count=14000)

    def exchange(ms, op, value, letter, expected):
        # Advance idle time before making the first byte visible; otherwise a
        # cached previous-loop timestamp can create an artificial >60 ms gap.
        step(ms)
        tx.clear()
        rx.extend(frame(op, value))
        step(ms)
        assert bytes(tx) == frame(letter, expected), (path.name, op, ms, bytes(tx))

    exchange(1, 'H', 0, 'L', 0)
    exchange(2, 'Q', 8, 'c', 0x130 | mode)
    for i in range(1, 46): exchange(i*90, 'M', i << 4, 'L', i << 4)
    exchange(4051, 'Y', 1200, 'y', 1200)
    exchange(4052, 'P', 1100, 'p', 1100)
    step(4075)
    if mode == 2: assert b'#001P' in bus_bytes and b'#002P' in bus_bytes
    exchange(4080, 'A', 46 << 4, 'R', 46 << 4)
    exchange(4081, 'F', 1, 'f', 1)
    step(4082)
    assert trigger[0]
    exchange(4090, 'S', 47 << 4, 'L', 47 << 4)
    assert not trigger[0]
    assert all(struct.unpack('<I', cpu.mem_read(0x40000034+i*4, 4))[0] == 0 for i in range(4))
    exchange(4100, 'A', 48 << 4, 'R', 48 << 4)
    for i, speed in enumerate(range(0,101,5)):
        packed = ((31+speed*31//100) << 6) | 31
        exchange(4101+i*3, 'V', packed, 'v', packed)
        step(4102+i*3)
        duties=[struct.unpack('<I',cpu.mem_read(0x40000034+j*4,4))[0] for j in range(4)]
        assert max(duties) <= 999*speed/100, (speed,duties)
    exchange(4180,'V',(31<<6)|31,'v',(31<<6)|31)
    exchange(4190,'Z',600,'z',600)
    step(4265) # Driver applies on the next tick, with its 70 ms reversal guard.
    assert any(struct.unpack('<I',cpu.mem_read(0x40000034+j*4,4))[0]>0 for j in range(4))
    exchange(4266,'Z',1000,'z',1000)
    step(4267)
    assert all(struct.unpack('<I',cpu.mem_read(0x40000034+j*4,4))[0]==0 for j in range(4))
    exchange(4270,'S',49<<4,'L',49<<4)
    print(f'PASS: {path.name}: ARM image, 45 keep-alives, gimbal/trigger/stop, joystick PWM 0-100%, rotation/release')


if __name__ == '__main__':
    directory = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[1] / 'release'
    verify(directory / 'Base5-Car-PCB1103.hex', 2)
    verify(directory / 'Base5-Car-PCB1103-PWM.hex', 1)
