package io.legado.app.web

import android.graphics.Bitmap
import fi.iki.elonen.NanoHTTPD
import io.legado.app.api.ReturnData
import io.legado.app.api.controller.BookController
import io.legado.app.api.controller.BookSourceController
import io.legado.app.api.controller.ReplaceRuleController
import io.legado.app.api.controller.RssSourceController
import io.legado.app.data.appDb
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.model.tts.EdgeTtsEngine
import io.legado.app.service.WebService
import io.legado.app.utils.GSON
import io.legado.app.utils.LogUtils
import io.legado.app.utils.stackTraceStr
import io.legado.app.web.utils.AssetsWeb
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Pipe
import okio.buffer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

class HttpServer(port: Int) : NanoHTTPD(port) {
    private val assetsWeb = AssetsWeb("web")

    override fun serve(session: IHTTPSession): Response {
        WebService.serve()
        var returnData: ReturnData? = null
        val ct = ContentType(session.headers["content-type"]).tryUTF8()
        session.headers["content-type"] = ct.contentTypeHeader
        var uri = session.uri

        val startAt = System.currentTimeMillis()
        LogUtils.d(TAG) {
            "${session.method.name} - $uri - ${session.queryParameterString} - Start($startAt)"
        }

        // 根路径直接跳转到 Vue 版（带搜索、听书），老版界面仍可通过 /index.html 访问
        if (uri == "/" && session.method == Method.GET) {
            val redirect = newFixedLengthResponse(Response.Status.REDIRECT, "text/html", "")
            redirect.addHeader("Location", "/vue/")
            return redirect
        }

        // 媒体代理：有声书/视频源的音视频直链，带书源 header + Range 透传
        if (uri == "/media" && session.method == Method.GET) {
            return try {
                serveMedia(session)
            } catch (e: Exception) {
                LogUtils.d(TAG) { "media error: $e\n${e.stackTraceStr}" }
                mediaError("媒体代理失败: ${e.message}")
            }
        }

        try {
            when (session.method) {
                Method.OPTIONS -> {
                    val response = newFixedLengthResponse("")
                    response.addHeader("Access-Control-Allow-Methods", "POST")
                    response.addHeader("Access-Control-Allow-Headers", "content-type")
                    response.addHeader("Access-Control-Allow-Origin", session.headers["origin"])
                    //response.addHeader("Access-Control-Max-Age", "3600");
                    return response
                }

                Method.POST -> {
                    val files = HashMap<String, String>()
                    session.parseBody(files)
                    val postData = files["postData"]

                    returnData = runBlocking {
                        when (uri) {
                            "/saveBookSource" -> BookSourceController.saveSource(postData)
                            "/saveBookSources" -> BookSourceController.saveSources(postData)
                            "/saveSearchScope" -> BookSourceController.saveSearchScope(postData)
                            "/deleteBookSources" -> BookSourceController.deleteSources(postData)
                            "/saveBook" -> BookController.saveBook(postData)
                            "/deleteBook" -> BookController.deleteBook(postData)
                            "/saveBookProgress" -> BookController.saveBookProgress(postData)
                            "/addLocalBook" -> BookController.addLocalBook(session.parameters, files)
                            "/saveReadConfig" -> BookController.saveWebReadConfig(postData)
                            "/saveRssSource" -> RssSourceController.saveSource(postData)
                            "/saveRssSources" -> RssSourceController.saveSources(postData)
                            "/deleteRssSources" -> RssSourceController.deleteSources(postData)
                            "/saveReplaceRule" -> ReplaceRuleController.saveRule(postData)
                            "/deleteReplaceRule" -> ReplaceRuleController.delete(postData)
                            "/testReplaceRule" -> ReplaceRuleController.testRule(postData)
                            else -> null
                        }
                    }
                }

                Method.GET -> {
                    val parameters = session.parameters

                    returnData = when (uri) {
                        "/getBookSource" -> BookSourceController.getSource(parameters)
                        "/getBookSources" -> BookSourceController.sources
                        "/getSearchScope" -> BookSourceController.searchScope
                        "/getBookshelf" -> BookController.bookshelf
                        "/getChapterList" -> BookController.getChapterList(parameters)
                        "/refreshToc" -> BookController.refreshToc(parameters)
                        "/getBookContent" -> BookController.getBookContent(parameters)
                        "/getMediaUrl" -> BookController.getMediaUrl(parameters)
                        "/cover" -> BookController.getCover(parameters)
                        "/image" -> BookController.getImg(parameters)
                        "/getReadConfig" -> BookController.getWebReadConfig()
                        "/tts" -> {
                            val text = parameters["text"]?.firstOrNull().orEmpty()
                            val voice = parameters["voice"]?.firstOrNull().orEmpty()
                                .ifBlank { "云希" }
                            val speed = parameters["speed"]?.firstOrNull()?.toIntOrNull() ?: 10
                            if (text.isBlank()) {
                                ReturnData().setErrorMsg("text 不能为空")
                            } else {
                                runCatching {
                                    ReturnData().setData(
                                        EdgeTtsEngine.synthesize("edge://$voice", text, speed)
                                    )
                                }.getOrElse {
                                    ReturnData().setErrorMsg("TTS合成失败: ${it.message}")
                                }
                            }
                        }
                        "/getRssSource" -> RssSourceController.getSource(parameters)
                        "/getRssSources" -> RssSourceController.sources
                        "/getReplaceRules" -> ReplaceRuleController.allRules
                        else -> null
                    }
                }

                else -> Unit
            }

            if (returnData == null) {
                if (uri.endsWith("/"))
                    uri += "index.html"
                return assetsWeb.getResponse(uri)
            }

            val response = if (returnData.data is ByteArray) {
                val bytes = returnData.data as ByteArray
                newFixedLengthResponse(
                    Response.Status.OK,
                    "audio/mpeg",
                    ByteArrayInputStream(bytes),
                    bytes.size.toLong()
                )
            } else if (returnData.data is Bitmap) {
                val outputStream = ByteArrayOutputStream()
                (returnData.data as Bitmap).compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                val byteArray = outputStream.toByteArray()
                outputStream.close()
                val inputStream = ByteArrayInputStream(byteArray)
                newFixedLengthResponse(
                    Response.Status.OK,
                    "image/png",
                    inputStream,
                    byteArray.size.toLong()
                )
            } else {
                val data = returnData.data
                if (data is List<*> && data.size > 3000) {
                    val pipe = Pipe(16 * 1024)
                    Coroutine.async {
                        pipe.sink.buffer().outputStream().bufferedWriter(Charsets.UTF_8).use {
                            GSON.toJson(returnData, it)
                        }
                    }
                    newChunkedResponse(
                        Response.Status.OK,
                        "application/json",
                        pipe.source.buffer().inputStream()
                    )
                } else {
                    newFixedLengthResponse(GSON.toJson(returnData))
                }
            }
            response.addHeader("Access-Control-Allow-Methods", "GET, POST")
            response.addHeader("Access-Control-Allow-Origin", session.headers["origin"])
            LogUtils.d(TAG) {
                "${session.method.name} - $uri - ${session.queryParameterString} - End($startAt)"
            }
            return response
        } catch (e: Exception) {
            LogUtils.d(TAG) {
                "${session.method.name} - $uri - ${session.queryParameterString} - Error End($startAt)\n$e\n${e.stackTraceStr}"
            }
            return newFixedLengthResponse(e.message)
        }

    }

