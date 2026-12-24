/* JNI 桥：把 Java 的 native 方法转到 Rust 核心（rust-core，C ABI）。 */
#include <jni.h>
#include <stdlib.h>
#include <string.h>

/* Rust 核心导出（见 android/rust-core/src/lib.rs） */
extern int ledger_add(const char *path, int kind, const char *category,
                      long long amount_fen, const char *date, const char *note);
extern long long ledger_balance_fen(const char *path);
extern int ledger_list(const char *path, char *out, int out_len);
extern int ledger_summary(const char *path, const char *month, char *out, int out_len);
extern int ledger_set_deleted(const char *path, int id, int deleted);
extern int ledger_core_version(char *out, int out_len);

#define OUT_CAP (256 * 1024)

static jstring to_jstring(JNIEnv *env, const char *buf) {
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jint JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeAdd(
    JNIEnv *env, jclass clazz, jstring path, jint kind, jstring category,
    jlong amount_fen, jstring date, jstring note) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    const char *c = (*env)->GetStringUTFChars(env, category, NULL);
    const char *d = (*env)->GetStringUTFChars(env, date, NULL);
    const char *n = (*env)->GetStringUTFChars(env, note, NULL);
    jint id = ledger_add(p, kind, c, amount_fen, d, n);
    (*env)->ReleaseStringUTFChars(env, path, p);
    (*env)->ReleaseStringUTFChars(env, category, c);
    (*env)->ReleaseStringUTFChars(env, date, d);
    (*env)->ReleaseStringUTFChars(env, note, n);
    return id;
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
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeList(
    JNIEnv *env, jclass clazz, jstring path) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    char *buf = (char *)malloc(OUT_CAP);
    if (!buf) {
        (*env)->ReleaseStringUTFChars(env, path, p);
        return to_jstring(env, "");
    }
    ledger_list(p, buf, OUT_CAP);
    (*env)->ReleaseStringUTFChars(env, path, p);
    jstring s = to_jstring(env, buf);
    free(buf);
    return s;
}

JNIEXPORT jstring JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeSummary(
    JNIEnv *env, jclass clazz, jstring path, jstring month) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    const char *m = (*env)->GetStringUTFChars(env, month, NULL);
    char *buf = (char *)malloc(OUT_CAP);
    if (!buf) {
        (*env)->ReleaseStringUTFChars(env, path, p);
        (*env)->ReleaseStringUTFChars(env, month, m);
        return to_jstring(env, "");
    }
    ledger_summary(p, m, buf, OUT_CAP);
    (*env)->ReleaseStringUTFChars(env, path, p);
    (*env)->ReleaseStringUTFChars(env, month, m);
    jstring s = to_jstring(env, buf);
    free(buf);
    return s;
}

JNIEXPORT jint JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeSetDeleted(
    JNIEnv *env, jclass clazz, jstring path, jint id, jint deleted) {
    (void)clazz;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    jint ok = ledger_set_deleted(p, id, deleted);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return ok;
}

JNIEXPORT jstring JNICALL
Java_com_yuanguangbb_ledger_rust_NativeLedger_nativeCoreVersion(
    JNIEnv *env, jclass clazz) {
    (void)clazz;
    char buf[128];
    ledger_core_version(buf, (int)sizeof(buf));
    return to_jstring(env, buf);
}
