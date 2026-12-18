package app.shift.player.data.sources.server

import app.shift.player.data.Http
import app.shift.player.data.sources.cleartextPermitted
import app.shift.player.data.sources.readBounded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The HTTP both media-server clients share: JSON in and out, bounded bodies,
 * and one mapping from status codes to [MediaServerException].
 *
 * Built on [Http.transportClient], which never attaches the WebDAV credential,
 * so a media server on the same host as a WebDAV share cannot receive it.
 * Redirects are followed by hand and only on the same scheme, host and port,
 * because every request here carries the server's access token.
 */
internal object MediaServerHttp {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    /** Largest JSON answer read. A search or a page of 200 tracks is well under this. */
    private const val MAX_BODY_BYTES = 8L * 1024 * 1024
    private const val MAX_REDIRECTS = 3

    private val jsonType = "application/json".toMediaType()

    internal var client: OkHttpClient = Http.transportClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    /** For probing an address: a dead one should cost seconds, not the full timeout. */
    private val quickClient: OkHttpClient get() = client.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    /** [base] plus [path] and [query], with every value encoded. Null values are left out. */
    fun url(base: String, path: String, query: Map<String, String?> = emptyMap()): HttpUrl {
        val root = base.toHttpUrlOrNull() ?: throw MediaServerException("Not a server address")
        val builder = root.newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        query.forEach { (key, value) -> if (value != null) builder.addQueryParameter(key, value) }
        return builder.build()
    }

    /** [quick]: a short limit, for trying which of a server's addresses answers. */
    suspend fun get(url: HttpUrl, headers: Map<String, String>, quick: Boolean = false): String =
        call(url, "GET", null, headers, if (quick) quickClient else client)

    suspend fun post(url: HttpUrl, headers: Map<String, String>, body: String? = null): String =
        call(url, "POST", (body ?: "").toRequestBody(jsonType), headers, client)

    private suspend fun call(
        start: HttpUrl,
        method: String,
        body: RequestBody?,
        headers: Map<String, String>,
        using: OkHttpClient,
    ): String = withContext(Dispatchers.IO) {
        var url = start
        var redirects = 0
        while (true) {
            if (!url.isHttps && !cleartextPermitted(url.toString())) {
                throw MediaServerException("This server needs https")
            }
            val request = Request.Builder().url(url).method(method, body)
                .header("Accept", "application/json")
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            val next = try {
                using.newCall(request).execute().use { response ->
                    when {
                        response.code in 300..399 -> {
                            val target = response.header("Location")?.let(url::resolve)
                                ?: throw MediaServerException("Server redirect without an address")
                            if (target.host != url.host || target.port != url.port ||
                                (url.isHttps && !target.isHttps)
                            ) throw MediaServerException("Server redirected to another address")
                            target
                        }
                        response.code == 401 || response.code == 403 ->
                            throw MediaServerException("Sign-in refused (HTTP ${response.code})", rejected = true, httpStatus = response.code)
                        response.code == 404 -> throw MediaServerException("Not found (HTTP 404)", notFound = true, httpStatus = 404)
                        !response.isSuccessful -> throw MediaServerException("Server error (HTTP ${response.code})", httpStatus = response.code)
                        else -> return@withContext response.body
                            ?.byteStream()?.use { readBounded(it, MAX_BODY_BYTES) }
                            ?.toString(Charsets.UTF_8)
                            .orEmpty()
                    }
                }
            } catch (e: IOException) {
                throw MediaServerException(e.message ?: e.javaClass.simpleName)
            }
            if (++redirects > MAX_REDIRECTS) throw MediaServerException("Server redirected too many times")
            url = next
        }
        @Suppress("UNREACHABLE_CODE")
        throw MediaServerException("unreachable")
    }

    /** "https://host:8096/", "host:8096", "http://host/jellyfin/web/index.html" → one stored form. */
    fun normalizeBase(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""
        if (!text.contains("://")) text = "http://$text"
        val parsed = text.toHttpUrlOrNull() ?: return text.trimEnd('/')
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }.toMutableList()
        // The web app's own pages, pasted from a browser's address bar.
        val web = segments.indexOfFirst { it.equals("web", ignoreCase = true) }
        if (web >= 0) while (segments.size > web) segments.removeAt(segments.lastIndex)
        val path = segments.joinToString("/").let { if (it.isEmpty()) "" else "/$it" }
        val port = if (parsed.port != HttpUrl.defaultPort(parsed.scheme)) ":${parsed.port}" else ""
        // An IPv6 host comes back without its brackets, which the URL needs.
        val host = parsed.host.lowercase().let { if (':' in it) "[$it]" else it }
        return "${parsed.scheme}://$host$port$path"
    }
}
