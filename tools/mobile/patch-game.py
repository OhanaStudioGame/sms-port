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
        struct.pack_into('<Q', data, header + 40, SLOTS + 0x100 - start)
        break
else:
    sys.exit('game variables not found')

expect(CAVE, 0xA9BC7BFD)
put(CAVE, 0x52800000)
put(CAVE + 4, 0xD65F03C0)
at = CAVE + 8


def emit(*values):
    global at
    for value in values:
        put(at, value)
        at += 4


def skip_empty(words):
    return 0xB4000010 | words + 1 << 5


def slot(index):
    address = SLOTS + 8 * index
    emit(page_address(16, at, address), 0xF9400210 | (address & 0xFFF) >> 3 << 10)


def link(source, target):
    return branch(source, target) | 0x80000000


SAVE = 0xA9BE7BFD, 0xA90107E0
RESTORE = 0xA94107E0, 0xA8C27BFD
CALL = 0xD63F0200

for index, site, original, store in ((0, 0x3A6E24, 0xD100C3FF, ()), (1, 0x1DAFD0, 0x6DBC23E9, ()),
                                     (2, 0x39439C, 0xD10203FF, ()), (3, 0x37CCBC, 0xA9BE7BFD, (0xB9001BE0,))):
    expect(site, original)
    put(site, branch(site, at))
    emit(*SAVE)
    slot(index)
    emit(skip_empty(1 + len(store)), CALL, *store, *RESTORE, original)
    emit(branch(at, site + 4))

JUMPING = 0x38EF3C
for site in (0x37D18C, 0x38E330):
    expect(site, link(site, JUMPING))
    put(site, link(site, at))
emit(0xA9BE7BFD, 0xF9000BE0)
emit(link(at, JUMPING))
emit(0xF9000FE0)
slot(4)
emit(skip_empty(3), 0x2A0003E1, 0xF9400BE0, CALL, 0xF9400FE0, 0xA8C27BFD, 0xD65F03C0)

LOWER_FLAG, LIFE_LOST = 0x3D0CF0, 0x3D86D4
expect(LIFE_LOST, link(LIFE_LOST, LOWER_FLAG))
put(LIFE_LOST, link(LIFE_LOST, at))
emit(*SAVE)
slot(5)
emit(skip_empty(3), 0x2A0203E0, CALL, 0x2A0003E2, *RESTORE)
emit(branch(at, LOWER_FLAG))
assert at <= CAVE_END

SECOND, SECOND_END = 0x157254, 0x157594
expect(SECOND, 0xA9BC7BFD)
put(SECOND, 0x52800000)
put(SECOND + 4, 0xD65F03C0)
at = SECOND + 8
JUMP_TO, RETURN, ONE = 0xD61F0200, 0xD65F03C0, 0x52800020

expect(0x3D5D90, link(0x3D5D90, SECOND))
put(0x3D5D90, link(0x3D5D90, at))
slot(6)
emit(skip_empty(2), 0xAA1303E0, JUMP_TO, 0x52800000, RETURN)

expect(0x3D60B0, 0x3942C268)
put(0x3D60B0, link(0x3D60B0, at))
emit(0xA9BF7BFD, 0x3942C260)
slot(7)
emit(skip_empty(1), CALL, 0x2A0003E8, 0xA8C17BFD, RETURN)

READ_FLAG = 0x3D06AC
expect(READ_FLAG, 0x53107C2A)
put(READ_FLAG, branch(READ_FLAG, at))
emit(*SAVE)
slot(8)
emit(skip_empty(6), 0x2A0103E0, 0xAA1E03E1, CALL, 0x3100041F, 0x54000040, 0x14000005, *RESTORE, 0x53107C2A)
emit(branch(at, READ_FLAG + 4))
emit(0xA8C27BFD, RETURN)

SHINE_TAKEN = 0x3D0DEC
for site in (0x2DFC40, 0x2DFCA4, 0x327300):
    expect(site, link(site, SHINE_TAKEN))
    put(site, link(site, at))
slot(9)
emit(skip_empty(2), ONE, RETURN)
emit(branch(at, SHINE_TAKEN))

RUN = 0x39A99C
for site in (0x39B358, 0x39B6E8, 0x39BB1C):
    expect(site, link(site, RUN))
    put(site, link(site, at))
emit(0xA9BE7BFD, 0xF9000BE0)
slot(10)
emit(skip_empty(2), 0x52800021, CALL, 0xF9400BE0)
emit(link(at, RUN))
slot(10)
emit(skip_empty(3), 0xF9400BE0, 0x52800001, CALL, 0xA8C27BFD, RETURN)

expect(0x154198, RETURN)
put(0x154198, branch(0x154198, at))
slot(11)
emit(skip_empty(1), JUMP_TO, RETURN)

CAMERA = 0x1DEAE0
expect(CAMERA, 0xA9BA7BFD)
put(CAMERA, branch(CAMERA, at))
emit(0xA9BD7BFD, 0xA90107E0, 0xF90013E2)
slot(12)
emit(skip_empty(1), CALL, 0xA94107E0, 0xF94013E2, 0xA8C37BFD, 0xA9BA7BFD)
emit(branch(at, CAMERA + 4))

for site, original, result in ((0x2C967C, 0xD10683FF, ()), (0x315F7C, 0xD100C3FF, (ONE,))):
    expect(site, original)
    put(site, branch(site, at))
    slot(13)
    emit(skip_empty(1 + len(result)), *result, RETURN, original)
    emit(branch(at, site + 4))
assert at <= SECOND_END

open(path, 'wb').write(data)
print('game library patched')
