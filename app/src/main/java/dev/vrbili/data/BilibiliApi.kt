package dev.vrbili.data

import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Small, dependency-free client for the public web endpoints used by the first UI slice.
 *
 * These are unofficial web endpoints. Bilibili may require a valid cookie, WBI signature,
 * or a different CDN request policy for some accounts, regions, and qualities. The API therefore
 * exposes errors to the caller instead of returning placeholder data. Calls are single HTTP
 * requests and should be made through this class one at a time to avoid unnecessary load.
 */
class BilibiliApi(
    private val connectTimeoutMillis: Int = DEFAULT_CONNECT_TIMEOUT_MILLIS,
    private val readTimeoutMillis: Int = DEFAULT_READ_TIMEOUT_MILLIS,
) {
    private val requestMutex = Mutex()

    /** Uses only the user's own official WebView session and verifies the server's isLogin flag. */
    suspend fun accountName(): String? = withContext(Dispatchers.IO) {
        val data = getJson("/x/web-interface/nav", emptyMap()).optJSONObject("data")
        if (data?.optBoolean("isLogin") == true) data.optString("uname").takeIf { it.isNotBlank() } else null
    }

    suspend fun popular(page: Int = 1, pageSize: Int = 20): List<VideoCard> =
        withContext(Dispatchers.IO) {
            validatePage(page, pageSize)
            val root = getJson(
                "/x/web-interface/popular",
                mapOf("pn" to page.toString(), "ps" to pageSize.toString()),
            )
            val list = root.getJSONObject("data").optJSONArray("list")
                ?: throw BilibiliApiException("热门列表响应缺少 data.list")
            buildList(list.length()) {
                for (index in 0 until list.length()) add(parseVideoCard(list.getJSONObject(index)))
            }
        }

    suspend fun searchVideos(
        keyword: String,
        page: Int = 1,
        pageSize: Int = 20,
    ): List<VideoCard> = withContext(Dispatchers.IO) {
        validatePage(page, pageSize)
        require(keyword.isNotBlank()) { "搜索关键词不能为空" }
        val root = getJson(
            "/x/web-interface/search/type",
            mapOf(
                "search_type" to "video",
                "keyword" to keyword.trim(),
                "page" to page.toString(),
                "page_size" to pageSize.toString(),
            ),
        )
        val data = root.optJSONObject("data")
            ?: throw BilibiliApiException("搜索响应缺少 data")
        val items = findVideoItems(data)
            ?: throw BilibiliApiException("搜索响应缺少视频列表")
        parseVideoItems(items, ::parseSearchVideoCard)
    }

    suspend fun regionVideos(
        rid: Int,
        page: Int = 1,
        pageSize: Int = 20,
    ): List<VideoCard> = withContext(Dispatchers.IO) {
        validatePage(page, pageSize)
        require(rid > 0) { "rid must be positive" }
        val root = getJson(
            "/x/web-interface/ranking/v2",
            mapOf("rid" to rid.toString(), "type" to "all"),
        )
        val data = root.optJSONObject("data")
            ?: throw BilibiliApiException("分区排行响应缺少 data")
        val items = findVideoItems(data)
            ?: throw BilibiliApiException("分区排行响应缺少视频列表")
        val cards = parseVideoItems(items, ::parseVideoCard)
        val start = (page - 1).toLong() * pageSize
        if (start >= cards.size) emptyList() else cards.drop(start.toInt()).take(pageSize)
    }

    suspend fun danmaku(cid: Long): List<Danmaku> = withContext(Dispatchers.IO) {
        require(cid > 0) { "cid must be positive" }
        val xml = requestMutex.withLock {
            fetchBytes("https://comment.bilibili.com/$cid.xml", MAX_DANMAKU_BYTES)
        }
        parseDanmakuXml(xml)
    }

    suspend fun comments(aid: Long, page: Int = 1): List<VideoComment> =
        withContext(Dispatchers.IO) {
            require(aid > 0) { "aid must be positive" }
            require(page > 0) { "page must be positive" }
            val root = getJson(
                "/x/v2/reply",
                mapOf("type" to "1", "oid" to aid.toString(), "pn" to page.toString(), "ps" to "20"),
            )
            val data = root.optJSONObject("data")
                ?: throw BilibiliApiException("评论响应缺少 data")
            val replies = data.optJSONArray("replies") ?: run {
                val info = data.optJSONObject("page")
                if (info == null || info.optInt("num") != page || info.optInt("size") <= 0) {
                    throw BilibiliApiException("B站暂未提供评论内容，请稍后重试")
                }
                if (info.optLong("count") > (page - 1L) * info.optInt("size")) {
                    throw BilibiliApiException("B站返回评论数但未提供评论内容，当前公开评论接口不可用")
                }
                return@withContext emptyList()
            }
            buildList(replies.length()) {
                for (index in 0 until replies.length()) {
                    val reply = replies.optJSONObject(index) ?: continue
                    val member = reply.optJSONObject("member")
                    val content = reply.optJSONObject("content")
                    val rpid = reply.optLong("rpid")
                    if (rpid <= 0L) continue
                    add(
                        VideoComment(
                            rpid = rpid,
                            author = member?.optString("uname", "匿名用户") ?: "匿名用户",
                            avatarUrl = normalizeImageUrl(member?.optString("avatar").orEmpty()),
                            message = content?.optString("message").orEmpty(),
                            likes = reply.optLong("like"),
                            publishedAtSeconds = reply.optLong("ctime"),
                        ),
                    )
                }
            }
        }

    suspend fun detail(bvid: String): VideoDetail = withContext(Dispatchers.IO) {
        val normalized = normalizeBvid(bvid)
        val root = getJson("/x/web-interface/view", mapOf("bvid" to normalized))
        val data = root.getJSONObject("data")
        val pagesJson = data.optJSONArray("pages") ?: JSONArray()
        val pages = buildList(pagesJson.length()) {
            for (index in 0 until pagesJson.length()) {
                val page = pagesJson.getJSONObject(index)
                add(
                    VideoPage(
                        page = page.optInt("page", index + 1),
                        cid = page.optLong("cid"),
                        partTitle = page.optString("part", "P${index + 1}"),
                        durationSeconds = page.optInt("duration"),
                    ),
                )
            }
        }
        val card = parseVideoCard(data)
        VideoDetail(card, pages, data.optString("desc"))
    }

    /**
     * Prefers muxed DURL when available, otherwise returns the best DASH video track with its
     * companion audio track. The two MP4 streams can be joined by Media3 MergingMediaSource.
     */
    suspend fun playSource(
        bvid: String,
        cid: Long,
        quality: Int = 80,
        page: Int? = null,
    ): List<PlaySource> = withContext(Dispatchers.IO) {
        require(cid > 0) { "cid must be positive" }
        val params = linkedMapOf(
            "bvid" to normalizeBvid(bvid),
            "cid" to cid.toString(),
            "qn" to quality.coerceIn(6, 127).toString(),
            "fnval" to "16",
            "fnver" to "0",
            "fourk" to "1",
            "otype" to "json",
        )
        if (page != null) params["page"] = page.toString()
        val data = getJson("/x/player/playurl", params).getJSONObject("data")
        val durl = data.optJSONArray("durl")
        if (durl != null && durl.length() > 0) return@withContext parseDurl(data, durl, quality)

        val dash = data.optJSONObject("dash")
            ?: throw BilibiliApiException("播放响应既没有 DURL，也没有 DASH")
        val videos = dash.optJSONArray("video")
            ?: throw BilibiliApiException("DASH 响应缺少视频轨道")
        val audios = dash.optJSONArray("audio")
            ?: throw BilibiliApiException("DASH 响应缺少音频轨道")
        val videoTracks = (0 until videos.length()).mapNotNull(videos::optJSONObject)
            .filter { it.optInt("id") > 0 && it.mediaUrl().isNotEmpty() }
        val requested = quality.coerceIn(6, 127)
        val tier = videoTracks.map { it.optInt("id") }
        val chosen = tier.filter { it <= requested }.maxOrNull() ?: tier.minOrNull()
        // Prefer AVC at the chosen resolution for older phones without hardware HEVC/AV1.
        val selectedVideo = videoTracks.filter { it.optInt("id") == chosen }
            .maxByOrNull { if (it.optString("codecs").startsWith("avc")) 1 else 0 }
            ?: throw BilibiliApiException("DASH 响应没有可用的视频轨道")
        val audioTrack = (0 until audios.length()).mapNotNull(audios::optJSONObject)
            .filter { it.mediaUrl().isNotEmpty() }
            .maxByOrNull { it.optLong("bandwidth") }
            ?: throw BilibiliApiException("DASH 响应没有可用的音频轨道")
        listOf(
            PlaySource(
                url = selectedVideo.mediaUrl(),
                backupUrls = selectedVideo.optJSONArray("backupUrl")?.toStringList()
                    ?: selectedVideo.optJSONArray("backup_url")?.toStringList().orEmpty(),
                quality = selectedVideo.optInt("id", quality),
                qualityLabel = qualityLabel(selectedVideo.optInt("id", quality)),
                format = "dash",
                mimeType = selectedVideo.optString("mimeType", selectedVideo.optString("mime_type", "video/mp4")),
                durationMilliseconds = data.optLong("timelength"),
                audioUrl = audioTrack.mediaUrl(),
            ),
        )
    }

    private fun JSONObject.mediaUrl(): String = optString("baseUrl").ifBlank { optString("base_url") }
        .takeIf { it.startsWith("https://") || it.startsWith("http://") }.orEmpty()

    private fun parseDurl(data: JSONObject, durl: JSONArray, requestedQuality: Int): List<PlaySource> =
        buildList(durl.length()) {
            for (index in 0 until durl.length()) {
                val stream = durl.optJSONObject(index) ?: continue
                val url = stream.optString("url")
                if (url.isBlank()) continue
                val backups = stream.optJSONArray("backup_url")?.toStringList().orEmpty()
                add(
                    PlaySource(
                        url = url,
                        backupUrls = backups,
                        quality = data.optInt("quality", requestedQuality),
                        qualityLabel = qualityLabel(data.optInt("quality", requestedQuality)),
                        format = data.optString("format", "unknown"),
                        mimeType = data.optString("mime_type", "video/mp4"),
                        durationMilliseconds = stream.optLong("length"),
                    ),
                )
            }
        }.ifEmpty { throw BilibiliApiException("播放响应没有可用的 DURL") }

    private suspend fun getJson(path: String, parameters: Map<String, String>): JSONObject =
        requestMutex.withLock { getJsonBlocking(path, parameters) }

    private fun getJsonBlocking(path: String, parameters: Map<String, String>): JSONObject {
        val query = parameters.entries.joinToString("&") { "${Uri.encode(it.key)}=${Uri.encode(it.value)}" }
        val url = BASE_URL + path + if (query.isEmpty()) "" else "?$query"
        val body = fetchBytes(url, MAX_RESPONSE_BYTES)
        val root = try {
            JSONObject(body.toString(Charsets.UTF_8))
        } catch (error: JSONException) {
            throw BilibiliApiException("B站返回的不是有效 JSON", cause = error)
        }
        val code = root.optInt("code", -1)
        if (code != 0) {
            throw BilibiliApiException(
                message = when (code) {
                    -352, -412 -> "B站限制了此次访问（$code），请稍后重试"
                    -101 -> "此内容需要登录 B站后查看"
                    else -> root.optString("message", "B站接口返回错误 $code")
                },
                apiCode = code,
            )
        }
        return root
    }

    private fun fetchBytes(url: String, limit: Int): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            useCaches = false
            // Normal authenticated requests. Never send the user's session outside Bilibili.
            if (this.url.protocol == "https" && this.url.host == "api.bilibili.com") {
                android.webkit.CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }
                    ?.let { setRequestProperty("Cookie", it) }
                instanceFollowRedirects = false
            }
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) {
                val message = if (status == 412) "B站拒绝了此次请求（HTTP 412）" else "B站请求失败 HTTP $status"
                throw BilibiliApiException(message, apiCode = status)
            }
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            connection.inputStream.use { input ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > limit) {
                        throw BilibiliApiException("B站响应过大，已停止读取")
                    }
                    output.write(buffer, 0, count)
                }
            }
            return output.toByteArray()
        } catch (error: IOException) {
            throw BilibiliApiException("连接 B站失败，请检查网络或稍后重试", cause = error)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseDanmakuXml(xml: ByteArray): List<Danmaku> {
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(xml.inputStream(), "UTF-8")
            val result = mutableListOf<Danmaku>()
            if (parser.nextTag() != XmlPullParser.START_TAG || parser.name != "i") {
                throw BilibiliApiException("B站暂未提供弹幕 XML")
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "d") {
                    val fields = parser.getAttributeValue(null, "p").orEmpty().split(',', limit = 5)
                    val seconds = fields.getOrNull(0)?.toDoubleOrNull()
                    val text = parser.nextText().trim()
                    if (seconds != null && seconds.isFinite() && seconds >= 0.0 && text.isNotEmpty()) {
                        val rgb = fields.getOrNull(3)?.toLongOrNull()?.toInt() ?: DANMAKU_DEFAULT_COLOR
                        result += Danmaku(
                            timeMs = (seconds * 1000.0).toLong(),
                            text = text,
                            color = 0xFF000000.toInt() or (rgb and 0x00FFFFFF),
                        )
                    }
                }
                event = parser.next()
            }
            result.sortBy { it.timeMs }
            return result
        } catch (error: Exception) {
            if (error is BilibiliApiException) throw error
            throw BilibiliApiException("弹幕 XML 格式无效", cause = error)
        }
    }

    private fun parseVideoCard(data: JSONObject): VideoCard {
        val owner = data.optJSONObject("owner")
        val stat = data.optJSONObject("stat") ?: data.optJSONObject("cnt_info")
        val duration = data.optInt("duration")
        return VideoCard(
            bvid = data.optString("bvid"),
            title = data.optString("title", "无标题").replace("<em class=\"keyword\">", "").replace("</em>", ""),
            coverUrl = normalizeImageUrl(data.optString("pic")),
            author = owner?.optString("name", "未知UP主") ?: data.optString("author", "未知UP主"),
            authorMid = owner?.optLong("mid") ?: data.optLong("mid"),
            views = parseCount(stat?.opt("view") ?: data.opt("view") ?: data.opt("play")),
            danmakuCount = parseCount(stat?.opt("danmaku") ?: data.opt("danmaku") ?: data.opt("video_review")),
            durationSeconds = duration,
            publishedAtSeconds = data.optLong("pubdate"),
            description = data.optString("desc"),
            aid = data.optLong("aid"),
            cid = data.optLong("cid"),
        )
    }

    private fun parseSearchVideoCard(data: JSONObject): VideoCard {
        val mapped = JSONObject().apply {
            put("bvid", data.optString("bvid"))
            put("title", stripSearchHighlight(data.optString("title", "无标题")))
            put("pic", data.optString("pic"))
            put("author", data.optString("author", "未知UP主"))
            put("mid", data.optLong("mid"))
            put("view", data.opt("play"))
            put("danmaku", data.opt("video_review"))
            put("duration", parseDuration(data.opt("duration")))
            put("pubdate", data.optLong("pubdate"))
            put("desc", data.optString("description"))
            put("aid", data.optLong("aid"))
            put("cid", data.optLong("cid"))
        }
        return parseVideoCard(mapped)
    }

    private fun findVideoItems(data: JSONObject): JSONArray? {
        val candidateKeys = listOf("list", "archives", "items")
        for (key in candidateKeys) data.optJSONArray(key)?.let { return it }

        val result = data.optJSONArray("result") ?: return null
        if (result.length() == 0) return result
        val first = result.optJSONObject(0) ?: return result
        val nested = first.optJSONArray("data")
        if (nested != null) {
            val flattened = JSONArray()
            for (groupIndex in 0 until result.length()) {
                val groupItems = result.optJSONObject(groupIndex)?.optJSONArray("data") ?: continue
                for (itemIndex in 0 until groupItems.length()) {
                    flattened.put(groupItems.optJSONObject(itemIndex))
                }
            }
            return flattened
        }
        return result
    }

    private fun parseVideoItems(items: JSONArray, parser: (JSONObject) -> VideoCard): List<VideoCard> =
        buildList(items.length()) {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val card = parser(item)
                if (card.bvid.isNotBlank()) add(card)
            }
        }

    private fun validatePage(page: Int, pageSize: Int) {
        require(page > 0) { "page must be positive" }
        require(pageSize in 1..50) { "pageSize must be between 1 and 50" }
    }

    private fun stripSearchHighlight(title: String): String = title
        .replace(Regex("<[^>]*>"), "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")

    private fun parseDuration(value: Any?): Int {
        if (value is Number) return value.toInt().coerceAtLeast(0)
        val parts = value?.toString()?.trim()?.split(":") ?: return 0
        if (parts.isEmpty() || parts.size > 3) return 0
        return parts.fold(0L) { total, part ->
            val seconds = part.toLongOrNull() ?: return 0
            if (seconds < 0) return 0
            total * 60 + seconds
        }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun parseCount(value: Any?): Long {
        if (value is Number) return value.toLong().coerceAtLeast(0L)
        val text = value?.toString()?.trim()?.replace(",", "").orEmpty()
        if (text.isEmpty()) return 0L
        val multiplier = when {
            text.endsWith("亿") || text.endsWith("億") -> 100_000_000.0
            text.endsWith("万") || text.endsWith("萬") -> 10_000.0
            else -> 1.0
        }
        val numeric = if (multiplier == 1.0) text else text.dropLast(1)
        return ((numeric.toDoubleOrNull() ?: return text.toLongOrNull() ?: 0L) * multiplier)
            .coerceIn(0.0, Long.MAX_VALUE.toDouble())
            .toLong()
    }

    private fun normalizeBvid(value: String): String {
        val bvid = value.trim().removePrefix("https://www.bilibili.com/video/").substringBefore('?').substringBefore('/')
        require(BVID_PATTERN.matches(bvid)) { "无效的 BVID" }
        return bvid
    }

    companion object {
        private const val BASE_URL = "https://api.bilibili.com"
        private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
        private const val MAX_DANMAKU_BYTES = 2 * 1024 * 1024
        private const val DANMAKU_DEFAULT_COLOR = 0x00FFFFFF
        private const val DEFAULT_CONNECT_TIMEOUT_MILLIS = 8_000
        private const val DEFAULT_READ_TIMEOUT_MILLIS = 12_000
        private val BVID_PATTERN = Regex("BV[0-9A-Za-z]{10}")

        fun normalizeImageUrl(value: String): String = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://") -> "https://${value.removePrefix("http://")}"
            else -> value
        }

        fun qualityLabel(quality: Int): String = when (quality) {
            127 -> "8K 超高清"
            120 -> "4K 超高清"
            116 -> "1080P60"
            112 -> "1080P+"
            80 -> "1080P 高清"
            74 -> "720P 高清"
            64 -> "720P"
            32 -> "480P"
            16 -> "360P"
            else -> "${quality}P"
        }
    }
}

private fun JSONArray.toStringList(): List<String> = buildList(length()) {
    for (index in 0 until length()) {
        optString(index).takeIf { it.isNotBlank() }?.let(::add)
    }
}
