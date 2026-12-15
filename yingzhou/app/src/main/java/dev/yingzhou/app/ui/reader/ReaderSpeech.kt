package dev.yingzhou.app.ui.reader

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.SpeechSegments
import dev.yingzhou.app.reader.SpeechUtterances
import java.util.Locale

/** Per-reader controller backed by the Android system TTS engine. */
internal class ReaderSpeechController(context: Context) {
    var ready by mutableStateOf(false); private set
    var initializing by mutableStateOf(true); private set
    var failureMessage by mutableStateOf(""); private set
    var playing by mutableStateOf(false); private set
    var position by mutableIntStateOf(0); private set
    private val main = Handler(Looper.getMainLooper())
    private val utterances = SpeechUtterances()
    private var chapterKey = ""; private var text = ""
    private var engine: TextToSpeech? = null
    private var pendingInit = false
    private var closed = false
    init {
        try {
            engine = TextToSpeech(context.applicationContext) { result ->
                // Some engines report init off-main or after the reader has already been disposed.
                main.post { if (!closed) finishInitialization(result) }
            }
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) { main.post { if (utterances.match(utteranceId) != null) playing = true } }
                override fun onDone(utteranceId: String?) { main.post { onUtteranceDone(utteranceId) } }
                @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { main.post { onUtteranceError(utteranceId) } }
                override fun onError(utteranceId: String?, errorCode: Int) { main.post { onUtteranceError(utteranceId) } }
                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    main.post { utterances.range(utteranceId, start)?.let { position = it } }
                }
            })
            if (engine == null) finishInitialization(TextToSpeech.ERROR)
        } catch (_: Exception) {
            initializing = false
            ready = false
            failureMessage = "系统语音引擎无法启动，请检查设备的文字转语音设置。"
        }
    }
    private fun finishInitialization(result: Int) {
        initializing = false
        if (result != TextToSpeech.SUCCESS) {
            ready = false
            failureMessage = "系统语音引擎初始化失败，请检查设备的文字转语音设置。"
            pendingInit = false
            return
        }
        val candidates = listOf(Locale.getDefault(), Locale.SIMPLIFIED_CHINESE).distinct()
        val supported = candidates.firstOrNull { candidate ->
            val available = (engine?.isLanguageAvailable(candidate) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            available && (engine?.setLanguage(candidate) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
        }
        if (supported == null) {
            ready = false
            failureMessage = "系统语音引擎缺少可用语音数据，请在系统文字转语音设置中安装中文语音。"
            pendingInit = false
            return
        }
        ready = true
        failureMessage = ""
        if (pendingInit) { pendingInit = false; play() }
    }
    private fun onUtteranceError(id: String?) {
        if (utterances.complete(id) != null) playing = false
    }
    private fun onUtteranceDone(id: String?) {
        val ticket = utterances.complete(id) ?: return
        position = ticket.end
        val next = SpeechSegments.next(text, ticket.end)
        if (next == null) playing = false else speak(next.start)
    }
    fun bind(key: String, value: String) {
        if (chapterKey == key && text == value) return
        stop(); chapterKey = key; text = value; position = 0
    }
    fun playFrom(offset: Int) {
        position = offset.coerceIn(0, text.length)
        if (!ready) { pendingInit = initializing; return }
        play()
    }
    fun toggle(offset: Int) { if (playing) pause() else if (!ready || position == 0 && offset > 0) playFrom(offset) else play() }
    fun seek(offset: Int) { utterances.invalidate(); engine?.stop(); playing = false; pendingInit = false; position = offset.coerceIn(0, text.length) }
    fun pause() { utterances.invalidate(); pendingInit = false; engine?.stop(); playing = false }
    fun stop() { utterances.invalidate(); pendingInit = false; engine?.stop(); playing = false; position = 0 }
    private fun play() {
        if (closed || !ready || text.isBlank()) return
        val chunk = SpeechSegments.next(text, position) ?: run { playing = false; return }
        speak(chunk.start)
    }
    private fun speak(offset: Int) {
        val chunk = SpeechSegments.next(text, offset) ?: run { playing = false; return }
        position = chunk.start
        val ticket = utterances.issue(chunk.start, chunk.end)
        val result = engine?.speak(chunk.text, TextToSpeech.QUEUE_FLUSH, Bundle(), ticket.id)
        if (result == TextToSpeech.ERROR) {
            utterances.invalidate()
            playing = false
        } else playing = true
    }
    fun close() { closed = true; stop(); engine?.shutdown(); engine = null; ready = false }
}

private object ReaderSpeechRegistry { var current by mutableStateOf<ReaderSpeechController?>(null) }

@Composable
internal fun ReaderSpeechOwner(chapterKey: String, text: String) {
    val context = LocalContext.current
    val controller = remember(context) { ReaderSpeechController(context) }
    DisposableEffect(controller) {
        ReaderSpeechRegistry.current = controller
        onDispose {
            if (ReaderSpeechRegistry.current === controller) ReaderSpeechRegistry.current = null
            controller.close()
        }
    }
    SideEffect { controller.bind(chapterKey, text) }
}

@Composable
internal fun ReaderListenTool(text: String, offset: Int, chapterKey: String, onOffset: (Int) -> Unit) {
    val controller = ReaderSpeechRegistry.current
    var show by remember { mutableStateOf(false) }
    val playing = controller?.playing == true
    val position = controller?.position ?: offset
    val ready = controller?.ready == true
    val initializing = controller?.initializing == true
    val failure = controller?.failureMessage.orEmpty()
    IconButton(onClick = { show = true }, enabled = text.isNotBlank()) {
        Icon(dev.yingzhou.app.ui.appGlyph("speaker"), "听书")
    }
    if (show) AlertDialog(onDismissRequest = { show = false }, title = { Text("系统听书") }, text = {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(when {
                failure.isNotEmpty() -> failure
                initializing -> "正在连接系统语音引擎…"
                !ready -> "系统语音暂不可用，请检查文字转语音设置。"
                playing -> "正在朗读 · ${position.coerceAtMost(text.length)} / ${text.length}"
                else -> "从当前阅读位置开始朗读"
            })
            Slider(value = position.coerceIn(0, text.length).toFloat(), onValueChange = { controller?.seek(it.toInt()); onOffset(it.toInt()) }, valueRange = 0f..text.length.coerceAtLeast(1).toFloat())
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = {
                    val start = if (position == 0 && offset > 0) offset else position
                    controller?.toggle(start)
                    if (!playing) onOffset(start)
                }) { Icon(if (playing) dev.yingzhou.app.ui.appGlyph("pause") else dev.yingzhou.app.ui.appGlyph("play"), null); Text(if (playing) "暂停" else "朗读") }
                OutlinedButton(onClick = { controller?.stop(); onOffset(0) }) { Icon(dev.yingzhou.app.ui.appGlyph("stop"), null); Text("停止") }
            }
            Text("语音由系统已安装的 TTS 引擎提供。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { show = false }) { Text("关闭") } }, shape = RoundedCornerShape(22.dp))
}
