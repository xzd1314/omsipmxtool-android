
#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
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

static std::string jstr(JNIEnv* env, jstring value) {
    if (!value) return std::string();
    const char* raw = env->GetStringUTFChars(value, nullptr);
    std::string out(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(value, raw);
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_modelChunk(
        JNIEnv* env, jclass, jstring fileName, jstring texture, jint alpha,
        jobjectArray boneNames, jintArray boneIds) {
    char mesh[32], smooth[32], setbone[32], matl[32], matlAlpha[32];
    decodeAt(9, mesh, sizeof(mesh));
    decodeAt(10, smooth, sizeof(smooth));
    decodeAt(11, setbone, sizeof(setbone));
    decodeAt(12, matl, sizeof(matl));
    decodeAt(13, matlAlpha, sizeof(matlAlpha));

    std::string out;
    out += mesh; out += "\n"; out += jstr(env, fileName); out += "\n";
    out += smooth; out += "\n";

    jsize n = boneNames ? env->GetArrayLength(boneNames) : 0;
    for (jsize i = 0; i < n; ++i) {
        auto name = (jstring)env->GetObjectArrayElement(boneNames, i);
        std::string bone = jstr(env, name);
        if (name) env->DeleteLocalRef(name);
        jint id = 0;
        if (boneIds && i < env->GetArrayLength(boneIds)) {
            env->GetIntArrayRegion(boneIds, i, 1, &id);
        }
        out += setbone; out += "\n"; out += bone; out += "\n";
        out += std::to_string(id); out += "\n";
    }
    out += matl; out += "\n"; out += jstr(env, texture); out += "\n0\n";
    out += matlAlpha; out += "\n"; out += std::to_string(alpha); out += "\n";
    return env->NewStringUTF(out.c_str());
}