    /* ---------------- 媒体代理（有声书 / 视频源音视频直链） ---------------- */
    private val mediaClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    // 书籍/书源缓存，避免每次 Range 请求都查库
    private var mediaBookUrl: String? = null
    private var mediaBook: Book? = null
    private var mediaBookSource: BookSource? = null

    private fun mediaError(
        msg: String,
        status: Response.IStatus = Response.Status.NOT_FOUND
    ): Response {
        return newFixedLengthResponse(
            status,
            "application/json",
            GSON.toJson(ReturnData().setErrorMsg(msg))
        )
    }

    /**
     * 代理音视频直链：透传书源请求头（防盗链）与 Range（拖动进度条），
     * 上游返回 206 时同样回 206，并透传 Content-Range。
     */
    private fun serveMedia(session: IHTTPSession): Response {
        val parameters = session.parameters
        val mediaUrl = parameters["path"]?.firstOrNull()?.trim().orEmpty()
        if (mediaUrl.isEmpty()) return mediaError("参数 path（媒体链接）不能为空")
        if (!mediaUrl.startsWith("http://", true) && !mediaUrl.startsWith("https://", true)) {
            return mediaError("只支持 http/https 链接")
        }

        val bookUrl = parameters["url"]?.firstOrNull()
        val bookSource = if (bookUrl.isNullOrEmpty()) {
            null
        } else {
            if (mediaBookUrl != bookUrl) {
                mediaBook = appDb.bookDao.getBook(bookUrl)
                mediaBookSource = mediaBook?.let { appDb.bookSourceDao.getBookSource(it.origin) }
                mediaBookUrl = bookUrl
            }
            mediaBookSource
        }

        val headerMap = runCatching { bookSource?.getHeaderMap(false) }.getOrNull().orEmpty()
        val requestBuilder = Request.Builder().url(mediaUrl).get()
        headerMap.forEach { (key, value) ->
            if (key.isBlank() || value.isBlank()) return@forEach
            runCatching { requestBuilder.header(key, value) }
        }
        if (headerMap.keys.none { it.equals("User-Agent", true) }) {
            requestBuilder.header("User-Agent", DEFAULT_UA)
        }
        session.headers["range"]?.takeIf { it.isNotBlank() }?.let {
            requestBuilder.header("Range", it)
        }

        val response = mediaClient.newCall(requestBuilder.build()).execute()
        val body = response.body
        if (body == null) {
            runCatching { response.close() }
            return mediaError("上游无响应体")
        }
        if (response.code != 206 && !response.isSuccessful) {
            runCatching { response.close() }
            return mediaError("上游返回 HTTP ${response.code}")
        }

        val mime = body.contentType()?.toString() ?: guessMime(mediaUrl)
        val length = body.contentLength()
        val input: InputStream = object : FilterInputStream(body.byteStream()) {
            override fun close() {
                runCatching { super.close() }
                runCatching { response.close() }
            }
        }
        val status = if (response.code == 206) {
            Response.Status.PARTIAL_CONTENT
        } else {
            Response.Status.OK
        }
        val nanoResponse = if (length >= 0L) {
            newFixedLengthResponse(status, mime, input, length)
        } else {
            newChunkedResponse(status, mime, input)
        }
        nanoResponse.addHeader("Accept-Ranges", "bytes")
        response.header("Content-Range")?.let {
            nanoResponse.addHeader("Content-Range", it)
        }
        nanoResponse.addHeader("Access-Control-Allow-Origin", session.headers["origin"] ?: "*")
        return nanoResponse
    }

    private fun guessMime(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m4a") -> "audio/mp4"
            path.endsWith(".aac") -> "audio/aac"
            path.endsWith(".flac") -> "audio/flac"
            path.endsWith(".wav") -> "audio/wav"
            path.endsWith(".ogg") || path.endsWith(".opus") -> "audio/ogg"
            path.endsWith(".mp4") -> "video/mp4"
            else -> "audio/mpeg"
        }
    }

    companion object {
        private const val TAG = "HttpServer"
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    }

}
