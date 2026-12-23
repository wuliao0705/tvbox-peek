package io.legado.app.ui.main.bookshelf.compose

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import io.legado.app.ui.main.YingzhouReaderType
import io.legado.app.ui.widget.image.CoverImageView

/**
 * 映舟阅读书架骨架（微信读书式层级：继续阅读大卡 + 分节头 + 封面墙）：
 * 首屏 = 继续阅读大卡置顶 + 「全部书籍」分节头 + 原封面墙/列表。
 * 大卡取真实最近阅读（durChapterTime 最大且 >0），并从下方列表去重，
 * 不再是 legado「一打开就是等权列表」的骨架。纯逻辑可单测。
 */
object YingzhouReaderShelfLayout {

    data class Partition(
        val continueItem: BookshelfBookItemUi?,
        val rest: List<BookshelfItemUi>,
        val bookCount: Int,
        val folderCount: Int
    )

    /** 至少 2 本书才置顶大卡：只有 1 本时大卡+空墙反而更空。 */
    const val MIN_BOOKS_FOR_HERO = 2

    fun partition(items: List<BookshelfItemUi>): Partition {
        val books = items.filterIsInstance<BookshelfBookItemUi>()
        val hero = if (books.size >= MIN_BOOKS_FOR_HERO) {
            books.filter { it.display.durChapterTime > 0L }
                .maxWithOrNull(
                    compareBy<BookshelfBookItemUi> { it.display.durChapterTime }
                        .thenBy { it.display.durChapterIndex }
                        .thenBy { it.display.name }
                )
        } else {
            null
        }
        val rest = if (hero == null) items else items.filterNot { it.key == hero.key }
        return Partition(
            continueItem = hero,
            rest = rest,
            bookCount = books.size,
            folderCount = items.size - books.size
        )
    }

    /** 真实章节进度 0f..1f；总章数未知（<=0）返回 null，UI 不画假进度条。 */
    fun progressFraction(durChapterIndex: Int, totalChapterNum: Int): Float? {
        if (totalChapterNum <= 1) return null
        return (durChapterIndex.toFloat() / (totalChapterNum - 1).toFloat())
            .coerceIn(0f, 1f)
    }

    fun progressPercent(durChapterIndex: Int, totalChapterNum: Int): Int? =
        progressFraction(durChapterIndex, totalChapterNum)?.let { (it * 100f).toInt() }
}

// 船头形：与主界面/书源总览同一不对称圆角语言（左上右下大、右上左下小）。
private val HeroShape = RoundedCornerShape(
    topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YingzhouContinueReadingCard(
    item: BookshelfBookItemUi,
    modifier: Modifier = Modifier,
    fragment: Fragment? = null,
    lifecycle: Lifecycle? = null,
    onClick: (BookshelfItemUi) -> Unit,
    onLongClick: (BookshelfItemUi) -> Unit
) {
    val palette = rememberBookshelfListPalette()
    val display = item.display
    val progress = YingzhouReaderShelfLayout.progressFraction(
        display.durChapterIndex, display.totalChapterNum
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(HeroShape)
            .background(Color(palette.rowColor))
            .border(
                1.dp,
                palette.borderColor?.let { Color(it) } ?: palette.accent.copy(alpha = 0.35f),
                HeroShape
            )
            .combinedClickable(
                onClick = { onClick(item) },
                onLongClick = { onLongClick(item) }
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookshelfComposeCover(
            item = item,
            modifier = Modifier
                .width(72.dp)
                .height(96.dp)
                .clip(RoundedCornerShape(8.dp)),
            fragment = fragment,
            lifecycle = lifecycle,
            fillBounds = true,
            style = CoverImageView.CoverStyle.COMPACT
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "继续阅读",
                color = palette.accent,
                fontSize = YingzhouReaderType.CAPTION_SP.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = display.name,
                color = palette.primaryText,
                fontSize = YingzhouReaderType.HERO_TITLE_SP.sp,
                lineHeight = YingzhouReaderType.HERO_TITLE_LINE_SP.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = palette.titleFontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
            val chapter = display.durChapterTitle?.takeIf { it.isNotBlank() }
            Text(
                text = listOfNotNull(
                    display.author.takeIf { it.isNotBlank() },
                    chapter
                ).joinToString(" · ").ifBlank { "点开接着读" },
                color = palette.secondaryText,
                fontSize = YingzhouReaderType.META_SP.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
            if (progress != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.accent.copy(alpha = 0.18f))
                ) {
                    if (progress > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.accent)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.accent)
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "接着读",
                        color = Color.White,
                        fontSize = YingzhouReaderType.SUBTITLE_SP.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                val percent = YingzhouReaderShelfLayout.progressPercent(
                    display.durChapterIndex, display.totalChapterNum
                )
                val meta = listOfNotNull(
                    percent?.let { "已读 $it%" },
                    item.unreadCount.takeIf { it > 0 }?.let { "未读 $it 章" }
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = meta,
                        color = palette.secondaryText,
                        fontSize = YingzhouReaderType.META_SP.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun YingzhouShelfSectionHeader(
    bookCount: Int,
    folderCount: Int,
    modifier: Modifier = Modifier
) {
    val palette = rememberBookshelfListPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 4.dp, height = 16.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(palette.accent)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "全部书籍",
            color = palette.primaryText,
            fontSize = YingzhouReaderType.SECTION_SP.sp,
            lineHeight = YingzhouReaderType.SECTION_LINE_SP.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = palette.titleFontFamily,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = buildString {
                append("$bookCount 本")
                if (folderCount > 0) append(" · $folderCount 个分组")
            },
            color = palette.secondaryText,
            fontSize = YingzhouReaderType.META_SP.sp,
            maxLines = 1
        )
    }
}
