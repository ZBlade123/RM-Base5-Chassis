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
    bus_streams = [bytearray(), bytearray()]
    dma_fault = [False]
    gpio_b_levels = [0]

    def word(address):
        return struct.unpack('<I', cpu.mem_read(address, 4))[0]

    def complete_bus_dma(uc):
        # Model the peripheral transfer from the firmware's actual SRAM words.
        # This checks routing/framing, not analog levels or cycle-accurate timing.
        assert word(0x40020030) & 1
        assert word(0x40020034) == 151
        assert word(0x40020038) == 0x40010C10
        assert word(0x40000428) == 0 and word(0x4000042C) == 68
        assert word(0x40010C00) & 255 == 0x77
        if dma_fault[0]:
            uc.mem_write(0x40020000, struct.pack('<I', 1 << 11))
            return
        words = struct.unpack('<151I', uc.mem_read(word(0x4002003C), 151*4))
        assert words[-1] == 3
        assert all(not (w & ~0x00030003) for w in words)
        for pin in range(2):
            if words[0] & (1 << pin):
                assert all(w & (1 << pin) for w in words)
                continue
            for byte in range(15):
                bits = words[byte*10:byte*10+10]
                if bits[0] & (1 << pin):
                    assert all(w & (1 << pin) for w in words[byte*10:])
                    break
                assert bits[0] & (1 << (pin+16)) and bits[9] & (1 << pin)
                bus_streams[pin].append(sum((1 << bit) for bit in range(8) if bits[bit+1] & (1 << pin)))
        uc.mem_write(0x40020034, struct.pack('<I', 0))
        uc.mem_write(0x40020000, struct.pack('<I', 1 << 9))
        gpio_b_levels[0] |= 3  # final DMA word releases both bus lines
    trigger = [False]
    booting = [True]
    boot_power = []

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
            gpio_b_levels[0] = (gpio_b_levels[0] | (value & 65535)) & ~(value >> 16)
            if value & (1 << 14): trigger[0] = True
            if value & (1 << 30): trigger[0] = False
            if booting[0] and value & (1 << 14): boot_power.append(('trigger', value))
        elif address == 0x40020004:
            uc.mem_write(0x40020000, struct.pack('<I', word(0x40020000) & ~value))
        elif mode == 2 and address == 0x40000400 and value & 1 and word(0x4000040C) & (1 << 8):
            complete_bus_dma(uc)
        if booting[0] and address in (0x40000034, 0x40000038, 0x4000003C, 0x40000040) and value:
            boot_power.append(('wheel', address, value))

    cpu.hook_add(UC_HOOK_MEM_READ, read, begin=0x40000000, end=0x40021FFF)
    cpu.hook_add(UC_HOOK_MEM_WRITE, write, begin=0x40000000, end=0x40021FFF)
    cpu.emu_start(pc, 0, count=18000)
    booting[0] = False
    assert not boot_power, ('unexpected boot motor/trigger output', boot_power)
    assert not trigger[0]
    assert all(struct.unpack('<I', cpu.mem_read(0x40000034+i*4, 4))[0] == 0 for i in range(4))
    if mode == 2:
        h1h3 = word(0x40010C00) & 255 == 0x77
        if h1h3:
            assert all(b'#255P1500T0200!' in stream for stream in bus_streams)
            assert word(bus+0x0C) == 0
        else:
            assert b'#001P1500T0200!' in bus_bytes and b'#002P1500T0200!' in bus_bytes
    else:
        assert struct.unpack('<I', cpu.mem_read(0x40012C34, 4))[0] == 1500
        assert struct.unpack('<I', cpu.mem_read(0x4000043C, 4))[0] == 1500
    tick_handler = struct.unpack_from("<I", image, 60)[0] & ~1
    instructions=list(Cs(CS_ARCH_ARM, CS_MODE_THUMB).disasm(image[tick_handler-flash:tick_handler-flash+10], tick_handler))
    first=instructions[0]
    assert first.mnemonic == "ldr" and "[pc, #" in first.op_str
    literal = ((tick_handler + 4) & ~3) + int(first.op_str.split("#")[1].split("]")[0], 0)
    tick_address = struct.unpack_from("<I", image, literal-flash)[0]
    # Both compilers load a static-data pointer; GCC may use r2 instead of r0.
    base_register = first.op_str.split(',', 1)[0]
    access=re.search(r'\['+re.escape(base_register)+r'(?:, #(0x[0-9a-f]+|[0-9]+))?\]',instructions[1].op_str)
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
    exchange(3, 'Q', 9, 'q', 1 if mode==2 and h1h3 else 2 if mode==2 else 3)
    for i in range(1, 46): exchange(i*90, 'M', i << 4, 'L', i << 4)
    exchange(4051, 'Y', 1200, 'y', 1200)
    exchange(4052, 'P', 1100, 'p', 1100)
    step(4075)
    if mode == 2:
        if h1h3:
            assert all(b'#255P1544T0200!' in stream for stream in bus_streams)
        else:
            assert b'#001P' in bus_bytes and b'#002P' in bus_bytes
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
    # Equal forward+left demands: FL/RR zero, RL/FR driven. Current PCB1103
    # mounting maps those driven wheels to U25/PA1 and U26/PA0 (CCR2/CCR1).
    packed_diagonal=(46<<6)|46
    exchange(4183,'V',packed_diagonal,'v',packed_diagonal)
    step(4184)
    assert [word(0x40000034+j*4) for j in range(4)]==[965,965,0,0], 'physical wheel mapping differs from U24/U25/U27/U26'
    exchange(4186,'V',(31<<6)|31,'v',(31<<6)|31)
    exchange(4190,'Z',600,'z',600)
    step(4265) # Driver applies on the next tick, with its 70 ms reversal guard.
    assert any(struct.unpack('<I',cpu.mem_read(0x40000034+j*4,4))[0]>0 for j in range(4))
    exchange(4266,'Z',1000,'z',1000)
    step(4267)
    assert all(struct.unpack('<I',cpu.mem_read(0x40000034+j*4,4))[0]==0 for j in range(4))
    exchange(4270,'S',49<<4,'L',49<<4)
    # Drop the link while driving with a trigger active; the actual ARM image
    # must clear both outputs and require a fresh session after 350 ms.
    exchange(4280,'A',50<<4,'R',50<<4)
    packed = (62 << 6) | 31
    exchange(4281,'V',packed,'v',packed)
    exchange(4282,'F',1,'f',1)
    step(4283)
    assert trigger[0]
    step(4632)
    assert not trigger[0]
    assert all(struct.unpack('<I',cpu.mem_read(0x40000034+i*4,4))[0]==0 for i in range(4))
    exchange(4633,'H',0,'L',0)
    if mode == 2 and h1h3:
        # The real ARM application must lock chassis/trigger on a DMA fault.
        exchange(4634,'A',1<<4,'R',1<<4)
        exchange(4635,'V',packed,'v',packed)
        dma_fault[0] = True
        exchange(4636,'Y',1800,'y',1800)
        step(4660)
        step(4661)  # chassis PWM is applied on the existing millisecond grid
        assert not trigger[0] and word(0x40020030) == 0
        assert all(word(0x40000034+i*4)==0 for i in range(4))
        assert gpio_b_levels[0] & 3 == 3
        dma_fault[0] = False
        exchange(4662,'H',0,'L',0)
    # Hold reverse for multiple watchdog periods; every channel must stay equal.
    exchange(5000,'H',0,'L',0)
    exchange(5010,'A',1<<4,'R',1<<4)
    reverse=(15<<6)|31  # decoded vx=-516, vy=0 -> duty 515 on each wheel
    for i in range(16):
        now=5011+i*90
        exchange(now,'V',reverse,'v',reverse)
        step(now+1)
        assert [word(0x40000034+j*4) for j in range(4)]==[515]*4, (path.name,'held reverse duty mismatch')
    exchange(6451,'V',(31<<6)|31,'v',(31<<6)|31)
    step(6452)
    assert all(word(0x40000034+j*4)==0 for j in range(4)), 'reverse release did not stop'
    exchange(6453,'S',2<<4,'L',2<<4)
    wiring = ', H1/H3 independent decoded DMA streams and DMA-fault lock' if mode == 2 and h1h3 else ''
    print(f'PASS: {path.name}: boot motor/trigger off, servo centering, 45 keep-alives, gimbal/trigger/stop, joystick PWM 0-100%, rotation/release, 350 ms link-loss stop{wiring}')


if __name__ == '__main__':
    directory = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[1] / 'release'
    verify(directory / 'Base5-Car-PCB1103.hex', 2)
    verify(directory / 'Base5-Car-PCB1103-PWM.hex', 1)
    if (directory / 'Base5-Car-PCB1103-H1H3.hex').exists():
        verify(directory / 'Base5-Car-PCB1103-H1H3.hex', 2)
