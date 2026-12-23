package io.legado.app.model.tts

import io.legado.app.exception.NoStackTraceException
import android.util.Log
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 内置 Edge TTS 引擎（微软 ReadAloud 协议，移植自 edge-tts 7.x）。
 * 读Plus 在线朗读配置 url 写 "edge://晓晓" 即走本引擎，App 内直接合成，无需外部服务。
 *
 * 用法：
 *   url = "edge://晓晓"                     默认语速（随 App 朗读速度）
 *   url = "edge://云扬?rate=+20%"          固定语速（可选）
 * 音色名见 voiceMap，也可直接写 voiceId（如 "edge://zh-CN-XiaoxiaoNeural"）
 */
object EdgeTtsEngine {

    // 自建干净 client：不挂 legado 全局拦截器（其强制注入的 Connection:Keep-Alive 会破坏 WebSocket 的 101 升级握手）。
    // WebSocket 升级要求 Connection:Upgrade，被 Keep-Alive 覆盖后微软会拒接 → onFailure。
    private val okClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    // edge-tts 7.x 的协议常量（与 constants.py 对齐）
    private const val CHROMIUM_FULL = "143.0.3650.75"
    private const val CHROMIUM_MAJOR = "143"
    private const val GEC_VERSION = "2-$CHROMIUM_FULL"
    private const val BASE = "speech.platform.bing.com/consumer/speech/synthesize/readaloud"

    private val userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/$CHROMIUM_MAJOR.0.0.0 Safari/537.36 " +
            "Edg/$CHROMIUM_MAJOR.0.0.0"

    private val secChUa =
        "\" Not;A Brand\";v=\"99\", \"Microsoft Edge\";v=\"$CHROMIUM_MAJOR\", " +
                "\"Chromium\";v=\"$CHROMIUM_MAJOR\""

    private val voiceMap = mapOf(
        "晓晓" to "zh-CN-XiaoxiaoNeural",
        "晓辰" to "zh-CN-XiaochenNeural",
        "晓伊" to "zh-CN-XiaoyiNeural",
        "云扬" to "zh-CN-YunyangNeural",
        "云希" to "zh-CN-YunxiNeural",
        "云健" to "zh-CN-YunjianNeural"
    )

    /** 时钟偏移修正（403 时按服务器时间重算），单位秒 */
    @Volatile
    private var clockSkewSec = 0.0

    fun synthesize(url: String, speakText: String, speakSpeed: Int): ByteArray {
        val q = url.substringAfter("edge://", "")
        val voiceKey = q.substringBefore("?").trim()
        val params = q.substringAfter("?", "").split("&").filter { it.isNotEmpty() }
        val ratePct = params.firstOrNull { it.startsWith("rate=") }?.substringAfter("rate=")
            ?: run {
                val pct = ((speakSpeed - 10) * 2).coerceIn(-50, 50)
                if (pct >= 0) "+$pct%" else "$pct%"
            }
        val voiceId = voiceMap[voiceKey] ?: voiceKey
        val cleanText = cleanText(speakText)

        return runWithRetries { wsSynthesize(voiceId, cleanText, ratePct) }
    }

    private fun runWithRetries(block: () -> ByteArray): ByteArray {
        var lastErr: Exception? = null
        repeat(3) { attempt ->
            try {
                val b = block()
                if (b.size < 400) throw NoStackTraceException("内置Edge TTS返回音频过短(${b.size}B)")
                return b
            } catch (e: Exception) {
                lastErr = e
                if (attempt < 2) Thread.sleep(3000L)
            }
        }
        throw NoStackTraceException("内置Edge TTS失败: ${lastErr?.message}")
    }

