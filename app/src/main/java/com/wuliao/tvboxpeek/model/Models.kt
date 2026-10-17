package com.wuliao.tvboxpeek.model

import com.google.gson.annotations.SerializedName

/**
 * 数据契约 —— 对齐 PeekPro 的 data.home 结构
 * 从 PeekPro 主题 DSL 反推的后端→前端字段
 */

// 站源
data class Source(
    val name: String = ""
)

// Hero 推荐条目
data class RecommendItem(
    val index: Int = 0,
    val name: String = "",
    val pic: String = "",
    val remarks: String = "",
    val year: String = "",
    val typeName: String = "",
    val titleLogo: String = ""
)

// 分类（一级）
data class ClassItem(
    val typeId: String = "",
    val typeName: String = "",
    val selected: Boolean = false
)

// 筛选选项（二级分类）
data class FilterOption(
    val filterKey: String = "",
    val value: String = "",
    val name: String = "",
    val selected: Boolean = false
)

// 筛选组
data class FilterGroup(
    val key: String = "",
    val name: String = "",
    val canExpand: Boolean = false,
    val options: List<FilterOption> = emptyList()
)

// 列表条目
data class Item(
    val index: Int = 0,
    val name: String = "",
    val pic: String = "",
    val remarks: String = "",
    val year: String = "",
    val typeName: String = "",
    val rankLabel: String = "",
    @SerializedName("vod_id") val vodId: String = ""
)

// 首页完整数据
data class HomeData(
    val source: Source = Source(),
    val totalLabel: String = "",
    val hasRecommend: Boolean = false,
    val recommend: List<RecommendItem> = emptyList(),
    val classes: List<ClassItem> = emptyList(),
    val hasFilters: Boolean = false,
    val showFilters: Boolean = false,
    val filters: List<FilterGroup> = emptyList(),
    val items: List<Item> = emptyList(),
    val displayStyle: String = "grid",
    val gridColumns: Int = 3,
    val isLandscape: Boolean = false
)

// 详情
data class DetailData(
    val name: String = "",
    val pic: String = "",
    val remarks: String = "",
    val year: String = "",
    val typeName: String = "",
    val desc: String = "",
    val playFrom: List<String> = emptyList(),
    val playUrl: List<String> = emptyList()
)

// 搜索结果
data class SearchResult(
    val items: List<Item> = emptyList(),
    val total: Int = 0
)
