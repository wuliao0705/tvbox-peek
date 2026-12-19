package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Source-fingerprinted, generation-safe category/search pagination. */
class HomeViewModel : ViewModel() {
    private val repo = AppGraph.content
    private val _home = MutableStateFlow<LoadState<HomeData>>(LoadState.Idle)
    val home: StateFlow<LoadState<HomeData>> = _home.asStateFlow()
    private val _page = MutableStateFlow<LoadState<PageData>>(LoadState.Idle)
    val page: StateFlow<LoadState<PageData>> = _page.asStateFlow()
    private val _keyword = MutableStateFlow("")
    val keyword: StateFlow<String> = _keyword.asStateFlow()
    private val _mode = MutableStateFlow(Mode.HOME)
    val mode: StateFlow<Mode> = _mode.asStateFlow()
    private val _activeTypeId = MutableStateFlow("")
    val activeTypeId: StateFlow<String> = _activeTypeId.asStateFlow()
    private val _sourceLabel = MutableStateFlow("")
    val sourceLabel: StateFlow<String> = _sourceLabel.asStateFlow()
    private val _filters = MutableStateFlow<List<VodFilter>>(emptyList())
    val filters: StateFlow<List<VodFilter>> = _filters.asStateFlow()
    private val _selectedFilters = MutableStateFlow<Map<String, String>>(emptyMap())
    val selectedFilters: StateFlow<Map<String, String>> = _selectedFilters.asStateFlow()
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()
    private val _hasMore = MutableStateFlow(false)
    val hasMore: StateFlow<Boolean> = _hasMore.asStateFlow()
    private val _pagingError = MutableStateFlow("")
    val pagingError: StateFlow<String> = _pagingError.asStateFlow()
    private val _banners = MutableStateFlow<List<Vod>>(emptyList())
    /** Stable across category/filter changes; replaced only when the site changes. */
    val banners: StateFlow<List<Vod>> = _banners.asStateFlow()
    private val _sections = MutableStateFlow<List<HomeSection>>(emptyList())
    /** 首页板块横滑：按站点分类真实拉取；单板块失败静默跳过，不影响首页。 */
    val sections: StateFlow<List<HomeSection>> = _sections.asStateFlow()
    private var homeJob: Job? = null
    private var pageJob: Job? = null
    private var moreJob: Job? = null
    private var sourceFingerprint = ""
    /** 当前分类的 class 级 vod_tag：folder 时其下条目默认文件夹。 */
    private var activeClassTag = ""
    private var generation = 0L
    /** 连续无新增页计数：防源重复回页+恒报有下一页时无限拉页。 */
    private var emptyPageStreak = 0
    enum class Mode { HOME, CATEGORY, SEARCH }

    fun refreshSourceLabel() { _sourceLabel.value = repo.describeActive() }
    private fun invalidate() {
        generation++
        pageJob?.cancel(); moreJob?.cancel()
        _loadingMore.value = false
        _pagingError.value = ""
    }
    private fun current(gen: Long): Boolean = gen == generation && sourceFingerprint == AppGraph.settings.sourceFingerprint()

    fun loadHome(force: Boolean = false) {
        val fingerprint = AppGraph.settings.sourceFingerprint()
        val changed = fingerprint != sourceFingerprint
        if (!force && !changed && _home.value is LoadState.Success<*>) return
        if (!force && !changed && homeJob?.isActive == true) return
        homeJob?.cancel()
        invalidate()
        val gen = generation
        sourceFingerprint = fingerprint
        refreshSourceLabel()
        _mode.value = Mode.HOME; _page.value = LoadState.Idle
        _activeTypeId.value = ""; _keyword.value = ""
        _filters.value = emptyList(); _selectedFilters.value = emptyMap()
        _hasMore.value = false; _home.value = LoadState.Loading
        if (changed) { _banners.value = emptyList(); _sections.value = emptyList() }
        homeJob = viewModelScope.launch {
            try {
                val result = repo.home()
                if (current(gen)) {
                    _home.value = LoadState.Success(result)
                    // 横幅是「立即观看」位，文件夹不进横幅（点开是列表不是播放）。
                    val bannerItems = result.list.filter { !it.isFolder }
                    if (bannerItems.isNotEmpty()) _banners.value = bannerItems.take(10)
                    loadSections(gen, result)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(gen)) _home.value = failure(e, "首页加载失败") }
        }
    }

