package com.reelix.app.data.search

import org.junit.Assert.assertEquals
import org.junit.Test

class HotSearchTest {

    @Test
    fun `parseDoubanSubjects extracts trimmed distinct titles`() {
        val body = """
            {
              "subjects": [
                {"title": " 电影甲 "},
                {"title": "电影乙"},
                {"title": "电影甲"},
                {"title": ""}
              ]
            }
        """.trimIndent()
        assertEquals(listOf("电影甲", "电影乙"), HotSearch.parseDoubanSubjects(body))
    }

    @Test
    fun `interleaveHotWords alternates movies and tv shows with dedupe and max limit`() {
        val movies = listOf("M1", "M2", "SHARED", "M3")
        val tvs = listOf("T1", "SHARED", "T2", "T3")
        assertEquals(
            listOf("M1", "T1", "M2", "SHARED", "T2", "M3", "T3"),
            HotSearch.interleaveHotWords(movies, tvs, maxWords = 20),
        )
        assertEquals(
            listOf("M1", "T1", "M2", "SHARED"),
            HotSearch.interleaveHotWords(movies, tvs, maxWords = 4),
        )
    }
}
