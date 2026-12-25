package dev.yingzhou.app.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.media3.common.Player

/** Shared by the player and the color editor. Coordinates are local to one line of text. */
internal class DanmakuInk {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val edge = Paint(fill).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }

    fun size(px: Float, strokeFactor: Float = 1f) {
        fill.textSize = px
        edge.textSize = px
        // 描边倍率 0=无描边（draw 跳过 edge），1=默认粗细，2=加倍。
        val factor = if (strokeFactor.isFinite()) strokeFactor.coerceIn(0f, 2f) else 1f
        edge.strokeWidth = if (factor <= 0f) 0f
            else (px * .075f * factor).coerceAtLeast(1f)
    }

    fun measure(text: String) = fill.measureText(text)
    fun centerBaseline() = -(fill.ascent() + fill.descent()) / 2f

    fun gradient(width: Float, o: PlaybackDisplayOptions): LinearGradient? {
        if (o.danmakuColorMode != DanmakuColorMode.GRADIENT) return null
        return LinearGradient(0f, 0f, width.coerceAtLeast(1f), 0f,
            o.danmakuGradientStart or Color.BLACK, o.danmakuGradientEnd or Color.BLACK, Shader.TileMode.CLAMP)
    }

    fun draw(canvas: Canvas, text: String, x: Float, y: Float, original: Int,
        shader: LinearGradient?, o: PlaybackDisplayOptions) {
        val alpha = (255 * o.danmakuOpacity).toInt().coerceIn(0, 255)
        edge.alpha = alpha
        fill.shader = shader // null for original/solid, before applying color
        fill.color = if (shader != null) Color.WHITE else if (o.useOriginalColors) original else o.danmakuColor
        fill.alpha = alpha
        val save = canvas.save()
        canvas.translate(x, y)
        if (edge.strokeWidth > 0f) canvas.drawText(text, 0f, 0f, edge)
        canvas.drawText(text, 0f, 0f, fill)
        canvas.restoreToCount(save)
        if (shader != null) fill.shader = null
    }
}

/** No full-screen bitmap layer. Only a moving comment needs a frame clock. */
class DanmakuView(context: Context) : View(context) {
    private class Flight(val comment: DanmakuComment, val lane: Int, val start: Long,
        val width: Float, var shader: LinearGradient?) {
        val fixed = comment.mode == 4 || comment.mode == 5
    }

    private val ink = DanmakuInk()
    private var player: Player? = null
    private var comments: List<DanmakuComment> = emptyList()
    // 上次 submit 的原始列表引用：sanitize 后存的是新列表，
    // 拿 comments 与入参比引用永远不等，AndroidView update
    // 每随父级重组跑一次就把最多 2 万条弹幕在主线程重映射+重排序。
    private var submittedSource: List<DanmakuComment>? = null
    private val active = ArrayList<Flight>()
    private val laneFlights = arrayOfNulls<DanmakuTrackAllocator.Flight>(16)
    private val laneFlightList = laneFlights.asList()
    private var index = 0
    private var lastTime = -1L
    private var options = PlaybackDisplayOptions()
    private var visible = false
    // 操作控件显隐不影响弹幕：控件盖在弹幕上方，弹幕照常滚动，
    // 不因调控件隐藏/重建（DanmakuControlRules）。
    private val enabledHere: Boolean get() = visible && player != null && comments.isNotEmpty() &&
        options.showDanmaku &&
        (options.showScrolling || options.showTop || options.showBottom)

