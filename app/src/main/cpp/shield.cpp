// SPDX-License-Identifier: AGPL-3.0-only
// Native 保护层：格式模板、签名指纹、驱动模板都只在这里拼装。
// 格式模板、签名指纹与驱动模板；签名不匹配时模板返回空串。
#include <jni.h>
#include <string>
#include <vector>
#include <cstdio>
#include <cstring>
#include <cstdio>
#include <unistd.h>
#include <sys/socket.h>
#include <netinet/in.h>
#include <arpa/inet.h>
#include <fcntl.h>
#include <sys/time.h>
#include "blobs.h"
#define BCDEC_IMPLEMENTATION
#include "bcdec.h"

namespace {

constexpr unsigned char KEY = 0x5B;
bool g_sigOk = false;

// DDS(BC1/2/3/4/5/7) 解码：bcdec 单头文件，块解码后按行打包成 ARGB
jintArray n_decodeBc(JNIEnv* env, jclass, jbyteArray data, jint offset, jint width, jint height, jint format) {
    if (!data || width <= 0 || height <= 0) return nullptr;
    jsize total = env->GetArrayLength(data);
    jbyte* raw = env->GetByteArrayElements(data, nullptr);
    if (!raw) return nullptr;
    std::vector<unsigned char> rgba((size_t) width * height * 4, 255);
    const int blocksW = (width + 3) / 4, blocksH = (height + 3) / 4;
    int pos = offset;
    for (int by = 0; by < blocksH; ++by) {
        for (int bx = 0; bx < blocksW; ++bx) {
            const int blockBytes = (format == 4) ? 8 : 16;
            if (pos + blockBytes > total) { env->ReleaseByteArrayElements(data, raw, JNI_ABORT); return nullptr; }
            unsigned char block[64];
            const void* src = raw + pos;
            switch (format) {
                case 1: bcdec_bc1(src, block, 16); break;
                case 2: bcdec_bc2(src, block, 16); break;
                case 3: bcdec_bc3(src, block, 16); break;
                case 4: bcdec_bc4(src, block, 4); break;   // 单通道
                case 5: bcdec_bc5(src, block, 8); break;   // 双通道
                case 6: bcdec_bc7(src, block, 16); break;
                default: env->ReleaseByteArrayElements(data, raw, JNI_ABORT); return nullptr;
            }
            const int ch = (format == 4) ? 1 : (format == 5 ? 2 : 4);
            for (int y = 0; y < 4; ++y) {
                int py = by * 4 + y;
                if (py >= height) break;
                for (int x = 0; x < 4; ++x) {
                    int px = bx * 4 + x;
                    if (px >= width) break;
                    unsigned char* dst = &rgba[((size_t) py * width + px) * 4];
                    const unsigned char* s4 = &block[(y * 4 + x) * ch];
                    if (ch == 1) { dst[0] = dst[1] = dst[2] = s4[0]; dst[3] = 255; }
                    else if (ch == 2) { dst[0] = s4[0]; dst[1] = s4[1]; dst[2] = 0; dst[3] = 255; }
                    else { dst[0] = s4[0]; dst[1] = s4[1]; dst[2] = s4[2]; dst[3] = s4[3]; }
                }
            }
            pos += blockBytes;
        }
    }
    env->ReleaseByteArrayElements(data, raw, JNI_ABORT);
    jintArray out = env->NewIntArray(width * height);
    if (!out) return nullptr;
    std::vector<jint> argb((size_t) width * height);
    for (size_t i = 0; i < argb.size(); ++i) {
        argb[i] = ((jint) rgba[i*4+3] << 24) | ((jint) rgba[i*4] << 16) | ((jint) rgba[i*4+1] << 8) | rgba[i*4+2];
    }
    env->SetIntArrayRegion(out, 0, width * height, argb.data());
    return out;
}

constexpr int kBlobCount = (int) (sizeof(BLOBS) / sizeof(BLOBS[0]));

std::string str(int id) {
    if (id < 0 || id >= kBlobCount) return std::string();
    const Blob& b = BLOBS[id];
    std::string out;
    out.reserve((size_t) b.len);
    for (int i = 0; i < b.len; ++i) out.push_back((char) (b.data[i] ^ KEY));
    return out;
}

std::string jstr(JNIEnv* env, jstring value) {
    if (!value) return std::string();
    const char* raw = env->GetStringUTFChars(value, nullptr);
    std::string out(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(value, raw);
    return out;
}

std::string num(double v) {
    char buf[40];
    std::snprintf(buf, sizeof(buf), "%.6f", v);
    return std::string(buf);
}

// 常量时间比较，避免一眼看出前缀
bool sameSecret(const std::string& a, const std::string& b) {
    if (a.size() != b.size()) return false;
    unsigned char diff = 0;
    for (size_t i = 0; i < a.size(); ++i) diff |= (unsigned char) (a[i] ^ b[i]);
    return diff == 0;
}

jstring n_dec(JNIEnv* env, jclass, jint id) { return env->NewStringUTF(str(id).c_str()); }

jstring n_cert(JNIEnv* env, jclass) { return env->NewStringUTF(str(8).c_str()); }


bool traced() {
    FILE* f = std::fopen("/proc/self/status", "r");
    if (!f) return true;
    char line[256];
    bool bad = false;
    while (std::fgets(line, sizeof(line), f)) {
        if (std::strncmp(line, "TracerPid:", 10) == 0) {
            bad = std::atoi(line + 10) != 0;
            break;
        }
    }
    std::fclose(f);
    return bad;
}

bool fridaLoaded() {
    FILE* f = std::fopen("/proc/self/maps", "r");
    if (!f) return true;
    char line[512];
    bool found = false;
    while (std::fgets(line, sizeof(line), f)) {
        if (std::strstr(line, "frida") || std::strstr(line, "gum-js") || std::strstr(line, "linjector")) {
            found = true;
            break;
        }
    }
    std::fclose(f);
    return found;
}

bool fridaPort(int port) {
    int fd = ::socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) return false;
    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_port = htons((uint16_t) port);
    addr.sin_addr.s_addr = inet_addr("127.0.0.1");
    timeval tv{0, 120000};
    ::setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
    bool open = ::connect(fd, (sockaddr*) &addr, sizeof(addr)) == 0;
    ::close(fd);
    return open;
}

jboolean n_verify(JNIEnv* env, jclass, jstring sig) {
    g_sigOk = sameSecret(jstr(env, sig), str(8)) && !traced() && !fridaLoaded() &&
              !fridaPort(27042) && !fridaPort(27043);
    return g_sigOk ? JNI_TRUE : JNI_FALSE;
}

jstring n_driverHum(JNIEnv* env, jclass, jdouble width, jdouble height, jdouble seat, jdoubleArray links) {
    if (!g_sigOk) return env->NewStringUTF("");
    std::string out = str(0) + "\n" + str(1) + "\n" + str(2) + "\n";
    out += num(width) + "\n" + num(height) + "\n" + str(3) + "\n" + num(seat) + "\n" + str(4) + "\n";
    jsize n = links ? env->GetArrayLength(links) : 0;
    if (n > 0) {
        std::vector<jdouble> values((size_t) n);
        env->GetDoubleArrayRegion(links, 0, n, values.data());
        for (jsize i = 0; i < n; ++i) out += num(values[(size_t) i]) + "\n";
    }
    out += str(5) + "\n1.4\n66\n1\n1\n0\n" + str(6) + "\n75\n";
    return env->NewStringUTF(out.c_str());
}

jstring n_modelChunk(JNIEnv* env, jclass, jstring fileName, jstring texture, jint alpha,
                     jobjectArray boneNames, jintArray boneIds) {
    if (!g_sigOk) return env->NewStringUTF("");
    std::string out = str(9) + "\n" + jstr(env, fileName) + "\n" + str(10) + "\n";
    jsize count = boneNames ? env->GetArrayLength(boneNames) : 0;
    jsize idCount = boneIds ? env->GetArrayLength(boneIds) : 0;
    for (jsize i = 0; i < count; ++i) {
        auto name = (jstring) env->GetObjectArrayElement(boneNames, i);
        std::string bone = jstr(env, name);
        if (name) env->DeleteLocalRef(name);
        jint id = 0;
        if (i < idCount) env->GetIntArrayRegion(boneIds, i, 1, &id);
        out += str(11) + "\n" + bone + "\n" + std::to_string(id) + "\n";
    }
    out += str(12) + "\n" + jstr(env, texture) + "\n0\n" + str(13) + "\n" + std::to_string((int) alpha) + "\n";
    return env->NewStringUTF(out.c_str());
}

// 静态导出：JNI_OnLoad 内 FindClass 在 ART 上取不到应用类加载器，
// RegisterNatives 会失败并使 System.loadLibrary 抛异常，故保留按名查找。
#define JNI_FN(name) extern "C" JNIEXPORT jstring JNICALL \
    Java_top_xzd1314_omsimod_core_Native_##name

JNI_FN(dec)(JNIEnv* env, jclass, jint id) { return n_dec(env, nullptr, id); }
JNI_FN(cert)(JNIEnv* env, jclass) { return n_cert(env, nullptr); }

extern "C" JNIEXPORT jintArray JNICALL
Java_top_xzd1314_omsimod_core_Native_decodeBc(
        JNIEnv* env, jclass, jbyteArray data, jint offset, jint width, jint height, jint format) {
    return n_decodeBc(env, nullptr, data, offset, width, height, format);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_top_xzd1314_omsimod_core_Native_verify(JNIEnv* env, jclass, jstring sig) {
    return n_verify(env, nullptr, sig);
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_driverHum(
        JNIEnv* env, jclass, jdouble width, jdouble height, jdouble seat, jdoubleArray links) {
    return n_driverHum(env, nullptr, width, height, seat, links);
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_xzd1314_omsimod_core_Native_modelChunk(
        JNIEnv* env, jclass, jstring fileName, jstring texture, jint alpha,
        jobjectArray boneNames, jintArray boneIds) {
    return n_modelChunk(env, nullptr, fileName, texture, alpha, boneNames, boneIds);
}

}  // namespace
