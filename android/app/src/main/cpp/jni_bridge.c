/* JNI 桥：Java native 方法 -> Rust 核心（rust-core，C ABI）。 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>

extern int ledger_call(const char *path, const char *op, const char *arg,
                       char *out, int out_len);
extern long long ledger_balance_fen(const char *path);
extern int ledger_core_version(char *out, int out_len);

#define OUT_CAP (1024 * 1024)

JNIEXPORT jstring JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeCall(
    JNIEnv *env, jclass clazz, jstring path, jstring op, jstring arg) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    const char *o = (*env)->GetStringUTFChars(env, op, NULL);
    const char *a = (*env)->GetStringUTFChars(env, arg, NULL);
    char *buf = (char *)malloc(OUT_CAP);
    if (!buf) {
        (*env)->ReleaseStringUTFChars(env, path, p);
        (*env)->ReleaseStringUTFChars(env, op, o);
        (*env)->ReleaseStringUTFChars(env, arg, a);
        return (*env)->NewStringUTF(env, "ERR\t内存不足");
    }
    ledger_call(p, o, a, buf, OUT_CAP);
    (*env)->ReleaseStringUTFChars(env, path, p);
    (*env)->ReleaseStringUTFChars(env, op, o);
    (*env)->ReleaseStringUTFChars(env, arg, a);
    jstring s = (*env)->NewStringUTF(env, buf);
    free(buf);
    return s;
}

JNIEXPORT jlong JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeBalanceFen(
    JNIEnv *env, jclass clazz, jstring path) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    jlong v = ledger_balance_fen(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return v;
}

JNIEXPORT jstring JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeCoreVersion(
    JNIEnv *env, jclass clazz) {
    (void)clazz;
    char buf[128];
    ledger_core_version(buf, (int)sizeof(buf));
    return (*env)->NewStringUTF(env, buf);
}
