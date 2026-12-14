// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import android.provider.Settings
import android.util.Base64
import org.json.JSONObject
import top.xzd1314.omsimod.BuildConfig
import top.xzd1314.omsimod.core.Native
import top.xzd1314.omsimod.core.Obf
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Client-side integrity and licensing checks.
 *
 * This raises the cost of casual repackaging and key sharing; it cannot make a
 * distributed APK uncrackable – anything the CPU can verify, a determined user
 * can patch. Treat it as one layer, not as proof of security.
 */
object Guard {

    /** SHA-256 of the release signing certificate, lower-case hex. */
    private val RELEASE_CERT_SHA256: String
        get() = if (Native.available) Native.cert() else Obf.dec(11619, 11618, 11626, 11618, 11630, 11628, 11577, 11583, 11626, 11576, 11581, 11626, 11628, 11583, 11625, 11577, 11627, 11619, 11578, 11627, 11626, 11629, 11625, 11626, 11581, 11618, 11619, 11626, 11630, 11578, 11624, 11619, 11624, 11628, 11577, 11618, 11625, 11576, 11630, 11619, 11629, 11582, 11624, 11619, 11576, 11631, 11582, 11625, 11582, 11619, 11627, 11576, 11627, 11583, 11630, 11577, 11626, 11631, 11626, 11619, 11630, 11582, 11578, 11628)

    /** RSA-2048 public key (SPKI, base64) that verifies activation codes. */
    private const val LICENSE_PUBLIC_KEY =
        "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA7tIAQ/loTXDarOMUyAnurBR45pMn5EWvq6JBKsVOt3pm" +
            "LNc15T1nOnAJVKJbTIXe//2dgj8Q96v7fARBh+H784PQa6tzGO5s0+2hZNJrav8KrFOZIFuCzJh9lSspjENeuB/Dk" +
            "pjmEzCYqiNRMKotxX5fEhh4Hi70GZTt/upr4CVy0NCQ+469psH38pgTzCUS2KIvx5pI/wOeGX5h6mdxxj589uHC2Dfv" +
            "BVQVhwgbp1bvKCCPPyP3EJ8x33bh6vPvsZB344W5z/9sN1O5l/5oPez2PZ5wqFNHoxTL8dwLzsQI9tEKZj4pSqBSrnB" +
            "jRr8bUbSgz6hp0GeAKLUuc3e12QIDAQAB"

    const val TRIAL_LIMIT = 5

    private const val PREFS = "omsimod"
    private const val KEY_TOKEN = "license_token"
    private const val KEY_TRIAL = "trial_blob"

    data class LicenseStatus(
        val valid: Boolean,
        val plan: String = "试用",
        val expiresAt: Long = 0L,
        val message: String = "未激活",
    )

    // ------------------------------------------------------------- integrity

    fun certificateSha256(context: Context): String {
        val signature = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo
                ?.apkContentsSigners
                ?.firstOrNull()
        } else {
            @Suppress("DEPRECATION")
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                .signatures
                ?.firstOrNull()
        } ?: return ""
        return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    fun isTampered(context: Context): Boolean {
        if (BuildConfig.DEBUG) {
            // debug 包签名不同，只为让 native 模板可用，不做判定
            if (Native.available) runCatching { Native.verify(RELEASE_CERT_SHA256) }
            return false
        }
        val actual = certificateSha256(context)
        if (actual.isEmpty()) return false
        val ok = if (Native.available) {
            runCatching { Native.verify(actual) }.getOrDefault(false)
        } else {
            actual == RELEASE_CERT_SHA256
        }
        return !ok
    }

