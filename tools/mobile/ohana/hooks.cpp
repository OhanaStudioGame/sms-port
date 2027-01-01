#include "aim.h"

#include <android/log.h>
#include <chrono>
#include <dlfcn.h>
#include <jni.h>
#include <mutex>

namespace {

constexpr uintptr_t Submit = 0x153ae4, SquatSite = 0x3a6e24, CameraSite = 0x1dafd0, Slots = 0x5cdf00,
    MarioAddress = 0x531df8, CurrentNozzle = 0x3b1ff8, OpeningDoor = 0x379400;

uintptr_t base;
ohana::Aim aim;
std::mutex lock;
float waitingRight, waitingUp;
std::chrono::steady_clock::time_point lastRead;
bool reported;

bool take(float& right, float& up) {
    const auto now = std::chrono::steady_clock::now();
    std::lock_guard<std::mutex> guard(lock);
    const bool fresh = now - lastRead > std::chrono::milliseconds(150);
    lastRead = now;
    right = waitingRight;
    up = waitingUp;
    waitingRight = waitingUp = 0;
    if (fresh) return false;
    if (!reported && (right != 0 || up != 0)) {
        reported = true;
        __android_log_print(ANDROID_LOG_INFO, "SunshineGyro", "Gyro aiming in use");
    }
    return true;
}

void onSquat(void* mario) {
    float right, up;
    if (mario != *reinterpret_cast<void**>(base + MarioAddress) || !take(right, up)) return;
    void* tank = ohana::load<void*>(mario, 0x478);
    void* nozzle = tank ? reinterpret_cast<void* (*)(void*)>(base + CurrentNozzle)(tank) : nullptr;
    aim.mario(mario, nozzle, right, up);
}

void onCamera(void* camera) {
    float right, up;
    if (!take(right, up) || ohana::load<int32_t>(camera, 0xa0) != 0) return;
    if (reinterpret_cast<bool (*)()>(base + OpeningDoor)()) return;
    aim.camera(camera, right, up);
}

bool branches(uintptr_t site) { return (*reinterpret_cast<uint32_t*>(base + site) & 0xfc000000) == 0x14000000; }

} // namespace

extern "C" JNIEXPORT jboolean JNICALL Java_org_smsunified_mobile_Gyro_nativeEnable(JNIEnv*, jclass, jboolean enabled) {
    if (!base) {
        void* game = dlopen("libsms.so", RTLD_NOW | RTLD_NOLOAD);
        void* known = game ? dlsym(game, "Java_org_smsunified_mobile_TouchControls_nativeSubmit") : nullptr;
        if (!known) return JNI_FALSE;
        base = reinterpret_cast<uintptr_t>(known) - Submit;
        if (!branches(SquatSite) || !branches(CameraSite)) {
            base = 0;
            return JNI_FALSE;
        }
    }
    void** slots = reinterpret_cast<void**>(base + Slots);
    __atomic_store_n(&slots[0], enabled ? reinterpret_cast<void*>(onSquat) : nullptr, __ATOMIC_RELEASE);
    __atomic_store_n(&slots[1], enabled ? reinterpret_cast<void*>(onCamera) : nullptr, __ATOMIC_RELEASE);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_Gyro_nativeMove(JNIEnv*, jclass, jfloat right, jfloat up) {
    std::lock_guard<std::mutex> guard(lock);
    waitingRight += right;
    waitingUp += up;
}
