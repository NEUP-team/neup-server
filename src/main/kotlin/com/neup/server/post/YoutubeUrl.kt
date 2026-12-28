package com.neup.server.post

// 화면이 그림을 그릴 수 있는 주소만 고르도록 화면 저장소의 YoutubeUrl.kt와 판별을 똑같이 맞춥니다.
object YoutubeUrl {

    private const val SHORT_LINK_HOST = "youtu.be"
    private val HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )
    private val VIDEO_ID_PATH_PREFIXES = listOf("shorts/", "embed/", "live/", "v/")
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    fun isVideo(url: String): Boolean {
        val address = url.removePrefix("https://").removePrefix("http://")
        val host = address.substringBefore("/").substringBefore("?").lowercase()
        val path = address.substringAfter("/", "").substringBefore("?").substringBefore("#")
        val videoId = when {
            host == SHORT_LINK_HOST -> path.substringBefore("/")
            host !in HOSTS -> null
            path == "watch" -> videoIdInQuery(address)
            else -> videoIdInPath(path)
        }
        return videoId != null && VIDEO_ID.matches(videoId)
    }

    private fun videoIdInQuery(address: String): String? =
        address.substringAfter("?", "")
            .substringBefore("#")
            .split("&")
            .lastOrNull { parameter -> parameter.substringBefore("=") == "v" }
            ?.substringAfter("=", "")

    private fun videoIdInPath(path: String): String? =
        VIDEO_ID_PATH_PREFIXES.firstOrNull { prefix -> path.startsWith(prefix) }
            ?.let { prefix -> path.removePrefix(prefix).substringBefore("/") }
}
