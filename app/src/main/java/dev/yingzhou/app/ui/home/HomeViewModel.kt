package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    /** 切换分类/筛选立即清空，防旧分类横幅残留；成功后以新分类列表回填。 */
    val banners: StateFlow<List<Vod>> = _banners.asStateFlow()
    private val _sections = MutableStateFlow<List<HomeSection>>(emptyList())
    /** 首页板块横滑：按站点分类真实拉取；单板块失败静默跳过，不影响首页。 */
    val sections: StateFlow<List<HomeSection>> = _sections.asStateFlow()
    private var homeJob: Job? = null
    private var pageJob: Job? = null
    private var moreJob: Job? = null
    private var sectionsJob: Job? = null
    /** 板块是否已完整拉完：切分类取消预取后回首页据此续拉，不留残缺板块。 */
    private var sectionsComplete = false
    private var sourceFingerprint = ""
    /** 当前分类的 class 级 vod_tag：folder 时其下条目默认文件夹。 */
    private var activeClassTag = ""
    private var generation = 0L
    private val _folderStack = MutableStateFlow<List<Vod>>(emptyList())
    /** 文件夹页内展开栈：不推新页面，当前页内容区替换为子列表。 */
    val folderStack: StateFlow<List<Vod>> = _folderStack.asStateFlow()
    private data class SavedListState(
        val mode: Mode, val activeTypeId: String, val activeClassTag: String,
        val filters: List<VodFilter>, val selectedFilters: Map<String, String>,
        val page: LoadState<PageData>, val banners: List<Vod>, val hasMore: Boolean,
        val pagingGuard: CategoryPageGuard = CategoryPageGuard(),
    )
    private val folderSaved = mutableListOf<SavedListState>()
    /** 分类分页守卫：空页/重复页连续无新增即收住，防源不响应翻页时空转。 */
    private var pagingGuard = CategoryPageGuard()
    enum class Mode { HOME, CATEGORY, SEARCH, FOLDER }

    fun refreshSourceLabel() { _sourceLabel.value = repo.describeActive() }
    private fun invalidate() {
        generation++
        // 板块预取一并取消：旧版切分类后板块请求仍在后台跑，
        // 与分类首屏抢同一源的串行锁（JAR callLock/Python）拖慢出图。
        pageJob?.cancel(); moreJob?.cancel(); sectionsJob?.cancel()
        _loadingMore.value = false
        _pagingError.value = ""
    }
    private fun current(gen: Long): Boolean = gen == generation && sourceFingerprint == AppGraph.settings.sourceFingerprint()

    fun loadHome(force: Boolean = false) {
        val fingerprint = AppGraph.settings.sourceFingerprint()
        val changed = fingerprint != sourceFingerprint
        if (!force && !changed && _home.value is LoadState.Success<*>) {
            // 板块预取曾被切分类取消时，回首页续拉（已拉分类走短缓存）。
            if (!sectionsComplete && sectionsJob?.isActive != true) {
                loadSections(generation, (_home.value as LoadState.Success<HomeData>).data)
            }
            return
        }
        if (!force && !changed && homeJob?.isActive == true) return
        homeJob?.cancel()
        invalidate()
        val gen = generation
        sourceFingerprint = fingerprint
        refreshSourceLabel()
        _folderStack.value = emptyList(); folderSaved.clear()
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

    /**
     * 板块逐个到达逐个上屏；分类不足或拉取失败时回退到首页列表派生分组。
     * CMS/T4/直播是无状态请求，4 个分类并行拉（旧版串行，慢源时板块
     * 总耗时=4 次请求之和）；Python/JAR 的 spider 有内部状态/串行锁，
     * 保持串行不踩源。并行结果按分类原序上屏，不因到达顺序跳版。
     * 拉到的分类第一页同时进 ContentRepository 短缓存，点进该分类免重拉。
     */
    private fun loadSections(gen: Long, home: HomeData) {
        val classes = home.classes.distinctBy { it.typeId }
            .filter { it.typeId.isNotBlank() && it.typeName.isNotBlank() }.take(4)
        if (classes.isEmpty()) {
            _sections.value = HomeRules.deriveSections(home.list)
            sectionsComplete = true
            return
        }
        sectionsComplete = false
        suspend fun fetchSection(category: VodClass): HomeSection? {
            val items = FolderRules.inheritClassTag(
                try {
                    repo.category(category.typeId, 1).list
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() },
                category.tag).take(12)
            return if (items.size >= 3)
                HomeSection(category.typeId, HomeRules.sectionTitle(category), items) else null
        }
        sectionsJob?.cancel()
        sectionsJob = viewModelScope.launch {
            val parallel = repo.activeKind in
                setOf(SourceKind.CMS, SourceKind.T4, SourceKind.LIVE)
            var anyLoaded = false
            if (parallel) {
                val slots = arrayOfNulls<HomeSection>(classes.size)
                coroutineScope {
                    classes.mapIndexed { index, category ->
                        async { index to fetchSection(category) }
                    }.forEach { deferred ->
                        launch {
                            val (index, section) = deferred.await()
                            if (section != null && current(gen)) {
                                slots[index] = section
                                anyLoaded = true
                                _sections.value = slots.filterNotNull()
                            }
                        }
                    }
                }
            } else {
                val loaded = mutableListOf<HomeSection>()
                for (category in classes) {
                    if (!current(gen)) return@launch
                    fetchSection(category)?.let { section ->
                        loaded += section
                        anyLoaded = true
                        if (current(gen)) _sections.value = loaded.toList()
                    }
                }
            }
            if (current(gen)) {
                if (!anyLoaded) _sections.value = HomeRules.deriveSections(home.list)
                sectionsComplete = true
            }
        }
    }
    fun openCategory(typeId: String, typeName: String, classTag: String = "") {
        // 已在该分类再点该分类=刷新本分类（保留已选筛选），不做死键。
        if (_mode.value == Mode.CATEGORY && _activeTypeId.value == typeId) {
            firstPage(force = true); return
        }
        homeJob?.cancel()
        _folderStack.value = emptyList(); folderSaved.clear()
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
    fun search(keyword: String = _keyword.value, force: Boolean = false) {
        val key = keyword.trim()
        if (key.isBlank()) { backToHome(); return }
        _keyword.value = key; _mode.value = Mode.SEARCH
        firstPage(force)
    }
    /** force=true 为显式刷新/重试：绕过列表短缓存真拉一遍。 */
    private fun firstPage(force: Boolean = false) {
        invalidate()
        val gen = generation
        val mode = _mode.value
        val type = _activeTypeId.value
        val filters = _selectedFilters.value.toMap()
        val key = _keyword.value.trim()
        val requestClassTag = activeClassTag
        val folderId = _folderStack.value.lastOrNull()?.vodId.orEmpty()
        _hasMore.value = false; _page.value = LoadState.Loading; _banners.value = emptyList()
        // 新分类/筛选/文件夹/搜索一律重置分页守卫，旧列表的停滞连击
        // 不能带进新列表让它少翻一页就误停。
        pagingGuard = CategoryPageGuard()
        pageJob = viewModelScope.launch {
            try {
                val raw = when (mode) {
                    Mode.SEARCH -> repo.search(key, 1, force)
                    Mode.FOLDER -> repo.category(folderId, 1, force = force)
                    else -> repo.category(type, 1, filters, force)
                }
                val result = if (mode == Mode.CATEGORY)
                    raw.copy(list = FolderRules.inheritClassTag(raw.list, requestClassTag)) else raw
                if (current(gen)) {
                    if (mode == Mode.CATEGORY || mode == Mode.FOLDER) {
                        result.filters?.let { _filters.value = it }
                        val bannerItems = result.list.filter { !it.isFolder }
                        _banners.value = bannerItems.take(10)
                    }
                    pagingGuard = CategoryPaging.firstPageGuard(result.list)
                    _hasMore.value = result.hasNext() &&
                        pagingGuard.stallStreak < CategoryPaging.MAX_STALL
                    _page.value = LoadState.Success(result)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (current(gen)) _page.value = failure(e, "列表加载失败") }
        }
    }
    fun retryCategory() { if (_mode.value == Mode.CATEGORY) firstPage(force = true) }
    fun loadMore() { if (_mode.value == Mode.CATEGORY || _mode.value == Mode.FOLDER) appendPage() }
    fun searchMore() { if (_mode.value == Mode.SEARCH) appendPage() }
    private fun appendPage() {
        if (_loadingMore.value || !_hasMore.value) return
        val previous = (_page.value as? LoadState.Success<PageData>)?.data ?: return
        val gen = generation; val mode = _mode.value
        val type = _activeTypeId.value; val filters = _selectedFilters.value.toMap()
        val key = _keyword.value.trim(); val requestClassTag = activeClassTag
        val folderId = _folderStack.value.lastOrNull()?.vodId.orEmpty()
        _loadingMore.value = true; _pagingError.value = ""
        moreJob = viewModelScope.launch {
            try {
                val rawNext = when (mode) {
                    Mode.SEARCH -> repo.search(key, previous.page + 1)
                    Mode.FOLDER -> repo.category(folderId, previous.page + 1)
                    else -> repo.category(type, previous.page + 1, filters)
                }
                val next = if (mode == Mode.CATEGORY)
                    rawNext.copy(list = FolderRules.inheritClassTag(rawNext.list, requestClassTag))
                    else rawNext
                if (!current(gen)) return@launch
                // 游标以请求页推进：源不回 page 时也不能永久停分页；
                // 空页/重复页（含 id 换新的整页重复）由守卫裁决，
                // 连续无新增达上限即收住，不再空转请求。
                val requestedPage = previous.page + 1
                val outcome = CategoryPaging.append(
                    previous.list, next.list, next.hasNext(requestedPage), pagingGuard)
                pagingGuard = outcome.guard
                _hasMore.value = outcome.hasMore
                _page.value = LoadState.Success(next.copy(
                    page = maxOf(next.page, requestedPage),
                    list = previous.list + outcome.additions))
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
        if (_mode.value == Mode.CATEGORY || _mode.value == Mode.FOLDER) firstPage(force = true) else loadHome(true)
    }
    /** 页内打开文件夹：保存上级列表快照，内容区替换，轮播/分类/工具栏结构保留。 */
    fun openFolder(vod: Vod) {
        if (!vod.isFolder || vod.vodId.isBlank()) return
        homeJob?.cancel(); invalidate()
        folderSaved += SavedListState(_mode.value, _activeTypeId.value, activeClassTag,
            _filters.value, _selectedFilters.value, _page.value, _banners.value, _hasMore.value,
            pagingGuard)
        _folderStack.value = _folderStack.value + vod
        _mode.value = Mode.FOLDER
        _filters.value = emptyList(); _selectedFilters.value = emptyMap()
        firstPage()
    }
    /** 返回上级列表（逐级）；无文件夹栈返回 false 交导航层。 */
    fun backFolder(): Boolean {
        val saved = folderSaved.removeLastOrNull() ?: return false
        invalidate()
        _folderStack.value = _folderStack.value.dropLast(1)
        _mode.value = saved.mode; _activeTypeId.value = saved.activeTypeId
        activeClassTag = saved.activeClassTag
        _filters.value = saved.filters; _selectedFilters.value = saved.selectedFilters
        _page.value = saved.page; _banners.value = saved.banners; _hasMore.value = saved.hasMore
        pagingGuard = saved.pagingGuard
        return true
    }
    fun backToHome() {
        homeJob?.cancel()
        _folderStack.value = emptyList(); folderSaved.clear()
        invalidate(); _activeTypeId.value = ""; activeClassTag = ""; _mode.value = Mode.HOME; _keyword.value = ""
        _selectedFilters.value = emptyMap(); _filters.value = emptyList()
        _page.value = LoadState.Idle; _hasMore.value = false
        // 板块预取被切分类取消过则回首页续拉，不留残缺/空板块。
        val homeData = (_home.value as? LoadState.Success<HomeData>)?.data
        if (homeData != null && !sectionsComplete &&
            sourceFingerprint == AppGraph.settings.sourceFingerprint()) {
            loadSections(generation, homeData)
        }
    }
    private fun failure(error: Exception, title: String): LoadState.Failure =
        if (error is YingzhouException) LoadState.Failure(error.message ?: title, error.detail)
        else LoadState.Failure(title, dev.yingzhou.app.diagnostics.HumanError.sanitize(error.message, ""))
}