    private var scheduled = false
    private val drawTick = Runnable {
        scheduled = false
        if (enabledHere) invalidate()
    }
    private fun cancelTick() {
        if (scheduled) removeCallbacks(drawTick)
        scheduled = false
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (player !== this@DanmakuView.player || !enabledHere) return
            // 拖进度/切倍速/暂停播放都不重建弹幕：只重绘一帧，
            // 大幅跳变由 onDraw 按新位置内存重定位索引（不重拉数据）；
            // 换集由 submit(新弹幕) 重排，不靠媒体切换事件清屏。
            if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
                events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                cancelTick()
                invalidate()
            }
        }
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun bind(value: Player) {
        if (player === value) return
        if (isAttachedToWindow) player?.removeListener(listener)
        player = value
        if (isAttachedToWindow) value.addListener(listener)
        restart()
    }

    fun unbind() {
        if (isAttachedToWindow) player?.removeListener(listener)
        player = null
        comments = emptyList()
        submittedSource = null
        restart()
    }

    fun submit(value: List<DanmakuComment>) {
        if (submittedSource === value) return
        submittedSource = value
        // D-D25：负时间钳 0 并排序，reset() 的二分查找依赖时间有序，
        // 乱序源会让弹幕整段错位/丢失。
        comments = DanmakuDetailRules.sanitizeTimeline(
            value.map { DanmakuDetailRules.Item(it.timeMs, it.text, it.mode, it.color) },
        ).map { DanmakuComment(it.timeMs, it.text, it.colorArgb, it.mode) }
        restart()
    }

    /**
     * [controls] 为旧调用兼容参数：控件显隐不影响弹幕，直接忽略，
     * 调控件不隐藏、不重建、不重拉弹幕。
     */
    fun configure(value: PlaybackDisplayOptions, controls: Boolean = false) {
        val prev = options
        when (DanmakuControlRules.configureAction(prev, value)) {
            DanmakuControlRules.ConfigureAction.IGNORE -> return
            DanmakuControlRules.ConfigureAction.RESTART -> {
                options = value
                restart()
            }
            DanmakuControlRules.ConfigureAction.APPLY_IN_PLACE -> {
                options = value
                if (!enabledHere) return
                // 类型开关关掉的在飞弹幕立即撤下，其余原地保留；
                // 速度/透明度/区域/密度在 onDraw 实时读取，不重排。
                active.removeAll { !DanmakuControlRules.flightVisible(it.comment.mode, value) }
                if (prev.danmakuColorMode != value.danmakuColorMode ||
                    prev.danmakuGradientStart != value.danmakuGradientStart ||
                    prev.danmakuGradientEnd != value.danmakuGradientEnd) {
                    active.forEach { it.shader = ink.gradient(it.width, value) }
                }
                invalidate()
            }
        }
    }

    fun showComments(value: Boolean) { configure(options.copy(showDanmaku = value)) }

    private fun restart() {
        cancelTick()
        val clearFrame = active.isNotEmpty()
        active.clear()
        lastTime = -1L
        if (clearFrame || enabledHere) invalidate()
    }

    private fun reset(time: Long) {
        active.clear()
        laneFlights.fill(null)
        var low = 0
        var high = comments.size
        val from = (time - 500).coerceAtLeast(0)
        while (low < high) {
            val middle = (low + high) ushr 1
            if (comments[middle].timeMs < from) low = middle + 1 else high = middle
        }
        index = low
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!enabledHere || width <= 0 || height <= 0) return
        val playback = player ?: return
        val now = playback.currentPosition
        if (DanmakuControlRules.shouldRelocate(lastTime, now)) reset(now)
        lastTime = now
        val lifespan = (8000 / options.danmakuSpeed).toLong().coerceAtLeast(1L)
        val px = options.danmakuTextSp * resources.displayMetrics.scaledDensity
        ink.size(px, options.danmakuStroke)
        val lineHeight = px * 1.4f
        val areaHeight = height * options.danmakuArea
        val lanes = (areaHeight / lineHeight).toInt().coerceIn(1, laneFlights.size)
        for (i in active.lastIndex downTo 0) {
            val f = active[i]
            if (now - f.start >= (if (f.fixed) 3500L else lifespan)) active.removeAt(i)
        }
        while (index < comments.size && comments[index].timeMs <= now) {
            val comment = comments[index++]
            if (now - comment.timeMs > 900 || active.size >= options.danmakuDensity) continue
            val allowed = when (comment.mode) {
                4 -> options.showBottom
                5 -> options.showTop
                else -> options.showScrolling
            }
            if (!allowed || options.filterDuplicates && active.indices.any { active[it].comment.text == comment.text }) continue
            val w = ink.measure(comment.text)
            // 轨道防追尾：长弹幕更快，只等尾巴进屏会追尾重叠（DanmakuTrackAllocator）。
            val lane = DanmakuTrackAllocator.chooseLane(
                laneFlightList, now, w, width.toFloat(), lifespan,
                fixed = comment.mode == 4 || comment.mode == 5,
                laneCount = lanes,
            )
            if (lane < 0) continue
            val flight = Flight(comment, lane, now, w, ink.gradient(w, options))
            active.add(flight)
            laneFlights[lane] = DanmakuTrackAllocator.Flight(now, w, flight.fixed)
        }

        var next = comments.getOrNull(index)?.timeMs ?: Long.MAX_VALUE
        var moving = false
        val save = canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), areaHeight)
        for (i in active.indices) {
            val f = active[i]
            val x = if (f.fixed) {
                next = minOf(next, f.start + 3500)
                (width - f.width) / 2
            } else {
                moving = true
                width - (width + f.width) * (now - f.start).toFloat() / lifespan
            }
            val y = if (f.comment.mode == 4) areaHeight - lineHeight * f.lane - 5
                else lineHeight * (f.lane + 1)
            ink.draw(canvas, f.comment.text, x, y, f.comment.color, f.shader, options)
        }
        canvas.restoreToCount(save)

        // Parent draws may occur before our callback. Never build a second chain.
        if (scheduled || !playback.isPlaying) return
        if (moving) {
            scheduled = true
            postOnAnimation(drawTick)
        } else if (next != Long.MAX_VALUE) {
            val wait = ((next - now) / playback.playbackParameters.speed).toLong()
            scheduled = postDelayed(drawTick, wait.coerceIn(1L, Int.MAX_VALUE.toLong()))
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Keep the same timeline on layout changes; stale lane slots settle naturally.
        laneFlights.fill(null)
        if (enabledHere) invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (visible == isVisible) return
        visible = isVisible
        restart()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        player?.addListener(listener)
        visible = isShown && windowVisibility == VISIBLE
        restart()
    }

    override fun onDetachedFromWindow() {
        player?.removeListener(listener)
        visible = false
        restart()
        super.onDetachedFromWindow()
    }
}
