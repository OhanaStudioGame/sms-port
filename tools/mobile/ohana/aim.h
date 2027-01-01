#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace ohana {

constexpr float AngleUnits = 32768.f / 3.14159265f;

template <typename T> T load(const void* object, size_t offset) {
    T value;
    std::memcpy(&value, static_cast<const char*>(object) + offset, sizeof value);
    return value;
}

template <typename T> void store(void* object, size_t offset, T value) {
    std::memcpy(static_cast<char*>(object) + offset, &value, sizeof value);
}

inline int whole(float amount, float& rest) {
    const float total = amount + rest;
    const int steps = int(std::lround(total));
    rest = total - float(steps);
    return steps;
}

struct Aim {
    float turnRest = 0, tiltRest = 0;

    void mario(void* mario, void* nozzle, float right, float up) {
        store(mario, 0xba, int16_t(load<int16_t>(mario, 0xba) - whole(right * AngleUnits, turnRest)));
        if (!nozzle) return;
        const int low = load<int16_t>(nozzle, 0x380), high = load<int16_t>(nozzle, 0x3a8);
        if (low >= high) return;
        const int angle = load<int16_t>(nozzle, 0x6da) - whole(up * AngleUnits, tiltRest);
        store(nozzle, 0x6da, int16_t(std::clamp(angle, low, high)));
    }

    void camera(void* camera, float right, float up) {
        const void* limits = load<void*>(camera, 0x80);
        if (!limits) return;
        store(camera, 0xce, int16_t(load<int16_t>(camera, 0xce) - whole(right * AngleUnits, turnRest)));
        const int range = load<int16_t>(limits, 0x1a) - load<int16_t>(limits, 0x18);
        if (!range) return;
        const float ratio = load<float>(camera, 0xd0) - up * AngleUnits / float(range);
        store(camera, 0xd0, std::clamp(ratio, 0.f, 1.f));
    }
};

} // namespace ohana
