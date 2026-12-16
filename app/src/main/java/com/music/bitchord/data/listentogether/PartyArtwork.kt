package com.music.bitchord.data.listentogether

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLDecoder

/**
 * Which cover addresses may be shared with a party, or loaded because a party
 * sent them.
 *
 * A cover's address can name a private server or carry a token, so only a plain
 * public one passes: https, no sign-in, query or port, a public host name, and
 * nothing in common with the servers set up on this device.
 */
internal object PartyArtwork {

    private const val MAX_LENGTH = 1000

    /** Long enough that a shared path segment is a token rather than a word like `images`. */
    private const val TOKEN_LENGTH = 12

    private val privateSuffixes = setOf(
        "local", "localhost", "localdomain", "lan", "home", "internal", "intranet",
        "corp", "private", "arpa", "test", "invalid", "example", "onion",
    )
    private val ipv4 = Regex("[0-9.]+")

    /** [url] when it is safe to share, else null. [ownServers] are the addresses set up on this device. */
    fun shareable(url: String?, ownServers: List<String>): String? {
        if (url.isNullOrBlank() || url.length > MAX_LENGTH) return null
        val parsed = url.toHttpUrlOrNull() ?: return null
        val plain = parsed.isHttps && parsed.port == 443 && parsed.query == null && parsed.fragment == null &&
            parsed.username.isEmpty() && parsed.password.isEmpty()
        if (!plain || !isPublicName(parsed.host) || embedsAddress(parsed)) return null
        if (ownServers.any { it.isNotBlank() && sharesServer(parsed, it) }) return null
        return url
    }

    private fun isPublicName(host: String): Boolean {
        if (':' in host || ipv4.matches(host) || '.' !in host) return false
        return host.substringAfterLast('.') !in privateSuffixes
    }

    /** An image proxy puts the address it fetches in its own path. */
    private fun embedsAddress(url: HttpUrl): Boolean {
        val path = runCatching { URLDecoder.decode(url.encodedPath, "UTF-8") }.getOrNull() ?: return true
        return "http:" in path.lowercase() || "https:" in path.lowercase() || "://" in path
    }

    private fun sharesServer(url: HttpUrl, server: String): Boolean {
        val own = (if ("://" in server) server else "https://$server").toHttpUrlOrNull() ?: return false
        if (domain(own.host) == domain(url.host)) return true
        return own.pathSegments.any { it.length >= TOKEN_LENGTH && it in url.encodedPath }
    }

    private fun domain(host: String): String = host.split('.').takeLast(2).joinToString(".")
}
