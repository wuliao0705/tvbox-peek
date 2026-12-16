package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 蒸馏第三轮：阅读锚点定位（正文变化后仍能找回位置）。 */
class ReadingLocatorTest {

private val text = "第一章开始。他推开门，看见院子里站着一个人。那人回过头来，微微一笑。故事就此展开。"

@Test fun resolveUnchangedText() {
val offset = text.indexOf("那人回过头")
val locator = ReadingLocator.capture(3, text, offset)
assertEquals(offset, ReadingLocator.resolve(locator, text))
}

@Test fun resolveAfterInsertionBefore() {
val offset = text.indexOf("那人回过头")
val locator = ReadingLocator.capture(3, text, offset)
// 书源换版在前面插入了广告段，偏移整体后移，靠上下文找回。
val changed = "下载App看全集。" + text
assertEquals(offset + "下载App看全集。".length, ReadingLocator.resolve(locator, changed))
}

@Test fun resolveFallsBackToRatio() {
val locator = ReadingLocator.capture(0, text, text.length / 2)
val replaced = "完全不同的正文。".repeat(10)
val resolved = ReadingLocator.resolve(locator, replaced)
assertEquals((locator.ratio * replaced.length).toInt(), resolved)
assertEquals(0, ReadingLocator.resolve(locator, ""))
}

@Test fun encodeDecodeRoundTrip() {
val locator = ReadingLocator.capture(7, text, 12)
val decoded = ReadingLocator.decode(ReadingLocator.encode(locator))
assertEquals(locator.chapterIndex, decoded?.chapterIndex)
assertEquals(locator.charOffset, decoded?.charOffset)
assertEquals(locator.before, decoded?.before)
assertEquals(locator.after, decoded?.after)
assertNull(ReadingLocator.decode("garbage"))
assertNull(ReadingLocator.decode(null))
}
}
