import struct
import sys

BUFFER = 0x83F80000
FALLBACK = 0x83F90000
NOP = 0xD503201F

path = sys.argv[1]
data = bytearray(open(path, 'rb').read())


def word(at):
    return struct.unpack_from('<I', data, at)[0]


def put(at, value):
    struct.pack_into('<I', data, at, value)


def movz(register, address):
    assert address & 0xFFFF == 0
    return 0x52A00000 | (address >> 16) << 5 | register


def expect(at, value):
    if word(at) != value:
        sys.exit('unexpected instruction %08x at %x' % (word(at), at))


def adrp_target(at):
    value = word(at)
    if value & 0x9F000000 != 0x90000000:
        sys.exit('no page address at %x' % at)
    pages = (value >> 5 & 0x7FFFF) << 2 | value >> 29 & 3
    if pages & 0x100000:
        pages -= 0x200000
    return (at & ~0xFFF) + (pages << 12), value & 31


for at in (0x3F1FEC, 0x3F2920, 0x3F31FC, 0x3F3288, 0x3F4CCC, 0x3F50FC, 0x3F5ED0, 0x3F6204):
    page, register = adrp_target(at)
    if page != 0x532000:
        sys.exit('unexpected page %x at %x' % (page, at))
    expect(at + 4, 0x91000000 | 0xFE0 << 10 | register << 5 | register)
    put(at, movz(register, BUFFER))
    put(at + 4, NOP)

expect(0x3F53E0, 0xF9400000 | (0x818 >> 3) << 10 | 8 << 5 | 19)
put(0x3F53E0, movz(19, BUFFER))

expect(0x14E428, 0x8B0A0108)
put(0x14E428, movz(8, BUFFER))

expect(0x400ED8, 0x2A1403E3)
expect(0x400EDC, 0xF9400100)
call = word(0x400EE0)
if call & 0xFC000000 != 0x94000000 or word(0x400EE4) & 0xFC000000 != 0x94000000:
    sys.exit('unexpected calls in the image check')
put(0x400ED8, 0xF9400100)
put(0x400EDC, 0x94000000 | (call + 1) & 0x3FFFFFF)
put(0x400EE0, movz(0, FALLBACK))
put(0x400EE4, 0x14000000 | (0x400E8C - 0x400EE4 >> 2) & 0x3FFFFFF)

open(path, 'wb').write(data)
print('game library patched')
