@file:Suppress("DEPRECATION")

package io.legado.app.ui.main

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.addCallback
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.doOnPreDraw
import androidx.core.view.get
import androidx.core.view.isVisible
import androidx.core.view.doOnLayout
import androidx.core.view.postDelayed
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.viewpager.widget.ViewPager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.base.VMBaseActivity
import io.legado.app.constant.AppConst.appInfo
import io.legado.app.constant.EventBus
import io.legado.app.constant.PreferKey
import io.legado.app.databinding.ActivityMainBinding
import io.legado.app.help.AppCloudStorage
import io.legado.app.help.book.BookHelp
import io.legado.app.help.config.AppConfig
import io.legado.app.help.config.MainBottomNavConfig
import io.legado.app.help.config.NavigationBarIconConfig
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.storage.Backup
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.theme.ThemeStore
import io.legado.app.lib.theme.accentColor
import io.legado.app.lib.theme.bottomBackground
import io.legado.app.lib.theme.primaryColor
import io.legado.app.lib.theme.secondaryTextColor
import io.legado.app.ui.about.CrashLogsDialog
import io.legado.app.ui.association.ImportBookSourceDialog
import io.legado.app.ui.association.ImportDictRuleDialog
import io.legado.app.ui.association.ImportHttpTtsDialog
import io.legado.app.ui.association.ImportReplaceRuleDialog
import io.legado.app.ui.association.ImportRssSourceDialog
import io.legado.app.ui.association.ImportTxtTocRuleDialog
import io.legado.app.ui.main.bookshelf.BaseBookshelfFragment
import io.legado.app.ui.main.bookshelf.style1.BookshelfFragment1
import io.legado.app.ui.main.explore.ExploreFragment
import io.legado.app.ui.widget.MainTopBarView
import io.legado.app.ui.widget.compose.readableColorIntOn
import io.legado.app.ui.widget.StableLiquidGlassView
import io.legado.app.ui.widget.text.BadgeView
import io.legado.app.utils.isCreated
import io.legado.app.utils.ShibbolethCodec
import io.legado.app.utils.clearClip
import io.legado.app.utils.getClipText
import io.legado.app.utils.navigationBarHeight
import io.legado.app.utils.observeEvent
import io.legado.app.utils.setEdgeEffectColor
import io.legado.app.utils.setHuaweiDisplayCutoutShortEdgesCompat
import io.legado.app.utils.setOnApplyWindowInsetsListenerCompat
import io.legado.app.utils.setStatusBarColorAuto
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.viewbindingdelegate.viewBinding
import io.legado.app.utils.ColorUtils as AppColorUtils
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import splitties.views.bottomPadding
import kotlin.coroutines.resume
import io.legado.app.utils.dpToPx
import kotlin.math.min

/**
 * 主界面
 */