    /** 板块逐个到达逐个上屏；分类不足或拉取失败时回退到首页列表派生分组。 */
    private fun loadSections(gen: Long, home: HomeData) {
        val classes = home.classes.distinctBy { it.typeId }
            .filter { it.typeId.isNotBlank() && it.typeName.isNotBlank() }.take(4)
        if (classes.isEmpty()) {
            _sections.value = HomeRules.deriveSections(home.list)
            return
        }
        viewModelScope.launch {
            val loaded = mutableListOf<HomeSection>()
            for (category in classes) {
                if (!current(gen)) return@launch
                val items = FolderRules.inheritClassTag(
                    runCatching { repo.category(category.typeId, 1).list }
                        .getOrDefault(emptyList()), category.tag).take(12)
                if (items.size >= 3) {
                    loaded += HomeSection(category.typeId, HomeRules.sectionTitle(category), items)
                    if (current(gen)) _sections.value = loaded.toList()
                }
            }
            if (current(gen) && loaded.isEmpty()) {
                _sections.value = HomeRules.deriveSections(home.list)
            }
        }
    }
    fun openCategory(typeId: String, typeName: String, classTag: String = "") {
        if (_mode.value == Mode.CATEGORY && _activeTypeId.value == typeId) return
        homeJob?.cancel()
        activeClassTag = classTag
        _activeTypeId.value = typeId; _mode.value = Mode.CATEGORY
        _selectedFilters.value = emptyMap()
        _filters.value = (_home.value as? LoadState.Success<HomeData>)?.data?.filters?.get(typeId).orEmpty()
        firstPage()
    }
    fun setFilter(key: String, value: String) {
        _selectedFilters.value = _selectedFilters.value + (key to value)
        firstPage()
    }
    fun clearFilters() { _selectedFilters.value = emptyMap(); firstPage() }
    fun onKeywordChange(text: String) { _keyword.value = text }
    fun search(keyword: String = _keyword.value) {
        val key = keyword.trim()
        if (key.isBlank()) { backToHome(); return }
        _keyword.value = key; _mode.value = Mode.SEARCH
        firstPage()
    }
    private fun firstPage() {
        invalidate()
        val gen = generation
        val mode = _mode.value
        val type = _activeTypeId.value
        val filters = _selectedFilters.value.toMap()
        val key = _keyword.value.trim()
        val requestClassTag = activeClassTag
        _hasMore.value = false; _page.value = LoadState.Loading
        pageJob = viewModelScope.launch {
            try {
                val raw = if (mode == Mode.SEARCH) repo.search(key, 1) else repo.category(type, 1, filters)
                val result = if (mode == Mode.CATEGORY)
                    raw.copy(list = FolderRules.inheritClassTag(raw.list, requestClassTag)) else raw
                if (current(gen)) {
                    if (mode == Mode.CATEGORY) {
                        result.filters?.let { _filters.value = it }
                        val bannerItems = result.list.filter { !it.isFolder }
                        if (_banners.value.isEmpty() && bannerItems.isNotEmpty())
                            _banners.value = bannerItems.take(10)
                    }
                    _hasMore.value = result.hasNext()
                    _page.value = LoadState.Success(result)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(gen)) _page.value = failure(e, "列表加载失败") }
        }
    }
    fun retryCategory() { if (_mode.value == Mode.CATEGORY) firstPage() }
    fun loadMore() { if (_mode.value == Mode.CATEGORY) appendPage() }
    fun searchMore() { if (_mode.value == Mode.SEARCH) appendPage() }
    private fun appendPage() {
        if (_loadingMore.value || !_hasMore.value) return
        val previous = (_page.value as? LoadState.Success<PageData>)?.data ?: return
        val gen = generation; val mode = _mode.value
        val type = _activeTypeId.value; val filters = _selectedFilters.value.toMap()
        val key = _keyword.value.trim(); val requestClassTag = activeClassTag
        _loadingMore.value = true; _pagingError.value = ""
        moreJob = viewModelScope.launch {
            try {
                val rawNext = if (mode == Mode.SEARCH) repo.search(key, previous.page + 1)
                    else repo.category(type, previous.page + 1, filters)
                val next = if (mode == Mode.CATEGORY)
                    rawNext.copy(list = FolderRules.inheritClassTag(rawNext.list, requestClassTag))
                    else rawNext
                if (!current(gen)) return@launch
                val known = previous.list.map { it.vodId }.toHashSet()
                val additions = next.list.filter { known.add(it.vodId) }
                // 游标以请求页推进：源不回 page 或整页重复时也不能永久停分页，
                // 后面可能还有新内容；是否还有下一页只看源声明的 hasNext。
                val requestedPage = previous.page + 1
                emptyPageStreak = if (additions.isEmpty()) emptyPageStreak + 1 else 0
                _hasMore.value = next.hasNext(requestedPage) && emptyPageStreak < 2
                _page.value = LoadState.Success(next.copy(
                    page = maxOf(next.page, requestedPage), list = previous.list + additions))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (current(gen)) {
                    // 失败保留 hasMore，错误行有重试按钮可再拉这一页，不丢已加载页。
                    _pagingError.value = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "后续页加载失败，已保留当前列表")
                }
            } finally { if (current(gen)) _loadingMore.value = false }
        }
    }
    fun refreshCurrent() {
        if (_mode.value == Mode.CATEGORY) firstPage() else loadHome(true)
    }
    fun backToHome() {
        homeJob?.cancel()
        invalidate(); _activeTypeId.value = ""; activeClassTag = ""; _mode.value = Mode.HOME; _keyword.value = ""
        _selectedFilters.value = emptyMap(); _filters.value = emptyList()
        _page.value = LoadState.Idle; _hasMore.value = false
    }
    private fun failure(error: Exception, title: String): LoadState.Failure =
        if (error is YingzhouException) LoadState.Failure(error.message ?: title, error.detail)
        else LoadState.Failure(title, dev.yingzhou.app.diagnostics.HumanError.sanitize(error.message, ""))
}
