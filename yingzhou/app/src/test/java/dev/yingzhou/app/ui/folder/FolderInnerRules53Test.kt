package dev.yingzhou.app.ui.folder

import org.junit.Assert.assertEquals
import org.junit.Test

// 内页重设53·路C：文件夹网格列数。本机无 Java，未运行，随攒版打包跑全量。
class FolderInnerRules53Test {
    @Test fun columns() {
        assertEquals(3, folderColumns(360))
        assertEquals(7, folderColumns(900))
        assertEquals(2, folderColumns(200))
        assertEquals(8, folderColumns(2000))
        assertEquals(2, folderColumns(0))
        assertEquals(3, folderColumns(360, cellDp = 0))
    }
}
