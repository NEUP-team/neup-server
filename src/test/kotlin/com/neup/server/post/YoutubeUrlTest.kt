package com.neup.server.post

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YoutubeUrlTest {

    @Test
    fun `유튜브 영상 주소는 어떤 형태든 같은 주소로 바꾼다`() {
        val urls = listOf(
            "https://www.youtube.com/watch?v=xa0nTVffjYs",
            "http://youtube.com/watch?v=xa0nTVffjYs",
            "HTTPS://M.YouTube.com/watch?app=desktop&v=xa0nTVffjYs&t=30s#top",
            "https://music.youtube.com/watch?v=xa0nTVffjYs&list=abc",
            "https://youtu.be/xa0nTVffjYs?si=tracking",
            "https://www.youtube.com/shorts/xa0nTVffjYs",
            "https://www.youtube.com/live/xa0nTVffjYs/",
            "https://www.youtube.com/v/xa0nTVffjYs",
            "https://www.youtube-nocookie.com/embed/xa0nTVffjYs?start=10"
        )
        urls.forEach { url ->
            assertEquals("https://www.youtube.com/watch?v=xa0nTVffjYs", YoutubeUrl.toWatchUrl(url), url)
        }
    }

    @Test
    fun `유튜브가 아니거나 유튜브처럼 꾸민 주소는 null이다`() {
        val urls = listOf(
            "https://example.com/watch?v=xa0nTVffjYs",
            "https://youtube.com.evil.example/watch?v=xa0nTVffjYs",
            "https://evilyoutube.com/watch?v=xa0nTVffjYs",
            "https://evil.example/https://www.youtube.com/watch?v=xa0nTVffjYs",
            "https://evil.example#@www.youtube.com/watch?v=xa0nTVffjYs",
            "https://www.youtube.com@evil.example/watch?v=xa0nTVffjYs",
            "https://evil.example\\@www.youtube.com/watch?v=xa0nTVffjYs",
            "mailto:youtube.com",
            "not a url",
            ""
        )
        urls.forEach { url -> assertNull(YoutubeUrl.toWatchUrl(url), url) }
    }

    @Test
    fun `유튜브라도 영상 번호가 없거나 형식이 틀리면 null이다`() {
        val urls = listOf(
            "https://www.youtube.com",
            "https://www.youtube.com/watch",
            "https://www.youtube.com/watch?v=",
            "https://www.youtube.com/watch?list=xa0nTVffjYs",
            "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/watch?v=xa0nTVffjYsTooLong",
            "https://www.youtube.com/watch?v=xa0nTVff%22Y",
            "https://www.youtube.com/@channelname",
            "https://www.youtube.com/shorts",
            "https://youtu.be/"
        )
        urls.forEach { url -> assertNull(YoutubeUrl.toWatchUrl(url), url) }
    }
}
