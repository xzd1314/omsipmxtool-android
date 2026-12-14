// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod.data

import top.xzd1314.omsimod.core.Obf
import java.net.HttpURLConnection
import java.net.URL

/**
 * 授权名单放在公开仓库里：应用启动拉取 jihuo.txt，命中设备码即视为已授权。
 *
 * 这是「挡普通用户」的轻量方案——名单是明文，拿到源码的人可以改客户端；
 * 但它不需要服务器、不需要数据库，改一行文本就能加人，适合小规模分发。
 */
object Allowlist {

    private val OWNER = Obf.dec(11555, 11553, 11583, 11626, 11624, 11626, 11631)
    private val REPO = Obf.dec(11555, 11553, 11583, 11626, 11624, 11626, 11631, 11637, 11580, 11570, 11567, 11571, 11566, 11577, 11637, 11570, 11572)
    private val BRANCH = Obf.dec(11574, 11578, 11570, 11573)
    private val FILE = Obf.dec(11569, 11570, 11571, 11566, 11572, 11637, 11567, 11555, 11567)

    private val HOST_RAW = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11561, 11578, 11564, 11637, 11580, 11570, 11567, 11571, 11566, 11577, 11566, 11560, 11582, 11561, 11576, 11572, 11573, 11567, 11582, 11573, 11567, 11637, 11576, 11572, 11574)
    private val HOST_GH_PROXY = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11580, 11571, 11638, 11563, 11561, 11572, 11555, 11554, 11637, 11576, 11572, 11574)
    private val HOST_GHFAST = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11580, 11571, 11581, 11578, 11560, 11567, 11637, 11567, 11572, 11563)
    private val HOST_JSDELIVR = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11576, 11583, 11573, 11637, 11569, 11560, 11583, 11582, 11575, 11570, 11565, 11561, 11637, 11573, 11582, 11567)
    private val HOST_PURGE = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11563, 11566, 11561, 11580, 11582, 11637, 11569, 11560, 11583, 11582, 11575, 11570, 11565, 11561, 11637, 11573, 11582, 11567)
    private val HOST_GITMIRROR = Obf.dec(11571, 11567, 11567, 11563, 11560, 11617, 11636, 11636, 11561, 11578, 11564, 11637, 11580, 11570, 11567, 11574, 11570, 11561, 11561, 11572, 11561, 11637, 11576, 11572, 11574)

    private val RAW = "$HOST_RAW/$OWNER/$REPO/$BRANCH/$FILE"
    private val JSDELIVR = "$HOST_JSDELIVR/gh/$OWNER/$REPO@$BRANCH/$FILE"

    private data class Source(val url: String, val purge: String? = null)

    /**
     * 顺序按实测：raw 最快但 CDN 约 100s 才更新；gh-proxy / ghfast 可用；
     * jsDelivr 会缓存很久，所以拉取前先打 purge 接口强制刷新（实测刷新后立即拿到新内容）；
     * gitmirror 在国内常见但本机网络 502，放最后兜底。
     */
    private val sources = listOf(
        Source(RAW),
        Source("$HOST_GH_PROXY/$RAW"),
        Source("$HOST_GHFAST/$RAW"),
        Source(JSDELIVR, purge = "$HOST_PURGE/gh/$OWNER/$REPO@$BRANCH/$FILE"),
        Source("$HOST_GITMIRROR/$OWNER/$REPO/$BRANCH/$FILE"),
    )

    enum class State { AUTHORIZED, NOT_LISTED, OFFLINE }

    data class Result(val state: State, val source: String = "", val detail: String = "")

    fun check(deviceCode: String): Result {
        val target = deviceCode.trim().lowercase()
        val failures = ArrayList<String>()
        for (source in sources) {
            source.purge?.let { purge -> runCatching { download(purge, timeout = 3000) } }
            val text = runCatching { download(source.url) }.getOrElse { exc ->
                failures.add("${host(source.url)}：${exc.message ?: "失败"}")
                null
            } ?: continue
            val codes = parse(text)
            if (codes.isEmpty()) {
                failures.add("${host(source.url)}：名单为空或格式不对")
                continue
            }
            return if (target in codes) {
                Result(State.AUTHORIZED, source.url)
            } else {
                Result(State.NOT_LISTED, source.url)
            }
        }
        return Result(State.OFFLINE, detail = failures.joinToString("；"))
    }

    private fun parse(text: String): Set<String> = text
        .removePrefix("\uFEFF")
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { it.substringBefore(' ').substringBefore('\t').lowercase() }
        .toSet()

    private fun host(url: String): String = runCatching { URL(url).host }.getOrDefault(url)

    private fun download(url: String, timeout: Int = 8000): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 6000
            connection.readTimeout = timeout
            connection.setRequestProperty("User-Agent", "omsimod-android")
            connection.setRequestProperty("Accept", "text/plain")
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) error("HTTP $code")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}