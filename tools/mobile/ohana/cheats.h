#pragma once
#include "aim.h"

namespace ohana {

enum Cheat { Water = 1, Health = 2, Lives = 4, Unlock = 8 };

inline void refill(void* mario, int cheats) {
    if (cheats & Health) {
        const int16_t health = load<int16_t>(mario, 0x15c), full = load<int16_t>(mario, 0x698);
        if (health > 0 && health < full) store(mario, 0x15c, full);
        const float air = load<float>(mario, 0x168), most = load<float>(mario, 0x16c);
        if (health > 0 && air >= 1 && air < most) store(mario, 0x168, most);
    }
    if (cheats & Water) {
        void* tank = load<void*>(mario, 0x478);
        const unsigned nozzle = tank ? load<uint8_t>(tank, 0x385c) : 6;
        void* current = nozzle < 6 ? load<void*>(tank, 0x3828 + nozzle * 8) : nullptr;
        const int32_t most = current ? load<int32_t>(current, 0x1a0) : 0;
        if (most > 0) store(tank, 0x3858, most);
    }
}

inline int damage(const void* mario, int amount, int cheats) {
    return cheats & Health && amount < load<int16_t>(mario, 0x698) ? 0 : amount;
}

inline bool boosted(uint32_t status) {
    switch (status) {
        case 0x2000880: case 0x2000881: case 0x2000885: case 0x2000886: case 0x2000889:
        case 0x882: case 0x883: case 0x887: case 0x888: case 0x892: case 0x894: case 0x895: case 0x896: case 0x89c:
            return true;
        default:
            return false;
    }
}

inline void jump(void* mario, uint32_t status, float boost) {
    const float speed = load<float>(mario, 0xcc);
    if (boost > 1 && speed > 0 && boosted(status)) store(mario, 0xcc, speed * boost);
}

inline bool unlocked(uint32_t flag) {
    return (flag >= 0x10366 && flag <= 0x10377) || (flag >= 0x10384 && flag <= 0x10387) || flag == 0x1038f;
}

struct Sprint {
    static constexpr size_t Fields[] = {0x18f0, 0x1940, 0x6c0, 0xb0};
    float saved[4];
    bool active = false;

    void begin(void* mario, float factor) {
        active = factor > 1;
        if (!active) return;
        for (int i = 0; i < 4; ++i) {
            saved[i] = load<float>(mario, Fields[i]);
            store(mario, Fields[i], saved[i] * factor);
        }
    }

    void end(void* mario) {
        if (!active) return;
        for (int i = 0; i < 4; ++i) store(mario, Fields[i], saved[i]);
        active = false;
    }
};

} // namespace ohana
