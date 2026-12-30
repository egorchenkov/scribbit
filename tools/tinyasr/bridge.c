// TinyASR API v10. Handles are private to a synchronized TinyRecognizer.
// Each input is one bounded Scribbit segment (16 kHz, mono), never an entire meeting.
#include <jni.h>
#include <string.h>
#include "tinyasr.h"

#define METHOD(ret, name) JNIEXPORT ret JNICALL Java_com_egorchenkov_transcriber_TinyRecognizer_ ## name

static void fail(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls) (*env)->ThrowNew(env, cls, message);
}

METHOD(jlong, load)(JNIEnv *env, jobject self, jstring model, jstring vad, jint threads) {
    const char *a = (*env)->GetStringUTFChars(env, model, NULL);
    if (!a) return 0;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    char err[512] = {0};
    tinyasr_models *m = NULL;
    if (v) {
        m = tinyasr_load_file(a, v, err, sizeof(err));
        (*env)->ReleaseStringUTFChars(env, vad, v);
    }
    (*env)->ReleaseStringUTFChars(env, model, a);
    if (!v) return 0;
    if (!m) {
        fail(env, err);
        return 0;
    }
    tinyasr_set_threads(m, threads);
    return (jlong)(intptr_t)m;
}

METHOD(jlong, begin)(JNIEnv *env, jobject self, jlong model, jstring language, jfloatArray pcm) {
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    if (!lang) return 0;
    char err[512] = {0};
    tinyasr_file *f = tinyasr_file_new((tinyasr_models *)(intptr_t)model, lang, 4, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!f) {
        fail(env, err);
        return 0;
    }
    jsize n = (*env)->GetArrayLength(env, pcm);
    jfloat *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (!samples) {
        tinyasr_file_free(f);
        return 0;
    }
    tinyasr_file_push(f, samples, n);
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    tinyasr_file_finish(f);
    return (jlong)(intptr_t)f;
}

// The API emits standard UTF-8. NewStringUTF would expect modified UTF-8.
METHOD(jbyteArray, nextWords)(JNIEnv *env, jobject self, jlong file) {
    const char *json = tinyasr_file_next((tinyasr_file *)(intptr_t)file);
    if (!json) return NULL;
    jsize n = (jsize)strlen(json);
    jbyteArray bytes = (*env)->NewByteArray(env, n);
    if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, n, (const jbyte *)json);
    return bytes;
}

METHOD(void, end)(JNIEnv *env, jobject self, jlong file) {
    tinyasr_file_free((tinyasr_file *)(intptr_t)file);
}

METHOD(void, unload)(JNIEnv *env, jobject self, jlong model) {
    tinyasr_free((tinyasr_models *)(intptr_t)model);
}
