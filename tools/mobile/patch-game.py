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

CAVE = 0x156DE4
CAVE_END = 0x156FE0
SLOTS = 0x5CDF00
BSS_END = 0x5CDE88


def branch(source, target):
    return 0x14000000 | (target - source >> 2) & 0x3FFFFFF


def page_address(register, at, target):
    pages = (target >> 12) - (at >> 12)
    return 0x90000000 | (pages & 3) << 29 | (pages >> 2 & 0x7FFFF) << 5 | register


headers, count = struct.unpack_from('<Q', data, 32)[0], struct.unpack_from('<H', data, 56)[0]
for header in (headers + 56 * index for index in range(count)):
    kind, _, _, start, _, _, size, _ = struct.unpack_from('<IIQQQQQQ', data, header)
    if kind == 1 and start + size == BSS_END:
        struct.pack_into('<Q', data, header + 40, SLOTS + 0x40 - start)
        break
else:
    sys.exit('game variables not found')

expect(CAVE, 0xA9BC7BFD)
put(CAVE, 0x52800000)
put(CAVE + 4, 0xD65F03C0)
at = CAVE + 8
for index, (site, original) in enumerate(((0x3A6E24, 0xD100C3FF), (0x1DAFD0, 0x6DBC23E9))):
    expect(site, original)
    slot = SLOTS + 8 * index
    put(site, branch(site, at))
    for value in (0xA9BE7BFD, 0xA90107E0, page_address(16, at + 8, slot), 0xF9400210 | (slot & 0xFFF) >> 3 << 10,
                  0xB4000050, 0xD63F0200, 0xA94107E0, 0xA8C27BFD, original):
        put(at, value)
        at += 4
    put(at, branch(at, site + 4))
    at += 4
assert at <= CAVE_END

open(path, 'wb').write(data)
print('game library patched')
