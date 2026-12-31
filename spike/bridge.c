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

extern int32_t ig_admit(int32_t, int32_t, int32_t, int32_t);
extern int32_t ig_drain(int32_t, int32_t, int32_t, int32_t);
extern int32_t ig_receipt(int32_t, int32_t, int32_t);

JNIEXPORT jint JNICALL Java_applet_Blood_admit(
    JNIEnv *env, jobject self, jint draining, jint same, jint wanted, jint proven) {
    return ig_admit(draining, same, wanted, proven);
}

JNIEXPORT jint JNICALL Java_applet_Blood_drain(
    JNIEnv *env, jobject self, jint write, jint view, jint pressing, jint stop) {
    return ig_drain(write, view, pressing, stop);
}

JNIEXPORT jint JNICALL Java_applet_Blood_receipt(
    JNIEnv *env, jobject self, jint status, jint quiet, jint legacy) {
    return ig_receipt(status, quiet, legacy);
}

extern int32_t ig_step(int32_t, int32_t);
JNIEXPORT jint JNICALL Java_applet_Blood_step(
    JNIEnv *env, jobject self, jint state, jint event) {
    return ig_step(state, event);
}
