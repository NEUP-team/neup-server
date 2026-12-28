package com.neup.server.post

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class YoutubeUrlTest {

    @Test
    fun `유튜브 영상 주소를 알아본다`() {
        listOf(
            "https://www.youtube.com/watch?v=xa0nTVffjYs",
            "http://youtube.com/watch?list=PL1&v=xa0nTVffjYs&t=30s#top",
            "https://M.YouTube.com/watch?v=xa0nTVffjYs",
            "https://music.youtube.com/watch?v=xa0nTVffjYs",
            "https://youtu.be/xa0nTVffjYs",
            "https://youtu.be/xa0nTVffjYs?si=abc",
            "https://www.youtube.com/shorts/xa0nTVffjYs",
            "https://www.youtube.com/live/xa0nTVffjYs?feature=share",
            "https://www.youtube.com/v/xa0nTVffjYs",
            "https://www.youtube-nocookie.com/embed/xa0nTVffjYs/"
        ).forEach { url -> assertTrue(YoutubeUrl.isVideo(url), url) }
    }

    @Test
    fun `유튜브 영상이 아니거나 유튜브인 척하는 주소는 거른다`() {
        listOf(
            "https://example.com/watch?v=xa0nTVffjYs",
            "https://youtube.com.example.com/watch?v=xa0nTVffjYs",
            "https://example.com/https://youtu.be/xa0nTVffjYs",
            "https://example.com?u=youtube.com/watch?v=xa0nTVffjYs",
            "https://notyoutube.com/watch?v=xa0nTVffjYs",
            "https://www.youtube.com",
            "https://www.youtube.com/@channel",
            "https://www.youtube.com/playlist?list=xa0nTVffjYs",
            "https://www.youtube.com/watch",
            "https://www.youtube.com/watch?v=",
            "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/watch?v=xa0nTVffjYsTooLong",
            "https://youtu.be/",
            "https://youtu.be/xa0nTVffj%3C"
        ).forEach { url -> assertFalse(YoutubeUrl.isVideo(url), url) }
    }
}
