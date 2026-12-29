package tv.bbll.revive.ui.fragment

import tv.bbll.revive.R
import tv.bbll.revive.model.series.AllSeriesFilterModel
import tv.bbll.revive.model.series.AllSeriesFilterOption
import tv.bbll.revive.model.series.SeriesTypeEnum
import java.util.Calendar

/**
 * Static & dynamic filter catalog for [AllSeriesFragment].
 * Recent years are generated dynamically from [currentYear] so options never go stale.
 */
object SeriesFilterCatalog {

    private const val RECENT_YEAR_FLOOR_ANIME = 2015
    private const val RECENT_YEAR_FLOOR_RELEASE = 2016

    fun buildFiltersForType(
        type: Int,
        resolveString: (Int) -> String,
        currentYear: Int = Calendar.getInstance().get(Calendar.YEAR)
    ): List<AllSeriesFilterModel> = when (type) {
        SeriesTypeEnum.Anime.type -> listOf(
            orderFilter(type, resolveString),
            typeFilter(resolveString),
            spokenFilter(resolveString),
            areaFilter(type, resolveString),
            statusFilter(resolveString),
            payFilter(resolveString),
            seasonFilter(resolveString),
            yearFilter(resolveString, currentYear),
            styleFilter(type, resolveString)
        )
        SeriesTypeEnum.ChinaAnime.type -> listOf(
            orderFilter(type, resolveString),
            typeFilter(resolveString),
            statusFilter(resolveString),
            payFilter(resolveString),
            yearFilter(resolveString, currentYear),
            styleFilter(type, resolveString)
        )
        SeriesTypeEnum.Movie.type -> listOf(
            orderFilter(type, resolveString),
            areaFilter(type, resolveString),
            styleFilter(type, resolveString),
            releaseDateFilter(resolveString, currentYear),
            payFilter(resolveString)
        )
        SeriesTypeEnum.Drama.type -> listOf(
            orderFilter(type, resolveString),
            areaFilter(type, resolveString),
            styleFilter(type, resolveString),
            releaseDateFilter(resolveString, currentYear),
            payFilter(resolveString)
        )
        SeriesTypeEnum.Documentary.type -> listOf(
            orderFilter(type, resolveString),
            styleFilter(type, resolveString),
            producerFilter(resolveString),
            releaseDateFilter(resolveString, currentYear),
            payFilter(resolveString)
        )
        SeriesTypeEnum.Variety.type -> listOf(
            orderFilter(type, resolveString),
            payFilter(resolveString),
            styleFilter(type, resolveString)
        )
        else -> listOf(orderFilter(type, resolveString))
    }

    internal fun buildYearOptions(currentYear: Int): List<AllSeriesFilterOption> = buildList {
        add(opt("全部年份", "-1"))
        val topYear = currentYear.coerceAtLeast(RECENT_YEAR_FLOOR_ANIME)
        for (y in topYear downTo RECENT_YEAR_FLOOR_ANIME) {
            add(opt(y.toString(), "[$y,${y + 1})"))
        }
        add(opt("2014-2010", "[2010,2015)"))
        add(opt("2009-2005", "[2005,2010)"))
        add(opt("2004-2000", "[2000,2005)"))
        add(opt("90年代", "[1990,2000)"))
        add(opt("80年代", "[1980,1990)"))
        add(opt("更早", "[,1980)"))
    }

    internal fun buildReleaseDateOptions(currentYear: Int): List<AllSeriesFilterOption> = buildList {
        add(opt("全部年份", "-1"))
        val topYear = currentYear.coerceAtLeast(RECENT_YEAR_FLOOR_RELEASE)
        for (y in topYear downTo RECENT_YEAR_FLOOR_RELEASE) {
            add(opt(y.toString(), "[$y-01-01 00:00:00,${y + 1}-01-01 00:00:00)"))
        }
        add(opt("2015-2010", "[2010-01-01 00:00:00,2016-01-01 00:00:00)"))
        add(opt("2009-2005", "[2005-01-01 00:00:00,2010-01-01 00:00:00)"))
        add(opt("2004-2000", "[2000-01-01 00:00:00,2005-01-01 00:00:00)"))
        add(opt("90年代", "[1990-01-01 00:00:00,2000-01-01 00:00:00)"))
        add(opt("80年代", "[1980-01-01 00:00:00,1990-01-01 00:00:00)"))
        add(opt("更早", "[,1980-01-01 00:00:00)"))
    }

    private fun opt(title: String, value: String): AllSeriesFilterOption =
        AllSeriesFilterOption().apply {
            this.title = title
            this.value = value
        }