    /** edge-tts 原文：过滤控制字符（保留 \t\n\r，删除其余 C0） */
    private fun cleanText(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val code = c.code
            if ((0 <= code && code <= 8) || (11 <= code && code <= 12) || (14 <= code && code <= 31)) {
                continue
            }
            sb.append(c)
        }
        return sb.toString()
    }

    /** 与 edge-tts Python 原文 date_to_string() 完全一致的微软时间戳格式（注意：无逗号、4位年、GMT+0000 尾巴） */
    private fun edgeTs(skewSec: Double): String {
        val sdf = SimpleDateFormat("EEE dd MMM yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val epochMs = ((System.currentTimeMillis() / 1000.0 + skewSec).toLong()) * 1000L
        return sdf.format(java.util.Date(epochMs))
    }

    private fun wsSynthesize(voiceId: String, text: String, ratePct: String): ByteArray {
        // Python connect_id(): uuid4().hex，无连字符
        val connId = UUID.randomUUID().toString().replace("-", "")
        val ts = edgeTs(clockSkewSec)
        val muid = muid()
        val gec = EdgeGec.generateSecMsGecV2(System.currentTimeMillis() / 1000.0 + clockSkewSec)

        // OkHttp newWebSocket 要求 https 的 HttpUrl（内部自动做 101 升级）；
        // 写成 wss:// 会让 toHttpUrl() 解析为 null 并抛 "Expected URL scheme http/https"。
        val wsUrl = "https://$BASE/edge/v1?TrustedClientToken=${EdgeGec.TOKEN}" +
                "&ConnectionId=$connId" +
                "&Sec-MS-GEC=$gec" +
                "&Sec-MS-GEC-Version=$GEC_VERSION"

        val chunks = ArrayList<ByteArray>()
        val done = CountDownLatch(1)
        val ok = AtomicBoolean(false)
        val err = AtomicBoolean(false)

        // speech.config 指令（boundary 默认 SentenceBoundary）
        val commandMsg = buildString {
            append("X-Timestamp:").append(ts).append("\r\n")
            append("Content-Type:application/json; charset=utf-8\r\n")
            append("Path:speech.config\r\n\r\n")
            append("{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":")
            append("{\"sentenceBoundaryEnabled\":\"true\",\"wordBoundaryEnabled\":\"false\"},")
            append("\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}")
        }
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                "<voice name='$voiceId'>" +
                "<prosody pitch='+0Hz' rate='$ratePct' volume='+0%'>" +
                text + "</prosody></voice></speak>"
        val ssmlMsg = buildString {
            append("X-RequestId:").append(connId).append("\r\n")
            append("Content-Type:application/ssml+xml\r\n")
            append("X-Timestamp:").append(ts).append("Z\r\n")   // 微软 Edge 的已知 bug：带 Z
            append("Path:ssml\r\n\r\n")
            append(ssml)
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                runCatching {
                    webSocket.send(commandMsg)
                    webSocket.send(ssmlMsg)
                }.onFailure {
                    err.set(true); done.countDown()
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                if (bytes.size < 2) return
                val head = bytes.toByteArray()
                val headerLength = ((head[0].toInt() and 0xFF) shl 8) or (head[1].toInt() and 0xFF)
                // Python get_headers_and_data: payload = 整帧[headerLength + 2:]（offset 从帧起算）
                if (headerLength + 2 > bytes.size) return
                val payload = bytes.substring(headerLength + 2).toByteArray()
                if (payload.isEmpty()) return
                synchronized(chunks) { chunks.add(payload) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("Path:turn.end")) { ok.set(true); done.countDown() }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e("EdgeTts", "WS onFailure: ${t.message} httpCode=${response?.code}", t)
                err.set(true); done.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!ok.get() && !err.get()) { ok.set(true); done.countDown() }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, "")
            }
        }

        val request = Request.Builder().url(wsUrl.toHttpUrl())
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "gzip, deflate, br, zstd")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("Sec-WebSocket-Version", "13")
            .header("Authority", "speech.platform.bing.com")
            .header("Sec-CH-UA", secChUa)
            .header("Sec-CH-UA-Mobile", "?0")
            .header("Accept", "*/*")
            .header("Sec-Fetch-Site", "none")
            .header("Sec-Fetch-Mode", "cors")
            .header("Sec-Fetch-Dest", "empty")
            .header("Cookie", "muid=$muid;")
            .build()
        val ws = okClient.newWebSocket(request, listener)
        try {
            if (!done.await(90, TimeUnit.SECONDS)) {
                throw NoStackTraceException("内置Edge TTS 超时(90s)")
            }
        } finally {
            ws.close(1000, "done")
        }
        if (err.get() || !ok.get()) {
            adjustClockSkew()
            throw NoStackTraceException("内置Edge TTS WebSocket 失败(已尝试修正时钟偏移)")
        }
        val all = synchronized(chunks) {
            val total = chunks.sumOf { it.size }
            val out = ByteArray(total)
            var o = 0
            chunks.forEach { System.arraycopy(it, 0, out, o, it.size); o += it.size }
            out
        }
        if (all.isEmpty()) throw NoStackTraceException("内置Edge TTS 未收到音频(无网络或参数错误)")
        return all
    }

    /** Python generate_muid(): secrets.token_hex(16).upper() = 32 位大写 hex */
    private fun muid(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02X".format(it) }
    }

    private fun adjustClockSkew() {
        if (clockSkewSec != 0.0) return
        runCatching {
            val resp = okClient.newCall(
                Request.Builder().url(
                    "https://$BASE/voices/list?trustedclienttoken=${EdgeGec.TOKEN}"
                ).header("User-Agent", userAgent).build()
            ).execute()
            val date = resp.header("Date")
            resp.close()
            if (date.isNullOrBlank()) return
            val parser = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
            parser.timeZone = TimeZone.getTimeZone("UTC")
            val serverMs = parser.parse(date)?.time ?: return
            clockSkewSec = (serverMs - System.currentTimeMillis()) / 1000.0
        }
    }
}