    fun isUnderDebugger(): Boolean {
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) return true
        return runCatching {
            File("/proc/self/status").readLines()
                .firstOrNull { it.startsWith("TracerPid:") }
                ?.substringAfter(':')
                ?.trim()
                ?.toIntOrNull()
                ?.let { it != 0 } ?: false
        }.getOrDefault(false)
    }

    fun isRooted(): Boolean {
        val paths = listOf(
            "/system/app/Superuser.apk", "/system/xbin/su", "/system/bin/su",
            "/sbin/su", "/su/bin/su", "/magisk/.core/bin/su", "/data/adb/magisk",
        )
        if (paths.any { runCatching { File(it).exists() }.getOrDefault(false) }) return true
        val paths2 = System.getenv("PATH")?.split(File.pathSeparator) ?: emptyList()
        return paths2.any { runCatching { File(it, "su").canExecute() }.getOrDefault(false) }
    }

    fun isEmulator(): Boolean {
        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        return fingerprint.startsWith("generic") ||
            fingerprint.contains("emulator") ||
            fingerprint.contains("sdk_gphone") ||
            model.contains("sdk") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            Build.PRODUCT.contains("sdk", ignoreCase = true)
    }

    // --------------------------------------------------------------- identity

    fun deviceId(context: Context): String {
        @Suppress("DEPRECATION", "HardwareIds")
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        val material = "$androidId|${context.packageName}|$RELEASE_CERT_SHA256"
        return MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun hmac(key: String, value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun trialKey(context: Context) = hmac(deviceId(context), "trial-key-v1")

    // ---------------------------------------------------------------- license

    fun licenseStatus(context: Context): LicenseStatus {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_TOKEN, null)
            ?: return LicenseStatus(false, message = "未激活（剩余试用 ${trialRemaining(context)} 次）")
        val parsed = verifyToken(token, context)
            ?: return LicenseStatus(false, message = "激活码无效或不属于本机")
        return parsed
    }

    private fun verifyToken(token: String, context: Context): LicenseStatus? {
        val parts = token.trim().split('.')
        if (parts.size != 2) return null
        val payload = runCatching { Base64.decode(parts[0], Base64.URL_SAFE or Base64.NO_WRAP) }.getOrNull() ?: return null
        val signature = runCatching { Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP) }.getOrNull() ?: return null
        val verified = runCatching {
            val key = KeyFactory.getInstance("RSA").generatePublic(
                X509EncodedKeySpec(Base64.decode(LICENSE_PUBLIC_KEY, Base64.DEFAULT)),
            )
            Signature.getInstance("SHA256withRSA").apply {
                initVerify(key)
                update(payload)
            }.verify(signature)
        }.getOrDefault(false)
        if (!verified) return null
        val json = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull() ?: return null
        val device = json.optString("device", "")
        if (device != "any" && device != deviceId(context)) return null
        val expiresAt = json.optLong("exp", 0L)
        val now = System.currentTimeMillis() / 1000
        if (expiresAt in 1 until now) {
            return LicenseStatus(false, "过期", expiresAt, "激活码已过期")
        }
        return LicenseStatus(
            valid = true,
            plan = json.optString("plan", "正式版"),
            expiresAt = expiresAt,
            message = if (expiresAt == 0L) "已激活（永久）" else "已激活",
        )
    }

    fun activate(context: Context, token: String): LicenseStatus {
        val status = verifyToken(token, context) ?: return LicenseStatus(false, message = "激活码无效或不属于本机")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TOKEN, token.trim()).apply()
        return status
    }

    fun deactivate(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_TOKEN).apply()
    }

    // ------------------------------------------------------------------ trial

    fun trialRemaining(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val blob = prefs.getString(KEY_TRIAL, null) ?: return TRIAL_LIMIT
        val parts = blob.split(':')
        if (parts.size != 2) return 0
        val used = parts[0].toIntOrNull() ?: return 0
        val expected = hmac(trialKey(context), parts[0])
        if (expected != parts[1]) return 0
        return (TRIAL_LIMIT - used).coerceAtLeast(0)
    }

    fun consumeTrial(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val used = (TRIAL_LIMIT - trialRemaining(context)).coerceAtLeast(0) + 1
        val value = used.toString()
        prefs.edit().putString(KEY_TRIAL, "$value:${hmac(trialKey(context), value)}").apply()
    }

    data class Gate(val allowed: Boolean, val message: String)

    /** Called right before a conversion starts. */
    fun gate(context: Context): Gate {
        if (isTampered(context)) {
            return Gate(false, "应用签名校验失败：安装包可能已被修改，请从官方渠道重新安装")
        }
        if (isUnderDebugger()) {
            return Gate(false, "检测到调试器，转换已中止。请关闭调试工具后重启应用")
        }
        return Gate(true, "")
    }
}