    private fun filter(
        titleRes: Int,
        iconRes: Int,
        key: String,
        options: List<AllSeriesFilterOption>,
        resolveString: (Int) -> String
    ): AllSeriesFilterModel = AllSeriesFilterModel().apply {
        this.title = resolveString(titleRes)
        this.iconResourceId = iconRes
        this.key = key
        this.options = options
    }

    private fun orderFilter(type: Int, resolveString: (Int) -> String): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type, SeriesTypeEnum.ChinaAnime.type -> listOf(
                opt("追番人数", "3"), opt("最近更新", "0"), opt("最高评分", "4"),
                opt("播放数量", "2"), opt("开播时间", "5")
            )
            SeriesTypeEnum.Variety.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("最新上映", "6"),
                opt("最高评分", "4"), opt("弹幕数量", "1")
            )
            SeriesTypeEnum.Movie.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("最新上映", "6"), opt("最高评分", "4")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("播放数量", "2"), opt("最近更新", "0"), opt("弹幕数量", "1"),
                opt("追剧人数", "3"), opt("最高评分", "4")
            )
            SeriesTypeEnum.Documentary.type -> listOf(
                opt("播放数量", "2"), opt("最高评分", "4"), opt("最近更新", "0"),
                opt("最新上映", "6"), opt("弹幕数量", "1")
            )
            else -> listOf(opt("综合排序", "-1"))
        }
        return filter(R.string.filter_order, R.drawable.ic_sort, "order", options, resolveString)
    }

    private fun typeFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_type, R.drawable.tab_recommend, "season_version",
            listOf(opt("全部类型", "-1"), opt("正片", "1"), opt("电影", "2"), opt("其他", "3")),
            resolveString
        )

    private fun spokenFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_spoken, R.drawable.ic_voice, "spoken_language_type",
            listOf(opt("全部配音", "-1"), opt("原声", "1"), opt("中文配音", "2")),
            resolveString
        )

    private fun areaFilter(type: Int, resolveString: (Int) -> String): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type -> listOf(
                opt("全部地区", "-1"), opt("日本", "2"), opt("美国", "3"),
                opt("其他", "1,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("全部地区", "-1"), opt("中国", "1"), opt("日本", "2"), opt("美国", "3"),
                opt("英国", "4"), opt("泰国", "10"),
                opt("其他", "5,8,9,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
            else -> listOf(
                opt("全部地区", "-1"), opt("中国大陆", "1"), opt("中国港台", "6,7"), opt("美国", "3"),
                opt("日本", "2"), opt("韩国", "8"), opt("法国", "9"), opt("英国", "4"),
                opt("德国", "15"), opt("泰国", "10"), opt("意大利", "35"), opt("西班牙", "13"),
                opt("其他", "5,11,12,14,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58,59,60,61,62,63,64,65,66,67,68,69,70")
            )
        }
        return filter(R.string.filter_area, R.drawable.ic_earth, "area", options, resolveString)
    }

    private fun statusFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_status, R.drawable.ic_status, "is_finish",
            listOf(opt("全部状态", "-1"), opt("完结", "1"), opt("连载", "0")),
            resolveString
        )

    private fun payFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_pay_type, R.drawable.ic_pay, "season_status",
            listOf(opt("全部付费类型", "-1"), opt("免费", "1"), opt("付费", "2,6"), opt("大会员", "4,6")),
            resolveString
        )

    private fun seasonFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_season, R.drawable.ic_flower, "season_month",
            listOf(opt("全部季度", "-1"), opt("一月", "1"), opt("四月", "4"), opt("七月", "7"), opt("十月", "10")),
            resolveString
        )

    private fun yearFilter(resolveString: (Int) -> String, currentYear: Int): AllSeriesFilterModel =
        filter(
            R.string.filter_year, R.drawable.ic_calendar, "year",
            buildYearOptions(currentYear),
            resolveString
        )

    private fun releaseDateFilter(resolveString: (Int) -> String, currentYear: Int): AllSeriesFilterModel =
        filter(
            R.string.filter_year, R.drawable.ic_calendar, "release_date",
            buildReleaseDateOptions(currentYear),
            resolveString
        )

    private fun producerFilter(resolveString: (Int) -> String): AllSeriesFilterModel =
        filter(
            R.string.filter_publish, R.drawable.ic_publish, "producer_id",
            listOf(
                opt("全部出品", "-1"), opt("央视", "4"), opt("BBC", "1"), opt("探索频道", "7"),
                opt("国家地理", "14"), opt("NHK", "2"), opt("历史频道", "6"), opt("卫视", "8"),
                opt("自制", "9"), opt("ITV", "5"), opt("SKY", "3"), opt("ZDF", "10"),
                opt("合作机构", "11"), opt("国内其他", "12"), opt("国外其他", "13")
            ),
            resolveString
        )

    private fun styleFilter(type: Int, resolveString: (Int) -> String): AllSeriesFilterModel {
        val options = when (type) {
            SeriesTypeEnum.Anime.type, SeriesTypeEnum.ChinaAnime.type -> listOf(
                opt("全部风格", "-1"), opt("原创", "10010"), opt("漫画改", "10011"), opt("小说改", "10012"),
                opt("游戏改", "10013"), opt("特摄", "10102"), opt("布袋戏", "10015"), opt("热血", "10016"),
                opt("穿越", "10017"), opt("奇幻", "10018"), opt("战斗", "10020"), opt("搞笑", "10021"),
                opt("日常", "10022"), opt("科幻", "10023"), opt("萌系", "10024"), opt("治愈", "10025"),
                opt("校园", "10026"), opt("少儿", "10027"), opt("泡面", "10028"), opt("恋爱", "10029"),
                opt("少女", "10030"), opt("魔法", "10031"), opt("冒险", "10032"), opt("历史", "10033"),
                opt("架空", "10034"), opt("机战", "10035"), opt("神魔", "10036"), opt("声控", "10037"),
                opt("运动", "10038"), opt("励志", "10039"), opt("音乐", "10040"), opt("推理", "10041"),
                opt("社团", "10042"), opt("智斗", "10043"), opt("催泪", "10044"), opt("美食", "10045"),
                opt("偶像", "10046"), opt("乙女", "10047"), opt("职场", "10048")
            )
            SeriesTypeEnum.Drama.type -> listOf(
                opt("全部风格", "-1"), opt("搞笑", "10021"), opt("奇幻", "10018"), opt("战争", "10058"),
                opt("武侠", "10078"), opt("青春", "10079"), opt("短剧", "10103"), opt("都市", "10080"),
                opt("古装", "10081"), opt("谍战", "10082"), opt("经典", "10083"), opt("情感", "10084"),
                opt("悬疑", "10057"), opt("励志", "10039"), opt("神话", "10085"), opt("穿越", "10017"),
                opt("年代", "10086"), opt("农村", "10087"), opt("刑侦", "10088"), opt("剧情", "10050"),
                opt("家庭", "10061"), opt("历史", "10033"), opt("军旅", "10089")
            )
            SeriesTypeEnum.Movie.type -> listOf(
                opt("全部风格", "-1"), opt("短片", "10104"), opt("剧情", "10050"), opt("喜剧", "10051"),
                opt("爱情", "10052"), opt("动作", "10053"), opt("恐怖", "10054"), opt("科幻", "10023"),
                opt("犯罪", "10055"), opt("惊悚", "10056"), opt("悬疑", "10057"), opt("奇幻", "10018"),
                opt("战争", "10058"), opt("动画", "10059"), opt("传记", "10060"), opt("家庭", "10061"),
                opt("歌舞", "10062"), opt("历史", "10033"), opt("冒险", "10032"), opt("纪实", "10063"),
                opt("灾难", "10064"), opt("漫画改", "10011"), opt("小说改", "10012")
            )
            SeriesTypeEnum.Variety.type -> listOf(
                opt("全部风格", "-1"), opt("音乐", "10040"), opt("访谈", "10090"), opt("脱口秀", "10091"),
                opt("真人秀", "10092"), opt("选秀", "10094"), opt("美食", "10045"), opt("旅游", "10095"),
                opt("晚会", "10098"), opt("演唱会", "10096"), opt("情感", "10084"), opt("喜剧", "10051"),
                opt("亲子", "10097"), opt("文化", "10100"), opt("职场", "10048"), opt("萌宠", "10069"),
                opt("养成", "10099")
            )
            SeriesTypeEnum.Documentary.type -> listOf(
                opt("全部风格", "-1"), opt("历史", "10033"), opt("美食", "10045"), opt("人文", "10065"),
                opt("科技", "10066"), opt("探险", "10067"), opt("宇宙", "10068"), opt("萌宠", "10069"),
                opt("社会", "10070"), opt("动物", "10071"), opt("自然", "10072"), opt("医疗", "10073"),
                opt("军事", "10074"), opt("灾难", "10064"), opt("罪案", "10075"), opt("神秘", "10076"),
                opt("旅行", "10077"), opt("运动", "10038"), opt("电影", "-10")
            )
            else -> listOf(opt("全部风格", "-1"))
        }
        return filter(R.string.filter_style, R.drawable.tab_dynamic, "style_id", options, resolveString)
    }
}