@Suppress("PrivatePropertyName")
class MainActivity : VMBaseActivity<ActivityMainBinding, MainViewModel>(),
    BottomNavigationView.OnNavigationItemSelectedListener,
    BottomNavigationView.OnNavigationItemReselectedListener,
    MainViewModel.CallBack {

    override val binding by viewBinding(ActivityMainBinding::inflate)
    override val viewModel by viewModels<MainViewModel>()
    // 阅读大改造：Pager 恒两页（书架/发现），底栏另两键是动作不占页。
    private val idBookshelf = 0
    private val idExplore = 1
    private var clipboardImportEnabled = false
    private var rejectedShibbolethHash: Int? = null
    private val shibbolethImportRunnable = Runnable { readShibbolethFromClipboard() }
    private var bookshelfReselected: Long = 0
    private var exploreReselected: Long = 0
    private var pagePosition = 0
    private var bottomNavigationConfigSignature: String? = null
    private var bottomNavigationInset = 0
    private val fragmentMap = hashMapOf<Int, Fragment>()
    private val bottomMenuCount = ReaderHomeRules.pagerKeys.size
    private val realPositions = arrayOf(idBookshelf, idExplore)
    private val adapter by lazy {
        TabFragmentPageAdapter(supportFragmentManager)
    }

    companion object {
        private const val EXTRA_TARGET_PAGE = "targetPage"
        private const val TARGET_BOOKSHELF = "bookshelf"

        fun openBookshelf(context: Context) {
            context.startActivity(Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_TARGET_PAGE, TARGET_BOOKSHELF)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
    private var onUpBooksBadgeView: BadgeView? = null
    private val appearanceRefreshRunnable = Runnable {
        refreshAppearanceKitNow()
    }
    private var mainBackgroundVersion by mutableIntStateOf(0)
    private var mainBackgroundSignature: MainThemeBackgroundSignature? = null
    private val bottomIndicatorCornerRadius by lazy {
        resources.getDimension(R.dimen.main_bottom_indicator_corner_radius)
    }
    private val bottomIndicatorAnimator by lazy {
        ValueAnimator().apply {
            duration = 320L
            interpolator = OvershootInterpolator(0.55f)
        }
    }
    private val bottomGlassPulseInterpolator by lazy { AccelerateDecelerateInterpolator() }
    private var liquidGlassReady = false
    private val liquidGlassWarmupRunnables = arrayListOf<Runnable>()
    private val liquidGlassWarmupDelays = longArrayOf(48L, 180L, 420L, 900L)
    private val liquidGlassSetupRunnable = Runnable {
        if (!isFinishing && !isDestroyed) {
            setupLiquidGlass()
        }
    }
    private val hideBottomIndicatorRunnable = Runnable {
        binding.bottomNavigationIndicatorContainer.animate()
            .alpha(0f)
            .scaleX(0.88f)
            .scaleY(0.88f)
            .setDuration(220L)
            .setInterpolator(bottomGlassPulseInterpolator)
            .start()
    }

    override fun setupSystemBar() {
        super.setupSystemBar()
        if (AppConfig.isMainTransparentStatusBar) {
            hideMainStatusBar()
        } else {
            showMainStatusBar()
        }
    }

    private fun hideMainStatusBar() {
        setHuaweiDisplayCutoutShortEdgesCompat(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.hide(WindowInsets.Type.statusBars())
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
    }

    private fun showMainStatusBar() {
        setHuaweiDisplayCutoutShortEdgesCompat(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.show(WindowInsets.Type.statusBars())
        } else {
            @Suppress("DEPRECATION")
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        }
        setStatusBarColorAuto(
            ThemeStore.statusBarColor(this, AppConfig.isTransparentStatusBar),
            AppConfig.isTransparentStatusBar,
            fullScreen
        )
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        setupMainBackgroundLayer()
        upBottomMenu()
        initView()
        handleTargetIntent(intent)
        onBackPressedDispatcher.addCallback(this) {
            if (pagePosition != bookshelfPosition()) {
                binding.viewPagerMain.currentItem = bookshelfPosition()
                return@addCallback
            }
            // 映舟内嵌：返回键直接回映舟壳，不双击退出、不退到后台像另一个 App
            finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTargetIntent(intent)
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        lifecycleScope.launch {
            //隐私协议
            if (!privacyPolicy()) return@launch
            clipboardImportEnabled = true
            scheduleShibbolethImport(500L)
            //版本更新
            upVersion()
            //设置本地密码
            setLocalPassword()
            notifyAppCrash()
            //备份同步
            backupSync()
            //设置回调
            viewModel.setActivityCallback(this@MainActivity)
            //自动更新书源
            binding.viewPagerMain.postDelayed(1000) {
                viewModel.ruleSubsUp()
            }
            //自动更新书籍
            val isAutoRefreshedBook = savedInstanceState?.getBoolean("isAutoRefreshedBook") ?: false
            if (AppConfig.autoRefreshBook && !isAutoRefreshedBook) {
                binding.viewPagerMain.postDelayed(2000) {
                    viewModel.upAllBookToc()
                }
            }
            binding.viewPagerMain.postDelayed(3000) {
                viewModel.postLoad()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (clipboardImportEnabled) {
            scheduleShibbolethImport(500L)
        }
        refreshMainThemeBackground()
        refreshBottomNavigationConfig()
        binding.root.post {
            scheduleLiquidGlassWarmup()
        }
    }

    override fun onPause() {
        binding.root.removeCallbacks(shibbolethImportRunnable)
        super.onPause()
    }

    private fun scheduleShibbolethImport(delayMillis: Long) {
        binding.root.removeCallbacks(shibbolethImportRunnable)
        binding.root.postDelayed(shibbolethImportRunnable, delayMillis)
    }

    private fun readShibbolethFromClipboard() {
        if (!clipboardImportEnabled ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            supportFragmentManager.isStateSaved
        ) {
            return
        }
        val text = getClipText()
        if (!ShibbolethCodec.looksLikeCode(text)) {
            rejectedShibbolethHash = null
            return
        }
        val codeText = requireNotNull(text)
        val payload = ShibbolethCodec.decode(codeText).getOrElse {
            notifyRejectedShibboleth(codeText)
            return
        }
        if (payload.isExpired()) {
            rejectedShibbolethHash = null
            clearClip()
            toastOnUi(R.string.shibboleth_expired)
            return
        }
        val dialog = when (payload.type) {
            ShibbolethCodec.BOOK_SOURCE -> ImportBookSourceDialog(payload.url)
            ShibbolethCodec.RSS_SOURCE -> ImportRssSourceDialog(payload.url)
            ShibbolethCodec.DICT_RULE -> ImportDictRuleDialog(payload.url)
            ShibbolethCodec.REPLACE_RULE -> ImportReplaceRuleDialog(payload.url)
            ShibbolethCodec.TOC_RULE -> ImportTxtTocRuleDialog(payload.url)
            ShibbolethCodec.TTS_RULE -> ImportHttpTtsDialog(payload.url)
            else -> {
                notifyRejectedShibboleth(codeText)
                return
            }
        }
        rejectedShibbolethHash = null
        clearClip()
        alert(R.string.shibboleth, R.string.shibboleth_import_confirm) {
            positiveButton(R.string.sure) {
                showDialogFragment(dialog)
            }
            cancelButton()
        }
    }

    private fun notifyRejectedShibboleth(text: String) {
        val hash = text.hashCode()
        if (rejectedShibbolethHash == hash) return
        rejectedShibbolethHash = hash
        toastOnUi(R.string.shibboleth_invalid)
    }

    override fun upBackgroundImage() {
        refreshMainThemeBackground(force = true)
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_bookshelf -> selectPagerPage(idBookshelf, smoothScroll = false)
            R.id.menu_discovery -> selectPagerPage(idExplore, smoothScroll = true)
            // 动作键：不进 Pager、不占选中态（return false 保指示透镜不动）
            R.id.menu_book_source -> startActivity(
                Intent(
                    this,
                    io.legado.app.ui.book.source.manage.BookSourceActivity::class.java
                )
            )
            R.id.menu_return_home -> finish()
        }
        return false
    }

    private fun selectPagerPage(fragmentId: Int, smoothScroll: Boolean) {
        realPositions.indexOf(fragmentId)
            .takeIf { it >= 0 }
            ?.let { binding.viewPagerMain.setCurrentItem(it, smoothScroll) }
    }

    private fun bookshelfPosition(): Int =
        ReaderHomeRules.pagerPosition(ReaderHomeRules.BottomKey.BOOKSHELF)

    override fun onNavigationItemReselected(item: MenuItem) {
        when (item.itemId) {
            R.id.menu_bookshelf -> {
                if (System.currentTimeMillis() - bookshelfReselected > 300) {
                    bookshelfReselected = System.currentTimeMillis()
                } else {
                    (fragmentMap[getFragmentId(bookshelfPosition())] as? BaseBookshelfFragment)?.gotoTop()
                }
            }

            R.id.menu_discovery -> {
                if (System.currentTimeMillis() - exploreReselected > 300) {
                    exploreReselected = System.currentTimeMillis()
                } else {
                    (fragmentMap[idExplore] as? ExploreFragment)?.compressExplore()
                }
            }
        }
    }

    private fun initView() = binding.run {
        val initialPage = resolveHomePagePosition()
        pagePosition = initialPage
        viewPagerMain.setEdgeEffectColor(primaryColor)
        viewPagerMain.offscreenPageLimit = (bottomMenuCount - 1).coerceAtLeast(1)
        viewPagerMain.adapter = adapter
        viewPagerMain.setCurrentItem(initialPage, false)
        viewPagerMain.addOnPageChangeListener(PageChangeCallback())
        bottomNavigationView.setOnNavigationItemSelectedListener(this@MainActivity)
        bottomNavigationView.setOnNavigationItemReselectedListener(this@MainActivity)
        bottomNavigationView.menu.findItem(getBottomNavigationItemId(initialPage))?.isChecked = true
        applyBottomNavigationIcons()
        // 搜索入口在书架/发现页头内，底栏不再挂搜索圆钮（与主界面同规格）。
        syncLiquidGlassSampleBackground()
        scheduleLiquidGlassWarmup()
        contentContainer.doOnPreDraw {
            liquidGlassReady = true
            scheduleLiquidGlassWarmup()
        }
        bottomNavigationView.doOnLayout {
            updateBottomNavigationIndicator(animate = false)
        }
        bottomControls.setOnApplyWindowInsetsListenerCompat { view, windowInsets ->
            val height = windowInsets.navigationBarHeight
            bottomNavigationInset = height
            view.bottomPadding = floatingBottomControlsBottomPadding()
            applyBottomNavigationShape()
            windowInsets.inset(0, 0, 0, height)
        }
        applyBottomLayoutMode()
    }

    private fun handleTargetIntent(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_TARGET_PAGE) != TARGET_BOOKSHELF) return
        intent.removeExtra(EXTRA_TARGET_PAGE)
        binding.viewPagerMain.post {
            openBookshelfPage()
        }
    }

    private fun openBookshelfPage() = binding.run {
        val position = bookshelfPosition()
        pagePosition = position
        viewPagerMain.setCurrentItem(position, false)
        bottomNavigationView.menu.findItem(R.id.menu_bookshelf)?.isChecked = true
        updateBottomNavigationIndicator(animate = false)
    }

    private fun scheduleLiquidGlassSetup(delayMillis: Long = 0L) {
        if (isFinishing || isDestroyed) return
        binding.bottomControls.removeCallbacks(liquidGlassSetupRunnable)
        if (delayMillis > 0L) {
            binding.bottomControls.postDelayed(liquidGlassSetupRunnable, delayMillis)
        } else {
            binding.bottomControls.post(liquidGlassSetupRunnable)
        }
    }

    private fun scheduleLiquidGlassWarmup() {
        if (isFinishing || isDestroyed) return
        clearLiquidGlassCallbacks()
        scheduleLiquidGlassSetup()
        liquidGlassWarmupDelays.forEach { delay ->
            val runnable = Runnable {
                if (!isFinishing && !isDestroyed) {
                    invalidateLiquidGlassSampleTarget()
                    setupLiquidGlass()
                }
            }
            liquidGlassWarmupRunnables.add(runnable)
            binding.bottomControls.postDelayed(runnable, delay)
        }
    }

    private fun clearLiquidGlassCallbacks() = binding.run {
        bottomControls.removeCallbacks(liquidGlassSetupRunnable)
        liquidGlassWarmupRunnables.forEach { bottomControls.removeCallbacks(it) }
        liquidGlassWarmupRunnables.clear()
    }

    private fun resetLiquidGlassBindingState() {
        liquidGlassReady = false
    }

    private fun setupMainBackgroundLayer() {
        binding.contentContainer.setBackgroundColor(MainThemeBackgroundState.signature(this).fallbackColor)
        binding.liquidGlassSampleBackground.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.liquidGlassSampleBackground.setContent {
            MainThemeBackgroundLayer(version = mainBackgroundVersion)
        }
    }

    private fun invalidateLiquidGlassSampleTarget() = binding.run {
        liquidGlassSampleBackground.invalidate()
        viewPagerMain.invalidate()
        contentContainer.invalidate()
        bottomNavigationGlassView.invalidate()
        bottomNavigationIndicatorGlassView.invalidate()
    }

    private fun syncLiquidGlassSampleBackground() = binding.run {
        mainBackgroundVersion += 1
        invalidateLiquidGlassSampleTarget()
    }

    private fun refreshMainThemeBackground(
        force: Boolean = false,
        scheduleWarmup: Boolean = true
    ) {
        val signature = MainThemeBackgroundState.signature(this)
        if (!force && signature == mainBackgroundSignature) {
            return
        }
        mainBackgroundSignature = signature
        binding.contentContainer.setBackgroundColor(signature.fallbackColor)
        super.upBackgroundImage()
        syncLiquidGlassSampleBackground()
        if (scheduleWarmup) {
            binding.root.post {
                scheduleLiquidGlassWarmup()
            }
        }
    }

    private fun refreshBottomNavigationConfig() {
        val signature = NavigationBarIconConfig.currentSignature(AppConfig.isNightTheme)
        if (bottomNavigationConfigSignature == signature) {
            return
        }
        bottomNavigationConfigSignature = signature
        NavigationBarIconConfig.applyCurrentBottomConfig(AppConfig.isNightTheme)
        applyBottomNavigationIcons()
        applyBottomLayoutMode()
        scheduleLiquidGlassWarmup()
        binding.bottomNavigationView.doOnLayout {
            updateBottomNavigationIndicator(animate = false)
        }
    }

    private fun refreshMainTopBars(view: View) {
        if (view is MainTopBarView) {
            view.refreshStyle()
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                refreshMainTopBars(view.getChildAt(index))
            }
        }
    }

    // 30 阅读底栏同主页夜航：恒悬浮玻璃胶囊四键带标签，不受旧
    // bottomBarLayoutMode 偏好（standard/sidebar 残留）影响，真机曾因此没变化。


    // 阅读底栏恒悬浮玻璃胶囊四键带标签，与主界面 dock 同规格；
    // 不受旧 bottomBarLayoutMode 偏好（standard/sidebar 残留）影响。
    private fun applyBottomLayoutMode() = binding.run {
        viewPagerMain.swipeEnabled = true
        bottomControls.isVisible = true
        applyBottomNavigationShape()
        bottomNavigationView.menu.findItem(getBottomNavigationItemId(pagePosition))?.isChecked = true
    }

    private fun applyBottomNavigationShape() = binding.run {
        val horizontalPadding = resources.getDimensionPixelSize(R.dimen.main_bottom_nav_horizontal_padding)
        val floatingContentHeight = resources.getDimensionPixelSize(R.dimen.main_bottom_bar_height)
        // 与映舟主界面 dock 同规格：居中簇而非整宽平铺，公式见 ReaderHomeRules。
        val screenWidthDp = resources.displayMetrics.widthPixels /
            resources.displayMetrics.density
        val itemCount = bottomNavigationView.menu.size().coerceAtLeast(1)
        val dockSidePadding = (ReaderHomeRules.dockSidePaddingDp(screenWidthDp, itemCount) *
            resources.displayMetrics.density).toInt()
        bottomControls.setPadding(
            dockSidePadding,
            bottomControls.paddingTop,
            dockSidePadding,
            floatingBottomControlsBottomPadding()
        )
        bottomControls.requestLayout()
        // 与主界面同逻辑：显示方式/图标大小跟随「底部导航栏」设计设置。
        bottomNavigationView.labelVisibilityMode =
            if (AppConfig.yzBottomBarLabelMode == "icon")
                NavigationBarView.LABEL_VISIBILITY_UNLABELED
            else NavigationBarView.LABEL_VISIBILITY_LABELED
        bottomNavigationView.itemIconSize =
            ReaderHomeRules.bottomBarGlyphDp(AppConfig.yzBottomBarIconSize).dpToPx()
        bottomNavigationView.post { applyBottomDesignToItems() }
        bottomNavigationView.setPadding(horizontalPadding, 0, horizontalPadding, 0)
        bottomNavigationView.minimumHeight = floatingContentHeight
        bottomNavigationGlass.layoutParams = bottomNavigationGlass.layoutParams.apply {
            height = floatingContentHeight
        }
    }


    private fun floatingBottomControlsBottomPadding(): Int {
        return bottomNavigationInset +
                resources.getDimensionPixelSize(R.dimen.main_bottom_controls_bottom_padding)
    }


    private fun setupLiquidGlass() {
        binding.run {
            val bottomPillRadius = ReaderHomeRules
                .bottomBarRadiusDp(AppConfig.bottomBarEffectMode).dpToPx()
            val indicatorPillRadius = measuredPillRadius(
                bottomNavigationIndicatorContainer,
                bottomIndicatorCornerRadius
            )
            if (AppConfig.isEInkMode) {
                bottomNavigationGlassView.visibility = android.view.View.GONE
                bottomNavigationIndicatorContainer.visibility = android.view.View.GONE
                bottomNavigationIndicatorGlassView.visibility = android.view.View.GONE
                bottomNavigationShellOverlay.visibility = android.view.View.VISIBLE
                bottomNavigationShellOverlay.background = createEInkBottomShellDrawable(
                    cornerRadius = bottomPillRadius,
                    oval = false
                )
                bottomNavigationView.setBackgroundColor(Color.TRANSPARENT)
                return
            }
            val effectMode = AppConfig.bottomBarEffectMode
            if (effectMode == "solid") {
                bottomNavigationGlassView.visibility = android.view.View.GONE
                bottomNavigationIndicatorGlassView.visibility = android.view.View.GONE
                bottomNavigationShellOverlay.isVisible = true
                bottomNavigationIndicatorContainer.isVisible = true
                bottomNavigationIndicatorContainer.alpha = 1f
                bottomNavigationIndicatorContainer.scaleX = 1f
                bottomNavigationIndicatorContainer.scaleY = 1f
                bottomNavigationShellOverlay.background = createSolidBottomShellDrawable(
                    cornerRadius = bottomPillRadius,
                    oval = false
                )
                bottomNavigationView.setBackgroundColor(Color.TRANSPARENT)
                bottomNavigationIndicatorOverlay.background =
                    createSolidBottomIndicatorDrawable(indicatorPillRadius)
                updateBottomNavigationIndicator(animate = false)
                return
            }
            bottomNavigationIndicatorContainer.isVisible = true
            bottomNavigationIndicatorContainer.alpha = 0f
            bottomNavigationIndicatorContainer.scaleX = 0.82f
            bottomNavigationIndicatorContainer.scaleY = 0.82f
            bottomNavigationShellOverlay.isVisible = true
            bottomNavigationView.setBackgroundColor(Color.TRANSPARENT)
            bottomNavigationGlassView.visibility = android.view.View.VISIBLE
            bottomNavigationIndicatorGlassView.visibility = android.view.View.VISIBLE
            val glassLevel = when (effectMode) {
                "frosted" -> bottomBarOpacityLevel(AppConfig.frostedGlassLevel)
                else -> bottomBarOpacityLevel(AppConfig.liquidGlassLevel)
            }
            val frostedMode = effectMode == "frosted"
            val blurRadius = if (frostedMode) {
                (12f + glassLevel * 18f).dpToPx()
            } else {
                (8f + glassLevel * 10f).dpToPx()
            }
            val tintAlpha = if (frostedMode) {
                0.05f + glassLevel * 0.10f
            } else {
                0.02f + glassLevel * 0.05f
            }
            val dispersion = if (frostedMode) {
                (0.10f + glassLevel * 0.12f).coerceAtMost(0.28f)
            } else {
                (0.20f + glassLevel * 0.24f).coerceAtMost(0.48f)
            }
            val refractionHeight = if (frostedMode) {
                (14f + glassLevel * 8f).dpToPx()
            } else {
                (22f + glassLevel * 12f).dpToPx()
            }
            val refractionOffset = if (frostedMode) {
                (26f + glassLevel * 16f).dpToPx()
            } else {
                (42f + glassLevel * 24f).dpToPx()
            }
            bottomNavigationShellOverlay.background = createLiquidGlassShellDrawable(
                glassLevel = glassLevel,
                cornerRadius = bottomPillRadius,
                oval = false,
                selected = false
            )
            bottomNavigationIndicatorOverlay.background = createLiquidGlassShellDrawable(
                glassLevel = glassLevel,
                cornerRadius = indicatorPillRadius,
                oval = false,
                selected = true
            )
            if (!liquidGlassReady || !contentContainer.isLaidOut || !bottomControls.isLaidOut) {
                contentContainer.doOnPreDraw {
                    liquidGlassReady = true
                    scheduleLiquidGlassSetup(delayMillis = 32L)
                }
                return
            }
            setupLiquidGlassView(
                liquidGlassView = bottomNavigationGlassView,
                cornerRadius = bottomPillRadius,
                refractionHeight = refractionHeight,
                refractionOffset = refractionOffset,
                blurRadius = blurRadius,
                dispersion = dispersion,
                tintAlpha = tintAlpha,
                elasticEnabled = true,
                touchEffectEnabled = true,
                pixelSafePill = true
            )
            setupLiquidGlassView(
                liquidGlassView = bottomNavigationIndicatorGlassView,
                cornerRadius = indicatorPillRadius,
                refractionHeight = (refractionHeight * 0.9f).coerceAtLeast(16f.dpToPx()),
                refractionOffset = (refractionOffset * 0.72f).coerceAtLeast(46f.dpToPx()),
                blurRadius = (blurRadius * 0.78f).coerceAtLeast(5f.dpToPx()),
                dispersion = (dispersion + 0.08f).coerceAtMost(1f),
                tintAlpha = (tintAlpha + 0.05f).coerceAtMost(0.28f),
                elasticEnabled = true,
                touchEffectEnabled = true,
                pixelSafePill = false
            )
        }
    }

    private fun refreshAppearanceKit() = binding.root.run {
        removeCallbacks(appearanceRefreshRunnable)
        post(appearanceRefreshRunnable)
    }

    private fun refreshAppearanceKitNow() = binding.run {
        bottomNavigationConfigSignature = ""
        NavigationBarIconConfig.applyCurrentBottomConfig(AppConfig.isNightTheme)
        bottomNavigationView.menu.clear()
        bottomNavigationView.inflateMenu(R.menu.main_bnv)
        applyBottomNavigationIcons()
        onUpBooksBadgeView = null
        upBottomMenu()
        refreshMainThemeBackground(force = true, scheduleWarmup = false)
        applyBottomLayoutMode()
        refreshMainTopBars(root)
        scheduleLiquidGlassWarmup()
        bottomNavigationView.doOnLayout {
            updateBottomNavigationIndicator(animate = false)
        }
    }


    private fun measuredPillRadius(view: View, fallback: Float): Float {
        val width = view.width.takeIf { it > 0 } ?: return fallback
        val height = view.height.takeIf { it > 0 } ?: return fallback
        return min(width, height) / 2f
    }

    private fun applyBottomNavigationIcons() = binding.run {
        val hasCustom = NavigationBarIconConfig.applyTo(
            bottomNavigationView.menu,
            this@MainActivity,
            AppConfig.isNightTheme
        )
        if (hasCustom) {
            bottomNavigationView.itemIconTintList = null
        } else {
            bottomNavigationView.restoreThemeIconTint()
        }
        applyBottomNavigationColors(hasCustomIcons = hasCustom)
    }

    /**
     * 底栏防御配色（绑投影色）：选中色以 accent 为首选、按实际落点推导——
     * 标准/实色模式压 primary indicator，墨水/玻璃模式压 bottomBackground shell；
     * 未选色以 secondaryText 为首选对 shell 底校验。对比不足翻黑/白，防白字浅底/黑字深底。
     */
    private fun applyBottomNavigationColors(hasCustomIcons: Boolean) = binding.run {
        val selectedSurface = when {
            AppConfig.isEInkMode -> bottomBackground
            AppConfig.bottomBarEffectMode == "solid" ->
                bottomIndicatorColor()
            else -> bottomBackground
        }
        val selectedColor = readableColorIntOn(
            accentColor,
            listOf(selectedSurface),
            minContrast = 4.5f
        )
        val unselectedColor = readableColorIntOn(
            secondaryTextColor,
            bottomBackground,
            minContrast = 4.5f
        )
        val colors = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(android.R.attr.state_selected),
                intArrayOf()
            ),
            intArrayOf(selectedColor, selectedColor, unselectedColor)
        )
        bottomNavigationView.itemTextColor = colors
        if (!hasCustomIcons) {
            bottomNavigationView.itemIconTintList = colors
        }
    }

    /** indicator 色绑 primary；与 shell 底撞色（对比 <1.5）时翻黑/白保证轮廓可见。 */
    private fun bottomIndicatorColor(): Int {
        return readableColorIntOn(primaryColor, bottomBackground, minContrast = 1.5f)
    }

    /** 夜航 prow 不对称圆角：左上大、右下小、对角两角居中。顺序 TL/TR/BR/BL。 */
    private fun prowCornerRadii(radius: Float): FloatArray {
        val large = radius
        val medium = radius * 0.55f
        val small = radius * 0.28f
        return floatArrayOf(
            large, large,
            medium, medium,
            small, small,
            medium, medium
        )
    }



    private fun createSolidBottomShellDrawable(cornerRadius: Float, oval: Boolean): GradientDrawable {
        val config = NavigationBarIconConfig.currentEntry(AppConfig.isNightTheme).config
        val baseColor = bottomBackground
        val alpha = standardBottomBarOpacityLevel(config.opacity)
        return GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) {
                cornerRadii = prowCornerRadii(cornerRadius)
            }
            setColor(AppColorUtils.withAlpha(baseColor, alpha))
            bottomBarBorderColor(config)?.let { setStroke(1.dpToPx(), it) }
        }
    }


    private fun bottomBarOpacityLevel(value: Int): Float {
        return (value.coerceIn(0, 100) / 200f).coerceIn(0f, 0.5f)
    }

    /** 实色模式底栏不透明度：配置百分比直映射 alpha（玻璃档另走上行减半口径）。 */
    private fun standardBottomBarOpacityLevel(value: Int): Float {
        return value.coerceIn(0, 100) / 100f
    }


    private fun createEInkBottomShellDrawable(cornerRadius: Float, oval: Boolean): GradientDrawable {
        val baseColor = bottomBackground
        return GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) {
                cornerRadii = prowCornerRadii(cornerRadius)
            }
            setColor(baseColor)
            setStroke(1.dpToPx(), AppColorUtils.withAlpha(Color.BLACK, 0.42f))
        }
    }

    private fun createSolidBottomIndicatorDrawable(cornerRadius: Float = bottomIndicatorCornerRadius): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = prowCornerRadii(cornerRadius)
            setColor(bottomIndicatorColor())
        }
    }


    private fun createLiquidGlassShellDrawable(
        glassLevel: Float,
        cornerRadius: Float,
        oval: Boolean,
        selected: Boolean
    ): GradientDrawable {
        val baseColor = bottomBackground
        val isLight = AppColorUtils.isColorLight(baseColor)
        // 映舟风格：选中透镜带主题强调色（暖金）玻璃面，未选保持中性玻璃。
        val surfaceColor = if (selected) {
            val a = accentColor
            val base = if (isLight) Color.WHITE else Color.rgb(22, 24, 28)
            Color.rgb(
                (Color.red(base) * 0.55f + Color.red(a) * 0.45f).toInt(),
                (Color.green(base) * 0.55f + Color.green(a) * 0.45f).toInt(),
                (Color.blue(base) * 0.55f + Color.blue(a) * 0.45f).toInt()
            )
        } else if (isLight) Color.WHITE else Color.rgb(22, 24, 28)
        val fallbackBoost = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) 0.08f else 0f
        val startAlpha = (0.18f + glassLevel * 0.16f + fallbackBoost).coerceIn(0f, 0.44f)
        val centerAlpha = (0.10f + glassLevel * 0.12f + fallbackBoost * 0.65f).coerceIn(0f, 0.32f)
        val endAlpha = (0.08f + glassLevel * 0.10f + fallbackBoost * 0.45f).coerceIn(0f, 0.26f)
        val selectedBoost = if (selected) 0.05f else 0f
        val strokeAlpha = (0.18f + glassLevel * 0.16f + selectedBoost).coerceIn(0f, 0.42f)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                AppColorUtils.withAlpha(surfaceColor, startAlpha + selectedBoost),
                AppColorUtils.withAlpha(surfaceColor, centerAlpha + selectedBoost),
                AppColorUtils.withAlpha(surfaceColor, endAlpha + selectedBoost)
            )
        ).apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) {
                setCornerRadius(cornerRadius)
            }
            setStroke(
                1.dpToPx(),
                bottomBarBorderColor() ?: if (selected) {
                    AppColorUtils.withAlpha(accentColor, 0.55f)
                } else {
                    AppColorUtils.withAlpha(surfaceColor, strokeAlpha)
                }
            )
        }
    }

    private fun bottomBarBorderColor(
        config: NavigationBarIconConfig.Config = NavigationBarIconConfig.currentEntry(AppConfig.isNightTheme).config
    ): Int? {
        val color = config.borderColor ?: return null
        return AppColorUtils.withAlpha(color, config.borderAlpha.coerceIn(0, 100) / 100f)
    }

    private fun setupLiquidGlassView(
        liquidGlassView: StableLiquidGlassView,
        cornerRadius: Float,
        refractionHeight: Float,
        refractionOffset: Float,
        blurRadius: Float,
        dispersion: Float,
        tintAlpha: Float,
        elasticEnabled: Boolean,
        touchEffectEnabled: Boolean,
        pixelSafePill: Boolean = false,
    ) {
        liquidGlassView.bind(binding.contentContainer)
        liquidGlassView.setCornerRadius(cornerRadius)
        liquidGlassView.setRefractionHeight(refractionHeight)
        liquidGlassView.setRefractionOffset(refractionOffset)
        liquidGlassView.setDispersion(dispersion)
        liquidGlassView.setBlurRadius(blurRadius)
        liquidGlassView.setTintAlpha(tintAlpha)
        liquidGlassView.setTintColorRed(1f)
        liquidGlassView.setTintColorGreen(1f)
        liquidGlassView.setTintColorBlue(1f)
        liquidGlassView.setDraggableEnabled(false)
        liquidGlassView.setElasticEnabled(elasticEnabled)
        liquidGlassView.setTouchEffectEnabled(touchEffectEnabled)
        liquidGlassView.setPixelSafePillEnabled(pixelSafePill)
        liquidGlassView.isClickable = false
        liquidGlassView.isFocusable = false
        liquidGlassView.invalidate()
    }

    private fun updateBottomNavigationIndicator(animate: Boolean) {
        if (AppConfig.isEInkMode) return
        val menuView = binding.bottomNavigationView.getChildAt(0) as? ViewGroup ?: return
        val itemView = findBottomNavigationItemView(menuView, getBottomNavigationItemId(pagePosition))
            ?: return
        val indicator = binding.bottomNavigationIndicatorContainer
        // 选中透镜与主界面同宽口径：整格宽减左右各 3dp。
        val line = ReaderHomeRules.bottomIndicatorIsLine(AppConfig.bottomBarEffectMode)
        val targetWidth = if (line) 22.dpToPx()
            else (itemView.width - 6.dpToPx()).coerceAtLeast(42.dpToPx())
        val targetHeight = if (line) 3.dpToPx()
            else resources.getDimensionPixelSize(R.dimen.main_bottom_indicator_height)
        indicator.layoutParams = indicator.layoutParams.apply {
            width = targetWidth
            height = targetHeight
        }
        val baseX = binding.bottomNavigationView.x + menuView.x + itemView.x
        val targetX = baseX + (itemView.width - targetWidth) / 2f
        val targetY = if (line)
            (binding.bottomNavigationGlass.height - targetHeight - 5.dpToPx()).coerceAtLeast(0).toFloat()
            else (binding.bottomNavigationGlass.height - targetHeight).coerceAtLeast(0) / 2f
        indicator.y = targetY
        if (!animate || !indicator.isLaidOut) {
            indicator.x = targetX
            playBottomNavigationIndicatorAnimation(animate = false)
            return
        }
        val startX = indicator.x
        bottomIndicatorAnimator.cancel()
        bottomIndicatorAnimator.removeAllUpdateListeners()
        bottomIndicatorAnimator.setFloatValues(startX, targetX)
        bottomIndicatorAnimator.addUpdateListener { animator ->
            indicator.x = animator.animatedValue as Float
        }
        bottomIndicatorAnimator.start()
        playBottomNavigationIndicatorAnimation(animate = true)
    }

    private fun playBottomNavigationIndicatorAnimation(animate: Boolean) {
        if (AppConfig.isEInkMode) return
        val indicator = binding.bottomNavigationIndicatorContainer
        indicator.removeCallbacks(hideBottomIndicatorRunnable)
        indicator.animate().cancel()
        indicator.isVisible = true
        if (!animate) {
            indicator.alpha = 1f
            indicator.scaleX = 1f
            indicator.scaleY = 1f
        } else {
            indicator.alpha = 0.94f
            indicator.scaleX = 0.90f
            indicator.scaleY = 1.08f
            indicator.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280L)
                .setInterpolator(OvershootInterpolator(0.78f))
                .start()
            binding.bottomNavigationGlass.animate()
                .scaleX(1.01f)
                .scaleY(1.02f)
                .setDuration(120L)
                .withEndAction {
                    binding.bottomNavigationGlass.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220L)
                        .setInterpolator(bottomGlassPulseInterpolator)
                        .start()
                }
                .start()
        }
        // 与主界面一致：选中透镜/航迹线常驻，不再 780ms 后消失。
        applyBottomDesignToItems()
    }

    /**
     * 底栏单格设计与主界面 GlassNavItem 同逻辑：仅文字时藏图标、
     * 选中彩色图标块（书架绿/发现青固定配色+白图形）或主色图标、
     * 动作键（书源/返回主页）永不选中。Material item 内部图标/标签
     * 视图按类型遍历，不依赖内部 id。
     */
    private fun applyBottomDesignToItems() = binding.run {
        val menuView = bottomNavigationView.getChildAt(0) as? ViewGroup ?: return@run
        val labelMode = AppConfig.yzBottomBarLabelMode
        val tile = AppConfig.yzBottomBarSelectedTile && labelMode != "text"
        val slot = ReaderHomeRules.bottomBarIconSlotDp(AppConfig.yzBottomBarIconSize).dpToPx()
        var visibleIndex = 0
        for (index in 0 until menuView.childCount) {
            val item = menuView.getChildAt(index)
            if (item.visibility != View.VISIBLE) continue
            val key = ReaderHomeRules.bottomKeys.getOrNull(visibleIndex++)
            val selected = key != null && ReaderHomeRules.isPagerKey(key) &&
                ReaderHomeRules.pagerPosition(key) == pagePosition
            fun walk(view: View) {
                when (view) {
                    is ImageView -> {
                        view.isVisible = labelMode != "text"
                        if (labelMode == "text") {
                            view.layoutParams = view.layoutParams.apply { width = 0; height = 0 }
                        }
                        if (selected && tile) {
                            view.tag = "yzTile"
                            view.layoutParams = view.layoutParams.apply {
                                width = slot; height = slot
                            }
                            val hue = if (key == ReaderHomeRules.BottomKey.DISCOVERY) 176f else 122f
                            view.background = GradientDrawable(
                                GradientDrawable.Orientation.TL_BR,
                                intArrayOf(
                                    Color.HSVToColor(floatArrayOf(hue, .78f, .62f)),
                                    Color.HSVToColor(floatArrayOf(hue + 28f, .78f, .72f))
                                )
                            ).apply {
                                cornerRadius = slot * .34f
                                setStroke(1.dpToPx(), Color.argb(140, 255, 255, 255))
                            }
                            view.setPadding(slot / 4, slot / 4, slot / 4, slot / 4)
                            view.imageTintList = ColorStateList.valueOf(Color.WHITE)
                        } else if (view.tag == "yzTile") {
                            view.tag = null
                            view.background = null
                            view.setPadding(0, 0, 0, 0)
                            view.imageTintList = null
                            val glyph = ReaderHomeRules
                                .bottomBarGlyphDp(AppConfig.yzBottomBarIconSize).dpToPx()
                            view.layoutParams = view.layoutParams.apply {
                                width = glyph; height = glyph
                            }
                        }
                    }
                    is TextView -> view.isVisible = labelMode != "icon"
                }
                if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
            }
            walk(item)
        }
    }

    private fun findBottomNavigationItemView(menuView: ViewGroup, itemId: Int): View? {
        for (index in 0 until menuView.childCount) {
            val child = menuView.getChildAt(index)
            if (child.id == itemId && child.visibility == View.VISIBLE) {
                return child
            }
        }
        var visibleIndex = 0
        for (index in 0 until menuView.childCount) {
            val child = menuView.getChildAt(index)
            if (child.visibility == View.VISIBLE) {
                if (visibleIndex == pagePosition) return child
                visibleIndex++
            }
        }
        return null
    }

    private fun getBottomNavigationItemId(position: Int): Int =
        when (ReaderHomeRules.keyAtPagerPosition(position)) {
            ReaderHomeRules.BottomKey.DISCOVERY -> R.id.menu_discovery
            else -> R.id.menu_bookshelf
        }


    /**
     * 用户隐私与协议
     */
    private suspend fun privacyPolicy(): Boolean = suspendCancellableCoroutine sc@{ block ->
        // 映舟内嵌：隐私协议并入映舟首启口径，首进阅读不弹窗挡路、不拒绝踢出
        if (!LocalConfig.privacyPolicyOk) LocalConfig.privacyPolicyOk = true
        if (LocalConfig.privacyPolicyOk) {
            block.resume(true)
            return@sc
        }
        val privacyPolicy = String(assets.open("privacyPolicy.md").readBytes())
        alert(getString(R.string.privacy_policy), privacyPolicy) {
            positiveButton(R.string.agree) {
                LocalConfig.privacyPolicyOk = true
                block.resume(true)
            }
            negativeButton(R.string.refuse) {
                finish()
                block.resume(false)
            }
        }
    }

    /**
     * 版本更新日志
     */
    private suspend fun upVersion() {
        // 映舟内嵌：不弹 Archive 更新日志/检查更新弹窗（更新由映舟统一管理），
        // 仅静默记录版本，避免首进阅读被弹窗挡路。
        if (LocalConfig.versionCode != appInfo.versionCode) {
            LocalConfig.versionCode = appInfo.versionCode
        }
    }

    /**
     * 设置本地密码
     */
    private suspend fun setLocalPassword() {
        // 映舟内嵌：首进阅读不强制弹设置本地密码；默认无密码，
        // 需要时用户仍可在阅读设置里自行设置，功能不丢。
        if (LocalConfig.password == null) {
            LocalConfig.password = ""
        }
    }

    private fun notifyAppCrash() {
        if (!LocalConfig.appCrash || BuildConfig.DEBUG) {
            return
        }
        LocalConfig.appCrash = false
        alert(getString(R.string.draw), "检测到阅读发生了崩溃，是否打开崩溃日志以便报告问题？") {
            yesButton {
                showDialogFragment<CrashLogsDialog>()
            }
            noButton()
        }
    }

    /**
     * 备份同步
     */
    private fun backupSync() {
        if (!AppConfig.autoCheckNewBackup) {
            return
        }
        lifecycleScope.launch {
            val lastBackupFile =
                withContext(IO) { AppCloudStorage.lastBackup().getOrNull() } ?: return@launch
            if (lastBackupFile.lastModify - LocalConfig.lastBackup > DateUtils.MINUTE_IN_MILLIS) {
                LocalConfig.lastBackup = lastBackupFile.lastModify
                alert(R.string.restore, R.string.webdav_after_local_restore_confirm) {
                    cancelButton()
                    okButton {
                        viewModel.restoreWebDav(lastBackupFile.displayName)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (AppConfig.autoRefreshBook) {
            outState.putBoolean("isAutoRefreshedBook", true)
        }
    }

    override fun onDestroy() {
        binding.root.removeCallbacks(appearanceRefreshRunnable)
        clearLiquidGlassCallbacks()
        resetLiquidGlassBindingState()
        super.onDestroy()
        Coroutine.async {
            BookHelp.clearInvalidCache()
        }
        Backup.autoBack(this)
    }

    /**
     * 如果重启太快fragment不会重建,这里更新一下书架的排序
     */
    override fun recreate() {
        (fragmentMap[getFragmentId(bookshelfPosition())] as? BaseBookshelfFragment)?.run {
            upSort()
        }
        super.recreate()
    }

    override fun observeLiveBus() {
        viewModel.onUpBooksLiveData.observe(this) {
            if (onUpBooksBadgeView == null) {
                onUpBooksBadgeView = binding.bottomNavigationView.addBadgeView(bookshelfPosition())
            }
            onUpBooksBadgeView!!.setBadgeCount(it)
        }
        observeEvent<String>(EventBus.RECREATE) {
            refreshMainThemeBackground(force = true, scheduleWarmup = false)
            recreate()
        }
        observeEvent<Boolean>(EventBus.NAVIGATION_BAR_CHANGED) {
            if (it == AppConfig.isNightTheme) {
                refreshAppearanceKit()
            }
        }
        observeEvent<Boolean>(EventBus.TOP_BAR_CHANGED) {
            if (it == AppConfig.isNightTheme) {
                refreshAppearanceKit()
            }
        }
        observeEvent<Boolean>(EventBus.MAIN_APPEARANCE_KIT_CHANGED) {
            refreshAppearanceKit()
        }
        observeEvent<Boolean>(EventBus.NOTIFY_MAIN) {
            refreshAppearanceKit()
            if (it) {
                binding.root.post {
                    pagePosition = resolveHomePagePosition().coerceIn(0, bottomMenuCount - 1)
                    binding.viewPagerMain.setCurrentItem(pagePosition, false)
                }
            }
        }
        observeEvent<String>(PreferKey.threadCount) {
            viewModel.upPool()
        }
    }

    private fun upBottomMenu() {
        // 底栏四键固定（ReaderHomeRules.bottomKeys），配置层只供图标/标题规格。
        rebuildBottomNavigationMenu(
            binding.bottomNavigationView.menu,
            MainBottomNavConfig.visibleItems()
        )
        pagePosition = pagePosition.coerceIn(0, bottomMenuCount - 1)
        adapter.notifyDataSetChanged()
        applyBottomNavigationIcons()
        binding.bottomNavigationView.post {
            updateBottomNavigationIndicator(animate = false)
        }
    }

    private fun rebuildBottomNavigationMenu(
        menu: Menu,
        visibleItems: List<MainBottomNavConfig.ItemState>
    ) {
        menu.clear()
        visibleItems.forEachIndexed { index, item ->
            val spec = MainBottomNavConfig.spec(item.key) ?: return@forEachIndexed
            menu.add(0, spec.menuId, index, spec.titleRes).setIcon(spec.iconRes)
        }
    }


    fun selectAdjacentMainPage(direction: Int): Boolean {
        val target = (binding.viewPagerMain.currentItem + direction)
            .coerceIn(0, bottomMenuCount - 1)
        if (target == binding.viewPagerMain.currentItem) return false
        binding.viewPagerMain.setCurrentItem(target, true)
        return true
    }

    private fun resolveHomePagePosition(): Int =
        // 旧默认页 rss/my 已无入口，归一回书架；只有 explore 仍生效。
        if (AppConfig.defaultHomePage == "explore") {
            ReaderHomeRules.pagerPosition(ReaderHomeRules.BottomKey.DISCOVERY)
        } else {
            bookshelfPosition()
        }

    // 书架单骨架：存量 bookGroupStyle 偏好不再切换到 legado 文件夹式页面。
    private fun getFragmentId(position: Int): Int = realPositions[position]

    private inner class PageChangeCallback : ViewPager.SimpleOnPageChangeListener() {

        override fun onPageSelected(position: Int) {
            pagePosition = position
            binding.bottomNavigationView.menu.findItem(getBottomNavigationItemId(position))?.isChecked = true
            updateBottomNavigationIndicator(animate = true)
            scheduleLiquidGlassWarmup()
        }

    }

    @Suppress("DEPRECATION")
    private inner class TabFragmentPageAdapter(fm: FragmentManager) :
        FragmentStatePagerAdapter(fm, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT) {

        private fun getId(position: Int): Int {
            return getFragmentId(position)
        }

        override fun getItemPosition(any: Any): Int {
            val position = (any as MainFragmentInterface).position
                ?: return POSITION_NONE
            val fragmentId = getId(position)
            if ((fragmentId == idBookshelf && any is BookshelfFragment1)
                || (fragmentId == idExplore && any is ExploreFragment)
            ) {
                return POSITION_UNCHANGED
            }
            return POSITION_NONE
        }

        override fun getItem(position: Int): Fragment {
            return when (getId(position)) {
                idExplore -> ExploreFragment(position)
                else -> BookshelfFragment1(position)
            }
        }

        override fun getCount(): Int {
            return bottomMenuCount
        }

        override fun instantiateItem(container: ViewGroup, position: Int): Any {
            var fragment = super.instantiateItem(container, position) as Fragment
            if (fragment.isCreated && getItemPosition(fragment) == POSITION_NONE) {
                destroyItem(container, position, fragment)
                fragment = super.instantiateItem(container, position) as Fragment
            }
            fragmentMap[getId(position)] = fragment
            return fragment
        }

    }

    override fun openImportUi(type:Int, source: String) {
        when (type) {
            0 -> showDialogFragment(
                ImportBookSourceDialog(source)
            )
            1 -> showDialogFragment(
                ImportRssSourceDialog(source)
            )
            2 -> showDialogFragment(
                ImportReplaceRuleDialog(source)
            )
        }
    }

}
