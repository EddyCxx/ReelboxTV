package com.reelix.app.data.repo

import com.reelix.app.data.db.PlayProgressEntity

/**
 * 共存测试包的演示历史。
 *
 * 只由 MainActivity 在 BuildConfig.COEXIST_TEST 为 true 时调用；
 * 正式构建不会写入这些记录。图片走现有 posterUrl/backdropUrl + Coil 缓存链路，
 * 用来在没有真实历史的手机上验证「立体海报」首页的切换与缓存表现。
 */
object DemoHistory {
    suspend fun seedIfEmpty(repo: ProgressRepository) {
        repo.seedDemoHistoryIfEmpty(entries())
    }

    private fun entries(now: Long = System.currentTimeMillis()): List<PlayProgressEntity> {
        val seeds = listOf(
            DemoSeed("堡垒：戴安娜", "Citadel: Diana", 2024, 6.8, "剧集", "故事设定在 2030 年的米兰。八年前，全球特工组织被强大的敌人摧毁，戴安娜作为幸存者潜伏下来，等待反击的机会。", 0.42f),
            DemoSeed("沙丘：第二部", "Dune: Part Two", 2024, 8.6, "电影", "保罗与契妮踏上复仇之路，在爱人与已知宇宙命运之间做出抉择。", 0.68f),
            DemoSeed("幕府将军", "Shogun", 2024, 8.7, "剧集", "一艘英国船只在日本海岸搁浅，权力、信仰与野心在战国末期交织。", 0.25f),
            DemoSeed("辐射", "Fallout", 2024, 8.5, "剧集", "核战两百年后，避难所居民第一次走进废土，遇见赏金猎人与钢铁兄弟会。", 0.81f),
            DemoSeed("奥本海默", "Oppenheimer", 2023, 8.4, "电影", "原子弹之父的崛起与坠落，一场关于天才、权力与道德代价的审判。", 0.57f),
            DemoSeed("繁花", "Blossoms Shanghai", 2023, 8.7, "剧集", "九十年代的上海黄河路，阿宝在时代浪潮里寻找自己的位置。", 0.33f),
            DemoSeed("蜘蛛侠：纵横宇宙", "Spider-Man: Across the Spider-Verse", 2023, 8.6, "动漫", "迈尔斯穿越多元宇宙，与蜘蛛联盟的理念发生正面冲突。", 0.74f),
            DemoSeed("漫长的季节", "The Long Season", 2023, 9.4, "剧集", "一桩跨越二十年的案件，把几个普通人的命运重新拧到一起。", 0.18f),
            DemoSeed("哥斯拉-1.0", "Godzilla Minus One", 2023, 7.7, "电影", "战后日本满目疮痍，新的恐惧从深海归来。", 0.49f),
        )
        return seeds.mapIndexed { index, seed ->
            val durationMs = 52L * 60L * 1000L
            PlayProgressEntity(
                mediaId = "demo-coverflow-${index + 1}",
                title = seed.title,
                posterUrl = "https://picsum.photos/seed/reelbox-coverflow-${index + 1}/600/900",
                episodeIndex = index + 1,
                episodeName = "第 ${index + 1} 集",
                routeName = "演示",
                positionMs = (durationMs * seed.progress).toLong(),
                durationMs = durationMs,
                updatedAt = now - index * 60_000L,
                finished = false,
                sourceKey = "",
                sourceId = "",
                originalTitle = seed.originalTitle,
                year = seed.year,
                rating = seed.rating,
                kindName = seed.kindName,
                overview = seed.overview,
                backdropUrl = "https://picsum.photos/seed/reelbox-coverflow-${index + 1}/1600/900",
            )
        }
    }

    private data class DemoSeed(
        val title: String,
        val originalTitle: String,
        val year: Int,
        val rating: Double,
        val kindName: String,
        val overview: String,
        val progress: Float,
    )
}
