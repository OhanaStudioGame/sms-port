#pragma once
#include "aim.h"

namespace ohana {

struct Vec { float x, y, z; };

struct PhotoCamera {
    Vec start{}, eye{};
    float yaw = 0, pitch = 0, startYaw = 0, startPitch = 0;
    bool placed = false;

    Vec forward() const { return {std::sin(yaw) * std::cos(pitch), std::sin(pitch), std::cos(yaw) * std::cos(pitch)}; }
    Vec right() const { return {-std::cos(yaw), 0, std::sin(yaw)}; }
    Vec upward() const { return {-std::sin(yaw) * std::sin(pitch), std::cos(pitch), -std::cos(yaw) * std::sin(pitch)}; }

    void place(const Vec& from, const Vec& target) {
        const Vec d{target.x - from.x, target.y - from.y, target.z - from.z};
        start = eye = from;
        startYaw = yaw = std::atan2(d.x, d.z);
        startPitch = pitch = std::clamp(std::atan2(d.y, std::hypot(d.x, d.z)), -1.5f, 1.5f);
        placed = true;
    }

    void reset() {
        eye = start;
        yaw = startYaw;
        pitch = startPitch;
    }

    void turn(float right, float up) {
        yaw = std::remainder(yaw - right, 6.2831853f);
        pitch = std::clamp(pitch + up, -1.5f, 1.5f);
    }

    void move(float side, float rise, float ahead) {
        const Vec f = forward(), r = right(), u = upward();
        Vec next{eye.x + r.x * side + u.x * rise + f.x * ahead, eye.y + r.y * side + u.y * rise + f.y * ahead,
                 eye.z + r.z * side + u.z * rise + f.z * ahead};
        const Vec d{next.x - start.x, next.y - start.y, next.z - start.z};
        const float length = std::sqrt(d.x * d.x + d.y * d.y + d.z * d.z), limit = 8000;
        if (length > limit) next = {start.x + d.x * limit / length, start.y + d.y * limit / length, start.z + d.z * limit / length};
        eye = next;
    }

    Vec target() const {
        const Vec f = forward();
        return {eye.x + f.x * 1000, eye.y + f.y * 1000, eye.z + f.z * 1000};
    }
};

} // namespace ohana
