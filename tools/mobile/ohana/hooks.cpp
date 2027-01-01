#include "cheats.h"

#include <android/log.h>
#include <atomic>
#include <chrono>
#include <dlfcn.h>
#include <jni.h>
#include <mutex>

namespace {

constexpr uintptr_t Submit = 0x153ae4, Sites[] = {0x3a6e24, 0x1dafd0, 0x39439c, 0x37ccbc}, Slots = 0x5cdf00,
    MarioAddress = 0x531df8, CurrentNozzle = 0x3b1ff8, OpeningDoor = 0x379400;

uintptr_t base;
ohana::Aim aim;
std::mutex lock;
float waitingRight, waitingUp;
std::chrono::steady_clock::time_point lastRead;
bool reported;
std::atomic<int> cheats{0};
std::atomic<float> boost{1};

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

bool player(const void* mario) { return mario == *reinterpret_cast<void**>(base + MarioAddress); }

void onSquat(void* mario) {
    float right, up;
    if (!player(mario) || !take(right, up)) return;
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

void onFrame(void* mario) {
    const int active = cheats;
    if (active && player(mario)) ohana::refill(mario, active);
}

int onDamage(void* mario, int amount) { return player(mario) ? ohana::damage(mario, amount, cheats) : amount; }

void onJump(void* mario, uint32_t status) {
    if (player(mario)) ohana::jump(mario, status, boost);
}

int onLifeLost(int amount) { return cheats & ohana::Lives ? 0 : amount; }

template <typename F> void install(int slot, F* function) {
    __atomic_store_n(reinterpret_cast<void**>(base + Slots) + slot, reinterpret_cast<void*>(function), __ATOMIC_RELEASE);
}

bool connect() {
    if (base) return true;
    void* game = dlopen("libsms.so", RTLD_NOW | RTLD_NOLOAD);
    void* known = game ? dlsym(game, "Java_org_smsunified_mobile_TouchControls_nativeSubmit") : nullptr;
    if (!known) return false;
    const uintptr_t start = reinterpret_cast<uintptr_t>(known) - Submit;
    for (uintptr_t site : Sites)
        if ((*reinterpret_cast<uint32_t*>(start + site) & 0xfc000000) != 0x14000000) return false;
    base = start;
    return true;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL Java_org_smsunified_mobile_Gyro_nativeEnable(JNIEnv*, jclass, jboolean enabled) {
    if (!connect()) return JNI_FALSE;
    install(0, enabled ? onSquat : nullptr);
    install(1, enabled ? onCamera : nullptr);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_Gyro_nativeMove(JNIEnv*, jclass, jfloat right, jfloat up) {
    std::lock_guard<std::mutex> guard(lock);
    waitingRight += right;
    waitingUp += up;
}

extern "C" JNIEXPORT jboolean JNICALL Java_org_smsunified_mobile_Cheats_nativeSet(JNIEnv*, jclass, jint wanted, jfloat jump) {
    if (!connect()) return JNI_FALSE;
    cheats = wanted;
    boost = jump;
    install(2, onFrame);
    install(3, onDamage);
    install(4, onJump);
    install(5, onLifeLost);
    return JNI_TRUE;
}
