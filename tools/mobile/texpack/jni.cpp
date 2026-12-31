#include "shrink.h"

#include <jni.h>
#include <new>

extern "C" JNIEXPORT jint JNICALL
Java_org_smsunified_mobile_TexturePack_shrink(JNIEnv* env, jclass, jstring input, jstring output, jint limit) {
    const char* from = env->GetStringUTFChars(input, nullptr);
    const char* to = env->GetStringUTFChars(output, nullptr);
    int result = -1;
    if (from && to) try { result = shrink_texture(from, to, limit); } catch (const std::bad_alloc&) { result = -1; }
    if (to) env->ReleaseStringUTFChars(output, to);
    if (from) env->ReleaseStringUTFChars(input, from);
    return result;
}
