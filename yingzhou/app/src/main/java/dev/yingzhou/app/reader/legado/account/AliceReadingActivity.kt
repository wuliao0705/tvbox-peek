package dev.yingzhou.app.reader.legado.account

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.webkit.*
import android.widget.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import org.json.JSONTokener

/** No rule scripts or native JavaScript interfaces are installed in this profile. */
class AliceReadingActivity : Activity() {
    companion object {
        const val ID = "request"
        const val NUMBER = "number"
        const val TEXT = "prose"
        const val STATE = "state"
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
        internal fun intent(context: Context, request: AliceSite.Open? = null, check: Boolean = false) =
            Intent(context, AliceReadingActivity::class.java).apply {
                putExtra(ID, request?.id.orEmpty()); putExtra(NUMBER, request?.chapter.orEmpty())
                putExtra("check",check); putExtra("clear", request?.clear == true)
            }
    }
    private var view: WebView? = null
    private lateinit var status: TextView
    private lateinit var done: Button
    private var chapter = ""
    private var target = ""
    private var generation = 0L
    private var failed = false
    private var checking = false
    private var checkMode = true
    private fun result() = Intent().putExtra(ID,intent.getStringExtra(ID)).putExtra(NUMBER,chapter)
        .putExtra("page_url", view?.url.orEmpty())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT >= 28 && !AliceSite.prepared) {
            Toast.makeText(this,"爱丽丝专属网页会话尚未初始化",Toast.LENGTH_LONG).show(); finish(); return
        }
        chapter = intent.getStringExtra(NUMBER).orEmpty()
        checkMode = chapter.isEmpty() || intent.getBooleanExtra("check", false)
        setResult(RESULT_CANCELED,result())
        if (!AliceSite.prepared || !AliceSite.isProcess(application)) {
            Toast.makeText(this,"独立阅读窗口暂不可用",Toast.LENGTH_LONG).show(); finish(); return
        }
        target = if (checkMode) AliceSite.HOME + "/" else AliceSite.url(chapter) ?: run { finish(); return }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { v, bars ->
                v.setPadding(bars.systemWindowInsetLeft, bars.systemWindowInsetTop, bars.systemWindowInsetRight, bars.systemWindowInsetBottom); bars
            }
        }
        val buttons = LinearLayout(this)
        fun button(name: String, action: () -> Unit): Button = Button(this).apply {
            text=name; setOnClickListener { action() }; buttons.addView(this,LinearLayout.LayoutParams(0,WRAP_CONTENT,1f))
        }
        button("关闭") { finish() }
        button("登录") { view?.loadUrl(AliceSite.LOGIN) }
        button(if (checkMode) "首页" else "回本章") { view?.loadUrl(target) }
        done = button(if (checkMode) "完成" else "用映舟阅读") { inspect() }
        done.isEnabled=false
        status = TextView(this).apply { text="正在载入爱丽丝书屋…"; setPadding(24,10,24,14) }
        panel.addView(buttons); panel.addView(status); setContentView(panel)
        val web = WebView(this); view=web
        web.settings.apply {
            javaScriptEnabled=true; domStorageEnabled=true
            allowFileAccess=false; allowContentAccess=false
            mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically=false; setSupportMultipleWindows(false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false)
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(v:WebView,r:WebResourceRequest) =
                if (r.isForMainFrame) !AliceSite.isSite(r.url.toString()) else r.url.scheme!="https"
            @Deprecated("Pre-N") override fun shouldOverrideUrlLoading(v:WebView,url:String?) = !AliceSite.isSite(url)
            override fun onPageStarted(v:WebView,url:String?,icon:Bitmap?) {
                generation++; failed=false; checking=false; done.isEnabled=false
                if (!AliceSite.isSite(url)) { v.stopLoading(); failed=true;status.text="请返回爱丽丝站内页面" }
                else status.text="正在打开 alicesw6.homes…"
            }
            override fun onReceivedError(v:WebView,r:WebResourceRequest,e:WebResourceError) { if(r.isForMainFrame) fail() }
            override fun onRenderProcessGone(v:WebView,d:RenderProcessGoneDetail):Boolean {
                // 不处理系统会杀整个进程；标记失败并销毁，关闭后可重新打开。
                generation++; failed=true; checking=false; done.isEnabled=false
                status.text="网页渲染进程已退出，请关闭后重新打开"
                if (view===v) view=null
                runCatching { (v.parent as? android.view.ViewGroup)?.removeView(v); v.destroy() }
                return true
            }
            override fun onReceivedHttpError(v:WebView,r:WebResourceRequest,e:WebResourceResponse) { if(r.isForMainFrame) fail() }
            private fun fail(){failed=true;done.isEnabled=false;status.text="页面加载失败，可重新打开或关闭"}
            override fun onPageFinished(v:WebView,url:String?) {
                if(failed || !AliceSite.isSite(v.url) || !AliceSite.isSite(url))return
                done.isEnabled=true
                status.text=if(checkMode)"alicesw6.homes · 登录后回到首页，确认头像后点完成"
                    else "alicesw6.homes · 可直接阅读，登录后点回本章，再点用映舟阅读"
            }
        }
        panel.addView(web,LinearLayout.LayoutParams(MATCH_PARENT,0,1f))
        // Clear mode (AliceSite.clearSiteSession): wipe this profile's own cookies and
        // web storage before loading, so the check that follows reports guest. Only
        // this process can do it safely; the main process must not delete these files.
        if (intent.getBooleanExtra("clear", false)) {
            runCatching { CookieManager.getInstance().removeAllCookies(null) }
            runCatching { WebStorage.getInstance().deleteAllData() }
            status.text="已清除爱丽丝站内登录，确认游客状态后点完成"
        }
        web.loadUrl(if (checkMode) AliceSite.LOGIN else target)
    }

    private fun inspect() {
        val web = view ?: return
        if (failed || checking || !AliceSite.isSite(web.url)) return
        val reading = !checkMode
        if (reading && !AliceSite.matches(web.url, chapter)) {
            status.text="当前页面已变更，请先点回本章"
            return
        }
        // Only the rendered article of the requested route is eligible. Login UI, dialogs,
        // APIs and page storage are never read or returned to the rule engine.
        val js = if (reading) """
          (function(){
            if(!['https://alicesw6.homes','https://www.alicesw.com'].includes(location.origin)||location.pathname!=='/read/$chapter')return '';
            const article=document.querySelector('main article [class*="ChapterContent_content"],main article.page_article__yAHpU');
            if(!article||!article.getClientRects().length||article.closest('[hidden],[aria-hidden="true"]'))return '';
            const style=getComputedStyle(article);
            if(style.visibility!=='visible'||style.opacity==='0'||style.filter!=='none'||document.querySelector('[role="dialog"][aria-modal="true"]'))return '';
            const prose=article.innerText.trim();
            return prose.length<=${AliceSite.MAX_CHARS}?prose:'';
          })()
        """ else """
          (function(){
            if(location.origin!=='https://alicesw6.homes'&&location.origin!=='https://www.alicesw.com')return 'unknown';
            const access=localStorage.getItem('access_token')||'';
            return JSON.stringify({state:access.length>10?'member':'guest',access,refresh:localStorage.getItem('refresh_token')||''});
          })()
        """
        val id=++generation
        checking=true; done.isEnabled=false
        fun restore() { checking=false; done.isEnabled=!failed }
        web.postDelayed({ if(id==generation && checking && !isFinishing) {
            generation++; restore(); status.text="页面未响应，请重新打开后重试"
        } },5000)
        web.evaluateJavascript(js) { raw ->
            if(id!=generation || isFinishing || isDestroyed || !checking)return@evaluateJavascript
            restore()
            if(failed || !AliceSite.isSite(web.url))return@evaluateJavascript
            val value=runCatching { JSONTokener(raw.orEmpty()).nextValue() as? String }.getOrNull().orEmpty()
            if (reading) {
                if(!AliceSite.matches(web.url,chapter) || AliceSite.body(value)==null){
                    status.text="本章正文尚未显示。请确认登录和阅读权限，或留在官网阅读。"
                    return@evaluateJavascript
                }
                setResult(RESULT_OK,result().putExtra(TEXT,value))
            } else {
                val account = runCatching { JSONTokener(value).nextValue() as? org.json.JSONObject }.getOrNull()
                val marker = account?.optString("state")?.takeIf { it in setOf("member", "guest") } ?: "unknown"
                setResult(RESULT_OK,result().putExtra(STATE,marker)
                    .putExtra(ACCESS,account?.optString("access").orEmpty())
                    .putExtra(REFRESH,account?.optString("refresh").orEmpty()))
            }
            finish()
        }
    }
    override fun onPause(){
        super.onPause()
        if(view!=null) runCatching { CookieManager.getInstance().flush() }
    }
    override fun onDestroy(){
        generation++
        view?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.stopLoading(); it.destroy() }
        view=null
        super.onDestroy()
    }
}
