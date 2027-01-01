#include "cheats.h"
#include "photo.h"

#include <android/log.h>
#include <atomic>
#include <chrono>
#include <dlfcn.h>
#include <iterator>
#include <jni.h>
#include <mutex>

namespace {

constexpr uintptr_t Submit = 0x153ae4, Sites[] = {0x3a6e24, 0x1dafd0, 0x39439c, 0x37ccbc, 0x3d06ac, 0x1deae0, 0x154198}, Slots = 0x5cdf00,
    MarioAddress = 0x531df8, CurrentNozzle = 0x3b1ff8, OpeningDoor = 0x379400, ReadFlag = 0x3d06ac, WriteFlag = 0x3d0880, Flags = 0x532a48,
    Application = 0x4ec510, MoveStage = 0x3d7724, MoveStageEnd = 0x3d7f70, LookAt = 0x14ac8c, Perspective = 0x14b004;

uintptr_t base;
ohana::Aim aim;
std::mutex lock;
float waitingRight, waitingUp;
std::chrono::steady_clock::time_point lastRead;
bool reported;
std::atomic<int> cheats{0};
std::atomic<float> boost{1}, sprint{1};
ohana::Sprint running;

enum { TickSlot = 6, StateSlot, FlagSlot, OpenSlot, RunSlot, MotorSlot, CameraSlot, HideSlot };
using Clock = std::chrono::steady_clock;

std::atomic<int> area{-1}, warp{-1};
Clock::time_point warpAsked;

enum Photo { Off, Settling, Frozen };
std::atomic<int> photo{Off};
int settled;
std::mutex photoLock;
ohana::PhotoCamera view;
float sticks[5];
Clock::time_point viewed;

std::mutex motorLock;
bool motorOn;
int64_t motorTotal;
Clock::time_point motorSince;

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

template <typename T> T* global(uintptr_t address) { return *reinterpret_cast<T**>(base + address); }

int readFlag(uint32_t flag) {
    return reinterpret_cast<int (*)(void*, uint32_t)>(base + ReadFlag)(global<void>(Flags), flag);
}

int onTick(void* director) {
    char* application = global<char>(Application);
    const int current = uint8_t(application[0x16]);
    area = current;
    const int wanted = warp;
    if (wanted < 0) return 0;
    if (Clock::now() - warpAsked > std::chrono::seconds(20) || current == 15) {
        warp = -1;
        return 0;
    }
    const uint16_t flags = ohana::load<uint16_t>(director, 0x98);
    if (flags & 0x1fff || ohana::load<uint8_t>(director, 0xb0) != 4 || ohana::load<uint8_t>(director, 0x1dc) != 0) return 0;
    const int stage = wanted >> 8, episode = wanted & 0xff;
    application[0x1a] = char(stage);
    application[0x1b] = char(episode);
    ohana::store<uint16_t>(application, 0x1c, 0);
    if (episode != 0xff)
        reinterpret_cast<void (*)(void*, uint32_t, int)>(base + WriteFlag)(global<void>(Flags), 0x40003, episode);
    ohana::store<uint16_t>(director, 0x98, flags | 2);
    warp = -1;
    __android_log_print(ANDROID_LOG_INFO, "SunshineWarp", "Stage %d episode %d from %d", stage, episode, current);
    return 0;
}

int onFlag(uint32_t flag, uintptr_t caller) {
    if (!(cheats & ohana::Unlock)) return -1;
    if (ohana::unlocked(flag)) return 1;
    if (flag != 0x40000 || caller - base < MoveStage || caller - base >= MoveStageEnd) return -1;
    static thread_local bool inside;
    if (inside) return -1;
    inside = true;
    const int shines = readFlag(flag);
    inside = false;
    return std::max(shines, 10);
}

void onRun(void* mario, int starting) {
    if (!player(mario)) return;
    if (starting) running.begin(mario, sprint);
    else running.end(mario);
}

void onMotor(int port, uint32_t command) {
    if (port != 0) return;
    const auto now = Clock::now();
    std::lock_guard<std::mutex> guard(motorLock);
    if (motorOn) motorTotal += std::min<int64_t>(std::chrono::nanoseconds(now - motorSince).count(), 150000000);
    motorOn = command == 1;
    motorSince = now;
}

int onState(int state) {
    if (photo == Off) return state;
    if (state != 4) {
        photo = Off;
        __atomic_store_n(reinterpret_cast<uintptr_t*>(base + Slots) + HideSlot, 0, __ATOMIC_RELEASE);
        return state;
    }
    if (photo == Settling && ++settled > 4) photo = Frozen;
    return photo == Frozen ? 5 : state;
}

void onView(char* camera) {
    if (photo != Frozen) return;
    const auto now = Clock::now();
    std::lock_guard<std::mutex> guard(photoLock);
    if (!view.placed) view.place(ohana::load<ohana::Vec>(camera, 0x150), ohana::load<ohana::Vec>(camera, 0x174));
    const float seconds = std::min(.1f, std::chrono::duration<float>(now - viewed).count());
    viewed = now;
    view.turn(sticks[2] * 1.6f * seconds, sticks[3] * 1.2f * seconds);
    view.move(sticks[0] * 900 * seconds, sticks[4] * 700 * seconds, sticks[1] * 900 * seconds);
    ohana::Vec eye = view.eye, target = view.target(), up{0, 1, 0};
    ohana::store(camera, 0x150, eye);
    ohana::store(camera, 0x174, target);
    reinterpret_cast<void (*)(void*, void*, void*, void*)>(base + LookAt)(camera + 0x218, &eye, &up, &target);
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

extern "C" JNIEXPORT jboolean JNICALL Java_org_smsunified_mobile_Cheats_nativeSet(JNIEnv*, jclass, jint wanted, jfloat jump, jfloat speed) {
    if (!connect()) return JNI_FALSE;
    cheats = wanted;
    boost = jump;
    sprint = speed;
    install(2, onFrame);
    install(3, onDamage);
    install(4, onJump);
    install(5, onLifeLost);
    install(TickSlot, onTick);
    install(StateSlot, onState);
    install(FlagSlot, onFlag);
    install(RunSlot, onRun);
    install(MotorSlot, onMotor);
    install(CameraSlot, onView);
    __atomic_store_n(reinterpret_cast<uintptr_t*>(base + Slots) + OpenSlot, uintptr_t(wanted & ohana::Unlock ? 1 : 0), __ATOMIC_RELEASE);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL Java_org_smsunified_mobile_Levels_nativeWarp(JNIEnv*, jclass, jint stage, jint episode) {
    if (!base || area < 0 || area == 15) return JNI_FALSE;
    warpAsked = Clock::now();
    warp = stage << 8 | (episode & 0xff);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jlong JNICALL Java_org_smsunified_mobile_Vibration_nativeMotorTime(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> guard(motorLock);
    const int64_t running = motorOn ? std::min<int64_t>(std::chrono::nanoseconds(Clock::now() - motorSince).count(), 150000000) : 0;
    return motorTotal + running;
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_PhotoMode_nativeSet(JNIEnv*, jclass, jboolean on) {
    if (!base) return;
    std::lock_guard<std::mutex> guard(photoLock);
    view.placed = false;
    std::fill(std::begin(sticks), std::end(sticks), 0.f);
    settled = 0;
    __atomic_store_n(reinterpret_cast<uintptr_t*>(base + Slots) + HideSlot, uintptr_t(on ? 1 : 0), __ATOMIC_RELEASE);
    photo = on && area != 15 ? Settling : Off;
    if (photo == Off) __atomic_store_n(reinterpret_cast<uintptr_t*>(base + Slots) + HideSlot, uintptr_t(0), __ATOMIC_RELEASE);
}

extern "C" JNIEXPORT jint JNICALL Java_org_smsunified_mobile_PhotoMode_nativeState(JNIEnv*, jclass) { return photo; }

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_PhotoMode_nativeDrag(JNIEnv*, jclass, jfloat right, jfloat up) {
    std::lock_guard<std::mutex> guard(photoLock);
    if (view.placed) view.turn(right, up);
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_PhotoMode_nativeMove(JNIEnv*, jclass, jfloat side, jfloat rise, jfloat ahead) {
    std::lock_guard<std::mutex> guard(photoLock);
    if (view.placed) view.move(side, rise, ahead);
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_PhotoMode_nativeSticks(JNIEnv*, jclass, jfloat side, jfloat ahead,
    jfloat right, jfloat up, jfloat rise) {
    std::lock_guard<std::mutex> guard(photoLock);
    const float values[] = {side, ahead, right, up, rise};
    std::copy(std::begin(values), std::end(values), sticks);
}

extern "C" JNIEXPORT void JNICALL Java_org_smsunified_mobile_PhotoMode_nativeReset(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> guard(photoLock);
    if (view.placed) view.reset();
}
