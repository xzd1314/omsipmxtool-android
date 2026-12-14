
#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include "blobs.h"

static const unsigned char KEY = 0x5B;

static void decodeAt(int id, char* out, size_t cap) {
    if (id < 0 || id >= BLOB_COUNT) { out[0] = 0; return; }
    const Blob& b = BLOBS[id];
    size_t n = (size_t)b.len < cap - 1 ? (size_t)b.len : cap - 1;
    for (size_t i = 0; i < n; ++i) out[i] = (char)(b.data[i] ^ KEY);
    out[n] = 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_dec(JNIEnv* env, jclass, jint id) {
    char buf[512];
    decodeAt(id, buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_cert(JNIEnv* env, jclass) {
    char buf[128];
    decodeAt(8, buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

extern "C" JNIEXPORT jint JNICALL
Java_top_xzd1314_omsimod_core_Native_tag(JNIEnv*, jclass) {
    return 0x4F4D5349;
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_driverHum(
        JNIEnv* env, jclass, jdouble width, jdouble height, jdouble seat, jdoubleArray links) {
    char model[64], modelPath[64], geom[64], seatTag[64], linksTag[64], walk[64], mass[64];
    decodeAt(0, model, sizeof(model));
    decodeAt(1, modelPath, sizeof(modelPath));
    decodeAt(2, geom, sizeof(geom));
    decodeAt(3, seatTag, sizeof(seatTag));
    decodeAt(4, linksTag, sizeof(linksTag));
    decodeAt(5, walk, sizeof(walk));
    decodeAt(6, mass, sizeof(mass));

    char out[8192];
    int off = 0;
    off += snprintf(out + off, sizeof(out) - off, "%s\n%s\n%s\n%.6f\n%.6f\n%s\n%.6f\n%s\n",
                    model, modelPath, geom, width, height, seatTag, seat, linksTag);

    jsize n = links ? env->GetArrayLength(links) : 0;
    jdouble* values = links ? env->GetDoubleArrayElements(links, nullptr) : nullptr;
    for (jsize i = 0; i < n && off < (int)sizeof(out) - 32; ++i) {
        off += snprintf(out + off, sizeof(out) - off, "%.6f\n", values[i]);
    }
    if (values) env->ReleaseDoubleArrayElements(links, values, JNI_ABORT);

    off += snprintf(out + off, sizeof(out) - off,
                    "%s\n1.4\n66\n1\n1\n0\n%s\n75\n", walk, mass);
    return env->NewStringUTF(out);
}
