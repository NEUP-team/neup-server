package com.neup.server.post

import java.net.URI
import java.net.URISyntaxException

object YoutubeUrl {

    private const val WATCH_URL_PREFIX = "https://www.youtube.com/watch?v="
    private const val SHORT_LINK_HOST = "youtu.be"
    private val HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )
    private val VIDEO_PATHS = setOf("shorts", "embed", "live", "v")
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    // 사용자가 넣은 주소를 그대로 돌려주지 않고 영상 번호로 새로 만들어, 유튜브처럼 보이는 다른 주소가 목록에 섞이지 않게 합니다.
    fun toWatchUrl(url: String): String? {
        val uri = parse(url) ?: return null
        val videoId = videoIdOf(uri) ?: return null
        return if (VIDEO_ID.matches(videoId)) WATCH_URL_PREFIX + videoId else null
    }

    private fun videoIdOf(uri: URI): String? {
        val host = uri.host?.lowercase() ?: return null
        val paths = uri.rawPath.orEmpty().removePrefix("/").split("/")
        return when {
            host == SHORT_LINK_HOST -> paths.first()
            host !in HOSTS -> null
            paths.first() == "watch" -> videoIdOfQuery(uri.rawQuery.orEmpty())
            paths.first() in VIDEO_PATHS -> paths.getOrNull(1)
            else -> null
        }
    }

    private fun videoIdOfQuery(query: String): String? =
        query.split("&").firstOrNull { it.startsWith("v=") }?.removePrefix("v=")

    private fun parse(url: String): URI? =
        try {
            URI(url)
        } catch (_: URISyntaxException) {
            null
        }
}
