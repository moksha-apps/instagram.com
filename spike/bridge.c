#include <jni.h>
#include <stdint.h>

extern int32_t ig_route(int32_t, int32_t, int32_t, int32_t);
extern int32_t ig_budget(int32_t, int32_t, int32_t);

JNIEXPORT jint JNICALL Java_applet_Blood_route(
    JNIEnv *env, jobject self, jint editing, jint words, jint recent, jint ready) {
    return ig_route(editing, words, recent, ready);
}

JNIEXPORT jint JNICALL Java_applet_Blood_budget(
    JNIEnv *env, jobject self, jint scrolling, jint visible, jint kind) {
    return ig_budget(scrolling, visible, kind);
}
