package dev.yingzhou.app.ui

import dev.yingzhou.app.ui.home.InterfacePickerState
import dev.yingzhou.app.ui.home.interfacePickerState
import dev.yingzhou.app.ui.library.LibraryBodyState
import dev.yingzhou.app.ui.library.libraryBodyState
import dev.yingzhou.app.ui.live.liveErrorBannerVisible
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 小 bug 自查修复组 C 回归：片库首帧/失败三态、直播错误横幅可见性、
 * 切换接口弹层三态。纯判定函数单测，UI 接线靠真机验。
 */
class BugfixGroupCTest {

    @Test fun `library first load shows loading not empty`() {
        assertEquals(LibraryBodyState.LOADING,
            libraryBodyState(loading = true, error = null, count = 0))
    }

    @Test fun `library read failure shows error not empty`() {
        assertEquals(LibraryBodyState.ERROR,
            libraryBodyState(loading = false, error = "观看历史读取失败", count = 0))
    }

    @Test fun `library retry after failure shows loading`() {
        assertEquals(LibraryBodyState.LOADING,
            libraryBodyState(loading = true, error = "观看历史读取失败", count = 0))
    }

    @Test fun `library with data keeps list during refresh and failure`() {
        assertEquals(LibraryBodyState.LIST,
            libraryBodyState(loading = true, error = null, count = 3))
        assertEquals(LibraryBodyState.LIST,
            libraryBodyState(loading = false, error = "读取失败", count = 3))
        assertEquals(LibraryBodyState.LIST,
            libraryBodyState(loading = false, error = null, count = 0))
    }

    @Test fun `live banner shows when rows present`() {
        assertTrue(liveErrorBannerVisible("加载失败", rowsEmpty = false,
            programmeBranch = false, filteredContinue = false, sourcesTab = false))
    }

    @Test fun `live banner shows in programme branch even when rows empty`() {
        assertTrue(liveErrorBannerVisible("没对齐到频道", rowsEmpty = true,
            programmeBranch = true, filteredContinue = false, sourcesTab = false))
    }

    @Test fun `live banner shows when filtered empty but more pages`() {
        assertTrue(liveErrorBannerVisible("下一页失败", rowsEmpty = true,
            programmeBranch = false, filteredContinue = true, sourcesTab = false))
    }

    @Test fun `live banner hidden when error block owns empty page`() {
        assertFalse(liveErrorBannerVisible("加载失败", rowsEmpty = true,
            programmeBranch = false, filteredContinue = false, sourcesTab = false))
    }

    @Test fun `live banner hidden without error or on sources tab`() {
        assertFalse(liveErrorBannerVisible("", rowsEmpty = false,
            programmeBranch = false, filteredContinue = false, sourcesTab = false))
        assertFalse(liveErrorBannerVisible("加载失败", rowsEmpty = false,
            programmeBranch = false, filteredContinue = false, sourcesTab = true))
    }

    @Test fun `interface picker distinguishes loading empty ready`() {
        assertEquals(InterfacePickerState.LOADING,
            interfacePickerState(loaded = false, configCount = 0))
        assertEquals(InterfacePickerState.LOADING,
            interfacePickerState(loaded = false, configCount = 2))
        assertEquals(InterfacePickerState.EMPTY,
            interfacePickerState(loaded = true, configCount = 0))
        assertEquals(InterfacePickerState.READY,
            interfacePickerState(loaded = true, configCount = 1))
    }
}
