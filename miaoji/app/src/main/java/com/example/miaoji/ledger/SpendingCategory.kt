package com.example.miaoji.ledger

import java.text.Normalizer
import java.util.Locale

/** Use receipt fields only. Recommendation banners and navigation labels are not purchase evidence. */
internal object SpendingCategory {
    private val courses = listOf("课程", "网课", "学费", "培训费", "辅导班", "补习班", "考试报名", "教材", "教辅", "题库", "在线课堂", "学习班", "课时费", "报班")
    private val schools = listOf("学而思", "新东方", "猿辅导", "作业帮", "中国大学mooc", "得到课程", "教育培训", "培训学校", "教育科技")
    private val streaming = listOf("爱奇艺", "腾讯视频", "优酷", "芒果tv", "哔哩哔哩", "bilibili", "b站大会员", "咪咕视频", "在线视频")
    private val viewing = listOf("会员", "月卡", "季卡", "年卡", "vip", "点播", "片单", "购片", "租片", "观影", "影视订阅")
    private val physical = listOf("数据线", "视频线", "采集卡", "投影仪", "摄像头", "转接头", "保护套", "联名", "实体周边")
    private fun normalized(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).filterNot(Char::isWhitespace)
    private fun String.has(terms: List<String>) = terms.any(this::contains)

    fun classify(label: String, product: String, merchant: String, fallback: Category): Category {
        val kind = normalized(label)
        val item = normalized(product)
        val party = normalized(merchant)
        if (item.has(courses)) return Category.EDUCATION
        if (!item.has(physical)) {
            if (item.has(listOf("视频会员", "影视会员", "b站大会员", "付费电影", "电影点播", "影视点播")) ||
                (item.has(streaming) || party.has(streaming)) && (item.has(viewing) || item.isBlank() && party.has(viewing))) return Category.VIDEO
        }
        return when {
            kind.has(listOf("教育", "培训", "学习")) -> Category.EDUCATION
            kind.has(listOf("影视", "视频会员", "视频服务", "在线视频")) || kind == "视频" -> Category.VIDEO
            kind.has(listOf("餐饮", "饮食", "外卖", "美食")) -> Category.FOOD
            kind.has(listOf("交通", "出行")) -> Category.TRANSPORT
            kind.has(listOf("住房", "房租")) -> Category.HOUSING
            !item.has(physical) && party.has(schools) -> Category.EDUCATION
            item.isBlank() && party in streaming -> Category.VIDEO
            kind.has(listOf("购物", "服饰", "百货")) -> Category.SHOPPING
            else -> fallback
        }
    }
}
