package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.mozilla.javascript.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.Charset;
import java.net.URLEncoder;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** One fresh safe Rhino scope per call. Only explicit JSON functions cross the sandbox boundary. */
public final class LegadoRuntime {
    private final String sourceId;
    private final JSONObject definition;
    private final RuntimeState state;
    private final RuntimeHttp.Transport transport;
    public LegadoRuntime(String id,String json,RuntimeState state,RuntimeHttp.Transport transport) throws JSONException {
        this.sourceId=id;this.definition=new JSONObject(json);this.state=state;this.transport=transport;
    }
    // Null (default) keeps the old fail-fast UiRequired behaviour for batch
    // checks and headless runs; interactive calls install a handler so
    // startBrowserAwait/webView/getVerificationCode block and resume.
    private volatile UiAwaitHandler uiAwait;
    public void setUiAwaitHandler(UiAwaitHandler handler) { this.uiAwait=handler; }
    private static String loginCheckScript(JSONObject source) {
        Object value=source.opt("loginCheckJs");
        return value instanceof String ? ((String)value).trim() : "";
    }
    public static boolean needsJavascript(String json) {
        try { JSONObject d=new JSONObject(json);return !loginCheckScript(d).isEmpty()||!d.optString("jsLib").isEmpty()||json.contains("@js:")||json.contains("<js>")||json.contains("{{"); }
        catch(Exception e){return true;}
    }
    public JSONObject call(String op,String id,int page,Map<String,String> filters,String keyword,String bookId,String nextToken) throws Exception {
        String stage="home".equals(op) ? "menu" : ("category".equals(op) || "search".equals(op)) ? "list" : null;
        return run(stage, "content".equals(op), s -> {
            s.set("key",keyword);s.set("page",page);s.book(bookId.isEmpty()?id:bookId,"","");
            switch(op) {case "home":return s.home();case "loginUi":return s.loginUi();case "search":case "category":return s.listing(op,id,page,filters,keyword);case "detail":return s.detail(id.isEmpty()?bookId:id,false);case "detailInfo":return s.detail(id.isEmpty()?bookId:id,true);case "toc":return s.detail(id.isEmpty()?bookId:id,false);case "content":return s.content(id,bookId,nextToken);default:throw new IllegalArgumentException("不支持该阅读操作");}
        });
    }
    public JSONObject explore(String action,Map<String,String> selection) throws Exception {
        return run("menu", s -> {
            boolean dispatch = !action.trim().isEmpty();
            if (dispatch) s.assertAction(action);
            s.info(selection);
            if (dispatch) s.evalAction(action);
            s.readInfo();
            return s.withEvents(s.home());
        });
    }
    public JSONObject action(String script,Map<String,?> context) throws Exception {
        return run(null,s -> {s.loginScript();for(Map.Entry<String,?> e:context.entrySet())if(e.getKey().matches("[A-Za-z_][A-Za-z0-9_]{0,63}")&&!Arrays.asList("java","source","cookie","cache","Packages","globalThis","Object","Function","eval","constructor","prototype","__proto__").contains(e.getKey())){if(e.getKey().equals("book")&&e.getValue() instanceof Map){Map<?,?> bm=(Map<?,?>)e.getValue();s.book(String.valueOf(bm.get("bookUrl")==null?"":bm.get("bookUrl")),String.valueOf(bm.get("name")==null?"":bm.get("name")),String.valueOf(bm.get("author")==null?"":bm.get("author")));}else s.set(e.getKey(),e.getValue());if(e.getKey().equals("baseUrl"))s.currentUrl=s.actionBase(String.valueOf(e.getValue()));if(e.getKey().equals("result"))s.current=s.mutableMap(e.getValue());}Object value=s.evalAction(script);s.check();if(s.selectionDirty)s.saveSelection();return s.withEvents(new JSONObject().put("value",value==null?JSONObject.NULL:value));});
    }
    /** Stage/code plus sanitized diagnostic: exception class, message and first stack
     *  frame, with URLs and long tokens redacted and length capped. */
    public static final class Failure extends IllegalArgumentException {
        public final String stage,code;
        Failure(String stage,String code){this(stage,code,null);}
        Failure(String stage,String code,Throwable cause){super("["+stage+"/"+code+"] "+(code.equals("check_failed")?"书源登录状态检查失败，请检查书源规则或登录设置":code.equals("login_required")?(stage.equals("login")?"请在当前书源的登录设置中手动登录后重试":"此分类需要登录，请在当前书源的登录设置中完成账号登录"):code.equals("device_identity")?"书源设备身份初始化失败，请检查网络后重试":code.equals("device_cooldown")?"书源设备初始化刚失败，约10分钟后点重试":code.equals("cache_mismatch")?"书单缓存已失效，点刷新书单与菜单后重试":stage.equals("network")?"书源网络请求失败":stage.equals("library")?"书源脚本初始化失败":stage.equals("menu")?"发现菜单生成失败":code.equals("upstream")?"书源上游返回异常，请稍后重试或切换分类":"书源列表规则执行失败")+(cause==null?"":"\n诊断："+diagnostic(cause)));this.stage=stage;this.code=code;}
        static String diagnostic(Throwable e){
            Throwable root=e;while(root.getCause()!=null&&root.getCause()!=root)root=root.getCause();
            String msg=e instanceof RhinoException?((RhinoException)e).details():String.valueOf(e.getMessage());
            if(root!=e)msg+=" <- "+root.getClass().getSimpleName()+": "+root.getMessage();
            msg=msg.replaceAll("https?://\\S+","[url]").replaceAll("[A-Za-z0-9_\\-]{32,}","[token]").replaceAll("\\s+"," ").trim();
            if(msg.length()>240)msg=msg.substring(0,240)+"…";
            String frame="";
            StackTraceElement[] trace=(root!=e?root:e).getStackTrace();
            if(trace.length>0)frame=" @ "+trace[0].getClassName()+"."+trace[0].getMethodName()+":"+trace[0].getLineNumber();
            String script=e instanceof RhinoException&&((RhinoException)e).sourceName()!=null
                ?" ("+((RhinoException)e).sourceName()+":"+((RhinoException)e).lineNumber()+")":"";
            return e.getClass().getName()+": "+msg+script+frame;
        }
    }
    private interface Work { JSONObject run(Session session) throws Exception; }
    // Compiled jsLib cache: large source libraries (400KB+) recompile on every call otherwise.
    private static final Map<String,Script> LIBRARY_CACHE=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String,Object> MEMORY_CACHE=new java.util.concurrent.ConcurrentHashMap<>();
    // Detail-page covers for listings that carry none (process lifetime).
    private static final Map<String,String[]> COVER_CACHE=new java.util.concurrent.ConcurrentHashMap<>();
    // Per-source @js: header result cache: {headerText, expiryMillis}.
    private static final Map<String,String[]> HEADER_CACHE=new java.util.concurrent.ConcurrentHashMap<>();
    private Script compiledLibrary(String lib) throws Exception {
        String key=lib.length()+":"+digest(lib,"SHA-256");
        Script cached=LIBRARY_CACHE.get(key);if(cached!=null)return cached;
        Context cx=Context.getCurrentContext();Script script=cx.compileString(lib,"source-library",1,null);
        if(LIBRARY_CACHE.size()>24)LIBRARY_CACHE.clear();
        LIBRARY_CACHE.put(key,script);return script;
    }
    // concurrentRate 节流器按源跨调用保留（限流窗口不随单次调用重置）。
    private static final Map<String,ConcurrentRate> RATE_GATES=new java.util.concurrent.ConcurrentHashMap<>();
    private static final class SourceGate {final java.util.concurrent.locks.ReentrantLock lock=new java.util.concurrent.locks.ReentrantLock(true);int users;}
    private static final Map<String,SourceGate> SOURCE_GATES=new HashMap<>();
    private JSONObject run(String stage,Work work) throws Exception {return run(stage,false,work);}
    private JSONObject run(String stage,boolean chapter,Work work) throws Exception {
        SourceGate gate;synchronized(SOURCE_GATES){gate=SOURCE_GATES.get(sourceId);if(gate==null){gate=new SourceGate();SOURCE_GATES.put(sourceId,gate);}gate.users++;}
        boolean locked=false;try{gate.lock.lockInterruptibly();locked=true;if(Thread.currentThread().isInterrupted())throw new InterruptedException();return runLocked(stage,chapter,work,gate);}finally{if(locked)gate.lock.unlock();synchronized(SOURCE_GATES){if(--gate.users==0)SOURCE_GATES.remove(sourceId);}}
    }
    private JSONObject runLocked(String stage,boolean chapter,Work work,SourceGate gate) throws Exception {
        BudgetFactory factory=new BudgetFactory(new RuleClock(System.nanoTime(),chapter)); Context cx=factory.enterContext();
        try {
            Session s=new Session(cx,stage,factory.clock,gate);
            s.check();
            JSONObject value=work.run(s);
            s.check();
            return value;
        } catch (Failure | InterruptedException | java.util.concurrent.CancellationException e) {
            throw e;
        } catch (Limit e) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (stage!=null) throw new Failure(stage,"budget");
            if(chapter && factory.clock.wallExpired(System.nanoTime()))throw new IllegalArgumentException("本章加载超时，请检查网络后重试");
            throw new IllegalArgumentException("书源脚本超过执行预算");
        } catch (Exception e) {
            if (stage!=null) throw new Failure(stage, e instanceof RhinoException ? scriptFailureCode((RhinoException)e) :
                    e instanceof JSONException ? "format" : e instanceof UiRequired ? "interaction" : "rule", e);
            if (e instanceof RhinoException) throw new IllegalArgumentException(Session.scriptError((RhinoException)e));
            throw e;
        } finally { Context.exit(); }
    }
    // Only these exact, already-known gate messages are classified; no raw script or response reaches the UI.
    static String scriptFailureCode(RhinoException error) {
        if (error instanceof JavaScriptException) {
            String value=error.details();
            if (value.startsWith("Error: ")) value=value.substring(7);
            if (value.equals("请先到书源登录设置，用自己的番茄账号完成官方登录")) return "login_required";
            if (value.equals("官方设备注册未返回有效身份，已停止")) return "device_identity";
            if (value.equals("官方设备注册返回空响应，已停止")) return "device_identity";
            if (value.equals("设备初始化刚尝试过，请10分钟后手动再试")) return "device_cooldown";
            if (value.equals("本地书单格式异常，请刷新菜单")||value.equals("书单缓存不匹配，请刷新发现")) return "cache_mismatch";
            // Known gates above match exactly only: a similar untrusted message with extra
            // data appended must not be treated as the known login/device gate.
            if (value.contains("非JSON")||value.contains("上游错误")||value.contains("结构不匹配")||value.contains("验证页")) return "upstream";
            if (value.startsWith("书源桥接操作失败")) return "bridge";
        }
        if (error instanceof EcmaError) return "js_"+((EcmaError)error).getName().replaceAll("[^A-Za-z]","");
        return "js";
    }
    private static final class Limit extends Error { }
    private static final class BudgetFactory extends ContextFactory {
        final RuleClock clock;
        BudgetFactory(RuleClock clock){this.clock=clock;}
        protected Context makeContext(){Context c=super.makeContext();c.setOptimizationLevel(-1);c.setLanguageVersion(Context.VERSION_ES6);c.setClassShutter(name -> false);c.setInstructionObserverThreshold(10000);c.setMaximumInterpreterStackDepth(1000);return c;}
        protected void observeInstructionCount(Context cx,int count){if(Thread.currentThread().isInterrupted()||clock.expired(System.nanoTime()))throw new Limit();}
    }
    private interface Handler { Object call(Object[] args) throws Exception; }
    private static final class UiRequired extends RuntimeException { }
    private final class Session {
        final Context cx; final ScriptableObject scope; RuleEvaluator rules;
        final JSONArray events=new JSONArray(); final Map<String,String> selection=new LinkedHashMap<>();
        final RuleClock clock; final SourceGate gate;
        int requests=0,received=0,coverJsResolved=0,imageDecodeCount=0;long imageDecodeChars=0;boolean refresh=false,click=false,selectionDirty=false,checkingLogin=false;JSONArray renderedMenu=null;
        Object current="";String base=definition.optString("bookSourceUrl"), currentUrl=base;
        // book.setType(n) from source rules (aggregate sources switch novel/video
        // per item); reset per listing row / detail, then drives contentType.
        String declaredBookMedia="";int declaredBookType=Integer.MIN_VALUE;
        final Set<String> stopUrls=new HashSet<>();
        final Map<String,String> scriptHeaders=new LinkedHashMap<>();String tocRefOverride="";
        ScriptableObject javaObject=null;String javaUrlOverride=null;
        // java.ruleUrl is the rule URL being executed; header @js: eval is
        // reentrancy-guarded and cached per source (guest-login recursion).
        String ruleUrlValue="";boolean headerEvaluating=false;
        String lastBookTypeValue=null;
        final String phase;
        String readState(String key) {
            try {return state.get(sourceId,key);}
            catch (java.util.concurrent.CancellationException e) {throw e;}
            catch (Exception e) {throw new Failure(phase,"storage_read");}
        }
        void writeState(String key,String value) {
            try {state.put(sourceId,key,value);}
            catch (java.util.concurrent.CancellationException e) {throw e;}
            catch (Exception e) {throw new Failure(phase,"storage_write");}
        }
        Session(Context cx,String stage,RuleClock clock,SourceGate gate) throws Exception { this.gate=gate;
            this.clock=clock;
            phase=stage==null?"library":stage;
            this.cx=cx;scope=cx.initSafeStandardObjects();
            for(String key:Arrays.asList("Packages","java","javax","org","com","edu","net","JavaAdapter","JavaImporter","getClass"))ScriptableObject.deleteProperty(scope,key);
            // {{@@css@attr}} templates evaluate as rules, not JS (Archive makeUpRule).
            rules=new RuleEvaluator((code,input)->{String trimmed=code.trim();
                if(trimmed.startsWith("@@")||trimmed.regionMatches(true,0,"@css:",0,5)||trimmed.startsWith("$"))
                    return rules.string(input,trimmed);
                try{return eval(code,input);}catch(RuntimeException e){throw e;}catch(Exception e){throw new IllegalArgumentException("JS 规则执行失败");}});
            // @put/@get rule variables share java.put/getVariable's state
            // namespace and survive across stages (search -> detail -> toc).
            rules.setVariableStore(new java.util.AbstractMap<String,String>(){
                public String get(Object key){try{return state.get(sourceId,"rule."+key);}catch(Exception e){return "";}}
                public String put(String key,String value){try{state.put(sourceId,"rule."+key,value==null?"":value);}catch(Exception ignored){}return value;}
                public java.util.Set<Map.Entry<String,String>> entrySet(){return Collections.emptySet();}
            });
            set("baseUrl",base);set("sourceUrl",base);set("result","");set("src","");set("key","");set("page",1);book("","","");set("chapter",new JSONObject());
            sourceBridge();javaBridge();cacheBridge();cookieBridge();loadSelection(Collections.emptyMap());new SafeCompat(cx,scope).install();
            function(scope,"refreshExplore",a->{refresh=true;return null;});
            String lib=definition.optString("jsLib");if(lib.length()>1024*1024)throw new IllegalArgumentException("JS 库过大");if(!lib.trim().isEmpty()) {
                try {
                    // Archive jsLib may be a JSON map {name: url} of external libraries:
                    // fetch each (cached per process) and exec in declaration order.
                    String trimmed=lib.trim();boolean external=false;
                    if(trimmed.startsWith("{")){try{JSONObject libs=new JSONObject(trimmed);external=libs.length()>0;
                        for(Iterator<String> i=libs.keys();i.hasNext()&&external;){Object v=libs.opt(i.next());if(!(v instanceof String)||!((String)v).startsWith("http"))external=false;}
                        if(external)for(Iterator<String> i=libs.keys();i.hasNext();){String url=libs.optString(i.next());
                            Object cached=MEMORY_CACHE.get("jslib:"+url);String code=cached instanceof String?(String)cached:null;
                            if(code==null){code=request(url,"","",null).body;if(code==null||code.length()>1024*1024)throw new Failure("library","jslib_fetch");MEMORY_CACHE.put("jslib:"+url,code);}
                            compiledLibrary(code).exec(cx,scope);}
                    }catch(JSONException ignored){external=false;}}
                    if(!external)compiledLibrary(lib).exec(cx,scope);
                }
                catch (Failure e) { throw e; }
                catch (RhinoException e) { throw new Failure("library","js",e); }
                catch (Exception e) { throw new Failure("library","jslib",e); }
            }
        }
        void check(){if(Thread.currentThread().isInterrupted()||clock.expired(System.nanoTime()))throw new Limit();}
        /**
         * Block this Rhino call until the user finishes the verification /
         * browser page, then return its value to the same script invocation.
         * The per-source gate is released while waiting so the page's own
         * bridge calls (java.* from the local HTML panel) are not deadlocked
         * behind this call, and the budget clock pauses for human time.
         * No handler (batch/headless) keeps the old UiRequired fail-fast.
         */
        Object awaitUi(String type,String url,String title,String html,String webJs,String config) throws Exception {
            UiAwaitHandler handler=uiAwait;
            if(handler==null)throw new UiRequired();
            int holds=gate.lock.getHoldCount();
            clock.pauseForUi(System.nanoTime());
            for(int i=0;i<holds;i++)gate.lock.unlock();
            try {
                return handler.await(sourceId,type,url,title,html,webJs,config);
            } finally {
                // Re-acquire even on cancel/timeout so run()'s unlock pairs.
                // lockInterruptibly would strand the finally-unlock if the
                // thread was interrupted while waiting, so spin briefly on
                // tryLock and restore the interrupt flag afterwards.
                boolean interrupted=Thread.interrupted();
                for(int i=0;i<holds;i++){
                    while(!gate.lock.tryLock(100,java.util.concurrent.TimeUnit.MILLISECONDS)){
                        if(Thread.interrupted())interrupted=true;
                    }
                }
                clock.resumeFromUi(System.nanoTime());
                if(interrupted)Thread.currentThread().interrupt();
            }
        }
        /** concurrentRate 按源节流：等待计入本次预算，超预算诚实失败不无界排队。 */
        void throttle() throws Exception {
            Object raw=definition.opt("concurrentRate");
            String value=raw instanceof Number?String.valueOf(((Number)raw).longValue())
                :raw instanceof String?(String)raw:"";
            if(value.trim().isEmpty())return;
            ConcurrentRate gate=RATE_GATES.computeIfAbsent(sourceId+"\u0000"+value.trim(),
                k->ConcurrentRate.parse(value));
            if(gate==null)return;
            if(RATE_GATES.size()>512)RATE_GATES.clear();
            long wait=gate.reserve(System.currentTimeMillis());
            if(wait<=0)return;
            int remain=clock.remainingMillis(System.nanoTime());
            if(wait>remain)throw new IllegalArgumentException(
                "书源限流 concurrentRate 需等待约 "+(wait/1000+1)+" 秒，超过本次预算，请稍后重试");
            long deadline=System.nanoTime()+wait*1_000_000L;
            while(true){
                check();
                long left=(deadline-System.nanoTime())/1_000_000L;
                if(left<=0)return;
                Thread.sleep(Math.min(left,100L));
            }
        }
        void set(String key,Object value){ScriptableObject.putProperty(scope,key,js(value));}
        ScriptableObject object(){return (ScriptableObject)cx.newObject(scope);}
        void function(ScriptableObject target,String name,Handler handler){
            BaseFunction f=new BaseFunction(){public Object call(Context c,Scriptable sc,Scriptable self,Object[] args){check();try{return js(handler.call(args));}catch(Limit|UiRequired|Failure e){throw e;}catch(InterruptedException e){Thread.currentThread().interrupt();throw new Limit();}catch(Exception e){if(Thread.currentThread().isInterrupted()||e instanceof InterruptedException){Thread.currentThread().interrupt();throw new Limit();}throw Context.reportRuntimeError("书源桥接操作失败："+name+" <- "+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage()));}}};
            f.setParentScope(scope);f.setPrototype(ScriptableObject.getFunctionPrototype(scope));target.defineProperty(name,f,ScriptableObject.READONLY|ScriptableObject.PERMANENT);
        }
        Object js(Object value){
            if(value==null||value==JSONObject.NULL)return null;if(value instanceof Scriptable)return value;
            if(value instanceof JSONObject){ScriptableObject o=object();JSONObject v=(JSONObject)value;for(Iterator<String> i=v.keys();i.hasNext();){String k=i.next();ScriptableObject.putProperty(o,k,js(v.opt(k)));}return o;}
            if(value instanceof Map){ScriptableObject o=object();for(Map.Entry<?,?> e:((Map<?,?>)value).entrySet())ScriptableObject.putProperty(o,String.valueOf(e.getKey()),js(e.getValue()));return o;}
            if(value instanceof JSONArray){JSONArray a=(JSONArray)value;Object[] values=new Object[a.length()];for(int i=0;i<a.length();i++)values[i]=js(a.opt(i));return cx.newArray(scope,values);}
            if(value instanceof Collection){Object[] a=((Collection<?>)value).toArray();for(int i=0;i<a.length;i++)a[i]=js(a[i]);return cx.newArray(scope,a);}
            if(value instanceof Element)return ((Element)value).outerHtml();
            if(value instanceof String||value instanceof Number||value instanceof Boolean)return value;
            throw new IllegalArgumentException("不允许暴露 Java 对象");
        }
        Object plain(Object value) throws JSONException {return plain(value,new IdentityHashMap<>(),0);}
        Object plain(Object value,IdentityHashMap<Object,Boolean> seen,int depth) throws JSONException {
            if(depth>64)throw new IllegalArgumentException("脚本结果嵌套过深");
            if(value instanceof Scriptable&&seen.put(value,true)!=null)throw new IllegalArgumentException("脚本结果包含循环对象");
            if(value==null||value==Undefined.instance||value==Scriptable.NOT_FOUND)return null;
            if(value instanceof CharSequence){if(((CharSequence)value).length()>8*1024*1024)throw new IllegalArgumentException("脚本结果过大");return value.toString();}if(value instanceof Number||value instanceof Boolean)return value;
            if(value instanceof NativeArray){NativeArray a=(NativeArray)value;if(a.getLength()>20000)throw new IllegalArgumentException("脚本数组过大");JSONArray out=new JSONArray();for(int i=0;i<a.getLength();i++)out.put(plain(a.get(i,a),seen,depth+1));return out;}
            if(value instanceof Scriptable){Scriptable s=(Scriptable)value;JSONObject o=new JSONObject();for(Object id:s.getIds()){String k=String.valueOf(id);Object v=id instanceof Number?s.get(((Number)id).intValue(),s):s.get(k,s);if(!(v instanceof Function))o.put(k,plain(v,seen,depth+1));}return o;}
            throw new IllegalArgumentException("脚本返回了不支持的对象");
        }
        String actionBase(String value)throws Exception {
            return RuntimeHttp.splitSpec(RuntimeHttp.joinSpec(base,value))[0];
        }
        ScriptableObject mutableMap(Object value)throws Exception {
            ScriptableObject out=value instanceof ScriptableObject?(ScriptableObject)value:
                value instanceof String?(ScriptableObject)js(jsonObject((String)value)):(ScriptableObject)js(value);
            function(out,"get",a->{Object v=ScriptableObject.getProperty(out,arg(a,0));return v==Scriptable.NOT_FOUND?null:v;});
            function(out,"put",a->{String k=arg(a,0);Object old=ScriptableObject.getProperty(out,k);if(!Arrays.asList("get","put","containsKey","__proto__","constructor","prototype").contains(k))ScriptableObject.putProperty(out,k,a.length>1?a[1]:null);return old==Scriptable.NOT_FOUND?null:old;});
            function(out,"containsKey",a->ScriptableObject.hasProperty(out,arg(a,0)));return out;
        }
        String arg(Object[] a,int n){return n<a.length&&a[n]!=null&&a[n]!=Undefined.instance?Context.toString(a[n]):"";}
        String jsonArg(Object[] a,int n)throws JSONException{if(n>=a.length)return "";Object p=plain(a[n]);return p instanceof String?(String)p:RuleEvaluator.text(p);}
        JSONObject jsonObject(String s){try{return new JSONObject(s);}catch(Exception e){return new JSONObject();}}
        Object eval(String script,Object input) throws Exception {
            check();if(script.length()>1024*1024)throw new IllegalArgumentException("脚本过长");current=input;set("result",input);set("src",input);set("baseUrl",currentUrl);
            // AnalyzeUrl exposes java.url (URL being built, set by the URL
            // option js path) and java.ruleUrl; without them corpus scripts
            // read undefined and concatenate it into request URLs.
            if(javaObject!=null){ScriptableObject.putProperty(javaObject,"url",javaUrlOverride!=null?javaUrlOverride:currentUrl);ScriptableObject.putProperty(javaObject,"ruleUrl",ruleUrlValue);}
            String code=script.trim();if(code.startsWith("@js:"))code=code.substring(4);if(code.startsWith("<js>")&&code.endsWith("</js>"))code=code.substring(4,code.length()-5);
            Object result;
            try { result=cx.evaluateString(scope,code,"source-rule",1,null); }
            catch (RhinoException e) {
                // Legado @js scripts commonly use top-level return; wrap and retry.
                if (isInvalidReturn(e)) {
                    result=cx.evaluateString(scope,"(function(){"+code+"\n})()","source-rule",1,null);
                    check();syncBookType();return plain(result);
                }
                // Every rule shares one scope with jsLib, so a let/const name
                // already declared by the library or by an earlier field rule
                // (aggregate detail rules re-declare e.g. `const tab` per
                // field) throws "redeclaration of const tab" on the second
                // eval.
                if (!isRedeclaration(e)) throw e;
                // 不用块重试：Rhino 对块语句不保证回传 completion value，
                // {const tab='x';'书名'} 拿到 undefined 会让书名为空整行被丢
                // （ReaderFix0167Test 实证）。改 IIFE+eval 单跑：eval 的
                // let/const 只在 eval 作用域内，不与 jsLib/先前规则同名声明
                // 冲突，completion value 必回；顶层 return 的脚本 eval 会抛
                // invalid return，再落 IIFE 直跑（函数内 const 同样遮蔽全局）。
                try { result=cx.evaluateString(scope,
                    "(function(){return eval("+JSONObject.quote(code)+");})()",
                    "source-rule",1,null); }
                catch (RhinoException evaled) {
                    if (!isInvalidReturn(evaled)) throw evaled;
                    result=cx.evaluateString(scope,"(function(){"+code+"\n})()","source-rule",1,null);
                }
            }
            check();syncBookType();return plain(result);
        }
        Object evalAction(String script) throws Exception {click=true;try{return eval(script,current);}catch(UiRequired e){return null;}finally{click=false;renderedMenu=null;}}
        // Rhino localizes this message (en "redeclaration of const tab",
        // zh "重新声明常量 tab"); match the declaration wording, not one locale.
        // Rhino localizes "invalid return" (zh: 返回的值无效); match both.
        static boolean isInvalidReturn(RhinoException e){
            String msg=String.valueOf(e.getMessage())+" "+e.details();
            return msg.contains("invalid return")||msg.contains("返回的值无效");
        }
        static boolean isRedeclaration(RhinoException e){
            String msg=String.valueOf(e.getMessage())+" "+e.details();
            return msg.contains("redeclaration")||msg.contains("already been declared")
                ||msg.contains("重新声明")||msg.contains("重复声明");
        }
        // book.type=X assignment (not just book.setType(X)) must drive the item
        // media; read the property back after every eval and sync the declared
        // media when the script changed it.
        void syncBookType(){
            try{
                Object b=ScriptableObject.getProperty(scope,"book");
                if(!(b instanceof Scriptable))return;
                Object t=ScriptableObject.getProperty((Scriptable)b,"type");
                if(t==null||t==Undefined.instance||t==Scriptable.NOT_FOUND||t instanceof Function)return;
                String value=t instanceof Number?String.valueOf(((Number)t).intValue()):String.valueOf(t).trim();
                if(value.equals(lastBookTypeValue))return;
                String media=bookTypeMedia(value);
                if(media.isEmpty())return;
                declaredBookMedia=media;
                try{declaredBookType=Integer.parseInt(value);}catch(NumberFormatException ignored){declaredBookType=Integer.MIN_VALUE;}
                lastBookTypeValue=value;
            }catch(Exception ignored){}
        }
        void loginScript() throws Exception {String code=definition.optString("loginUrl").trim();if(!code.isEmpty()&&!code.matches("(?is)^https?://.*")){eval(code,"");}}
        JSONObject loginUi() throws Exception {loginScript();Object items=definition.opt("loginUi");if(items instanceof String){String s=((String)items).trim();items=s.isEmpty()?new JSONArray():s.startsWith("@js:")||s.startsWith("<js>")?eval(s,""):s;if(items instanceof String){String value=((String)items).trim();items=value.isEmpty()?new JSONArray():new JSONTokener(value).nextValue();}}return withEvents(new JSONObject().put("items",items==null?new JSONArray():items));}
        String cookieUrl(String value){return RuntimeHttp.join(base,value.matches("(?i)^[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:[/:].*)?$")&&!value.contains("://")?"https://"+value:value);}
        void loadSelection(Map<String,String> values){selection.clear();JSONObject saved=jsonObject(readState("runtime.exploreSelection"));for(Iterator<String> i=saved.keys();i.hasNext();){String k=i.next();selection.put(k,saved.optString(k));}info(values);}
        boolean infoMethod(String k){return Arrays.asList("get","put","save","saveNow","remove","clear","constructor","__proto__","prototype").contains(k);}
        void readInfo(){Object value=ScriptableObject.getProperty(scope,"infoMap");if(value instanceof Scriptable){Scriptable info=(Scriptable)value;for(Object id:info.getIds()){String k=String.valueOf(id);if(infoMethod(k))continue;Object v=info.get(k,info);if(v!=null&&v!=Undefined.instance&&v!=Scriptable.NOT_FOUND&&!(v instanceof Function))selection.put(k,Context.toString(v));}}}
        void saveSelection(){readInfo();writeState("runtime.exploreSelection",new JSONObject(selection).toString());}
        void info(Map<String,String> values){selection.putAll(values);ScriptableObject info=object();for(Map.Entry<String,String> e:selection.entrySet())if(!infoMethod(e.getKey()))ScriptableObject.putProperty(info,e.getKey(),e.getValue());function(info,"get",a->{if(a.length==0){syncInfo(info);return info;}String key=arg(a,0);syncInfo(info);return selection.getOrDefault(key,"");});function(info,"put",a->{syncInfo(info);String key=arg(a,0),value=arg(a,1),old=selection.put(key,value);selectionDirty=true;if(!infoMethod(key))ScriptableObject.putProperty(info,key,value);return old;});function(info,"save",a->{syncInfo(info);selectionDirty=true;saveSelection();return true;});function(info,"remove",a->{syncInfo(info);String key=arg(a,0);selection.remove(key);ScriptableObject.deleteProperty(info,key);selectionDirty=true;return null;});function(info,"clear",a->{selection.clear();selectionDirty=true;return null;});function(info,"saveNow",a->{syncInfo(info);selectionDirty=true;saveSelection();return true;});set("infoMap",info);}
        void syncInfo(Scriptable info){for(Object id:info.getIds()){String key=String.valueOf(id);if(infoMethod(key))continue;Object value=info.get(key,info);if(value==null||value==Undefined.instance||value==Scriptable.NOT_FOUND)selection.remove(key);else {String text=Context.toString(value);if(!text.equals(selection.get(key))){selection.put(key,text);selectionDirty=true;}}}}
        JSONObject withEvents(JSONObject result)throws JSONException{return result.put("events",events).put("refresh",refresh);}
        void event(String type,Object[] args)throws JSONException{JSONObject e=new JSONObject().put("type",type);if(type.equals("webView")||type.equals("webview")){e.put("html",arg(args,0)).put("url",arg(args,1)).put("webJs",arg(args,2)).put("script",arg(args,2));}else if(type.equals("showBrowser")||type.equals("showReadingBrowser")){e.put("url",arg(args,0)).put("html",arg(args,1)).put("webJs",arg(args,2)).put("script",arg(args,2));if(args.length>3)e.put("config",arg(args,3));}else{if(args.length>0)e.put(type.equals("toast")?"title":"url",arg(args,0));if(args.length>1)e.put("title",arg(args,1));if(args.length>2)e.put("script",arg(args,2));}events.put(e);}
        void sourceBridge()throws Exception {
            ScriptableObject source=object();set("source",source);
            // Archive exposes the BookSource entity itself: scripts read source.loginUrl,
            // source.bookSourceName etc. and eval shared code from loginUrl. Mirror the
            // scalar definition fields as properties (functions below stay authoritative).
            for(String field:Arrays.asList("bookSourceName","bookSourceUrl","bookSourceGroup","bookSourceComment",
                    "bookSourceType","bookUrlPattern","loginUrl","loginUi","exploreUrl","searchUrl","header",
                    "jsLib","concurrentRate","respondTime","weight","customOrder","enabled","enabledExplore",
                    "enabledCookieJar","variableComment","lastUpdateTime")) {
                Object v=definition.opt(field);
                if(v!=null&&v!=JSONObject.NULL&&!(v instanceof JSONObject)&&!(v instanceof JSONArray))
                    ScriptableObject.putProperty(source,field,v);
            }
            ScriptableObject.putProperty(source,"key",base);
            ScriptableObject.putProperty(source,"tag",definition.optString("bookSourceName"));
            function(source,"get",a->state.get(sourceId,arg(a,0)));function(source,"put",a->{state.put(sourceId,arg(a,0),arg(a,1));return arg(a,1);});
            function(source,"getVariable",a->state.variable(sourceId));function(source,"setVariable",a->{state.setVariable(sourceId,arg(a,0));return null;});function(source,"putVariable",a->{state.setVariable(sourceId,arg(a,0));return null;});
            function(source,"getLoginInfo",a->state.loginInfo(sourceId));function(source,"getLoginInfoMap",a->mutableMap(jsonObject(state.loginInfo(sourceId))));
            function(source,"putLoginInfo",a->{state.putLoginInfo(sourceId,jsonArg(a,0));return true;});
            function(source,"getLoginHeader",a->state.loginHeaders(sourceId));function(source,"getLoginHeaderMap",a->mutableMap(jsonObject(state.loginHeaders(sourceId))));
            function(source,"loginCookies",a->state.cookie(sourceId,a.length==0?base:cookieUrl(arg(a,0))));
            function(source,"putLoginHeader",a->{String value=jsonArg(a,0);state.putLoginHeader(sourceId,value.trim().isEmpty()?"{}":value);return true;});function(source,"removeLoginHeader",a->{state.putLoginHeader(sourceId,"{}");return null;});function(source,"removeLoginInfo",a->{state.putLoginInfo(sourceId,"{}");return true;});
            function(source,"getKey",a->base);function(source,"getTag",a->definition.optString("bookSourceName"));function(source,"getJsLib",a->definition.optString("jsLib"));
            function(source,"refreshExplore",a->{refresh=true;return null;});
            function(source,"putConcurrent",a->{state.put(sourceId,"runtime.concurrent",arg(a,0));return null;});
            function(source,"getJava",a->ScriptableObject.getProperty(scope,"java"));
            function(source,"refreshJSLib",a->true);
        }
        void cacheBridge(){ScriptableObject cache=object();set("cache",cache);
            function(cache,"put",a->{long ttl=a.length>2?(long)Context.toNumber(a[2]):3600;ttl=Math.max(1,Math.min(86400,ttl));state.put(sourceId,"runtime.cache."+arg(a,0),new JSONObject().put("expires",System.currentTimeMillis()+ttl*1000).put("value",jsonArg(a,1)).toString());return null;});
            function(cache,"get",a->{JSONObject row=jsonObject(state.get(sourceId,"runtime.cache."+arg(a,0)));return row.optLong("expires")>System.currentTimeMillis()?row.optString("value"):"";});function(cache,"delete",a->{state.put(sourceId,"runtime.cache."+arg(a,0),"");return null;});
            // Legacy file-cache names stay inside the source store. No filesystem access.
            function(cache,"getFile",a->{JSONObject row=jsonObject(state.get(sourceId,"runtime.file."+arg(a,0)));return row.optLong("expires")>System.currentTimeMillis()?row.optString("value"):null;});
            function(cache,"putFile",a->{long ttl=a.length>2?(long)Context.toNumber(a[2]):3600000L;
                state.put(sourceId,"runtime.file."+arg(a,0),new JSONObject().put("expires",System.currentTimeMillis()+Math.max(1L,Math.min(86400000L,ttl))).put("value",jsonArg(a,1)).toString());return null;});
            function(cache,"putMemory",a->{MEMORY_CACHE.put(sourceId+"\u0000"+arg(a,0),a.length>1?plain(a[1]):null);return null;});function(cache,"getFromMemory",a->MEMORY_CACHE.get(sourceId+"\u0000"+arg(a,0)));function(cache,"deleteMemory",a->MEMORY_CACHE.remove(sourceId+"\u0000"+arg(a,0)));
        }
        void cookieBridge(){ScriptableObject cookie=object();set("cookie",cookie);
            function(cookie,"getCookie",a->state.cookie(sourceId,cookieUrl(arg(a,0))));function(cookie,"getKey",a->RuntimeHttp.origin(cookieUrl(arg(a,0))));
            function(cookie,"setCookie",a->{state.setCookie(sourceId,cookieUrl(arg(a,0)),arg(a,1));return null;});function(cookie,"setWebCookie",a->{state.setCookie(sourceId,cookieUrl(arg(a,0)),arg(a,1));return null;});function(cookie,"removeCookie",a->{state.removeCookie(sourceId,cookieUrl(arg(a,0)));return null;});
            function(cookie,"replaceCookie",a->{state.setCookie(sourceId,cookieUrl(arg(a,0)),arg(a,1));return null;});
        }
        private Object bridgeInput(Object[] a)throws Exception {
            // Historical explicit body argument remains supported; only a Boolean selects URL mode.
            return a.length>1&&!(a[1] instanceof Boolean)?plain(a[1]):current;
        }
        private boolean bridgeIsUrl(Object[] a) {
            return a.length>1&&a[1] instanceof Boolean&&((Boolean)a[1]).booleanValue();
        }
        private String bridgeUrl(String value) {
            return RuntimeHttp.join(resolveBase(currentUrl),value);
        }
        void javaBridge()throws Exception {
            ScriptableObject java=object();javaObject=java;set("java",java);
            ScriptableObject.putProperty(java,"url",currentUrl);ScriptableObject.putProperty(java,"ruleUrl","");
            function(java,"ajax",a->request(arg(a,0),"", "",null).body);
            function(java,"connect",a->response(request(arg(a,0),"","",a.length>1?jsonObject(jsonArg(a,1)):null)));
            // Archive java.get is HTTP; relative paths (api/list, ../x, ?a=b) are URLs,
            // not local keys. Bare identifiers keep the legacy local-read behaviour,
            // and getLocal is the explicit Archive spelling for new rules.
            function(java,"get",a->a.length==1&&arg(a,0).matches("[A-Za-z0-9_\\-]{1,128}")?state.get(sourceId,"rule."+arg(a,0)):response(request(arg(a,0),"GET","",a.length>1?jsonObject(jsonArg(a,1)):null)));
            function(java,"getLocal",a->state.get(sourceId,"rule."+arg(a,0)));
            function(java,"post",a->response(request(arg(a,0),"POST",arg(a,1),a.length>2?jsonObject(jsonArg(a,2)):null)));
            function(java,"ajaxAll",a->{List<Object> out=new ArrayList<>();Object p=a.length>0?plain(a[0]):null;for(Object u:RuleEvaluator.flat(p)){try{out.add(response(request(RuleEvaluator.text(u),"","",null)));}catch(Failure f){out.add(response(new RuntimeHttp.Response(base,0,"",Collections.emptyMap())));}}return out;});
            function(java,"ajaxTestAll",a->{List<Object> out=new ArrayList<>();Object p=a.length>0?plain(a[0]):null;for(Object u:RuleEvaluator.flat(p)){try{out.add(response(request(RuleEvaluator.text(u),"","",null)));}catch(Failure f){out.add(response(new RuntimeHttp.Response(base,0,"",Collections.emptyMap())));}}return out;});
            function(java,"joinUrl",a->RuntimeHttp.join(resolveBase(a.length>1?arg(a,0):currentUrl),a.length>1?arg(a,1):arg(a,0)));
            function(java,"initUrl",a->cookieUrl(arg(a,0)));
            function(java,"getString",a->{Object input=bridgeInput(a);String value=rules.string(input,arg(a,0));return bridgeIsUrl(a)?bridgeUrl(value):value;});
            function(java,"getStringList",a->{Object input=bridgeInput(a);List<Object> values=rules.values(input,arg(a,0),false);if(bridgeIsUrl(a)){List<Object> urls=new ArrayList<>();for(Object value:values)urls.add(bridgeUrl(RuleEvaluator.text(value)));return urls;}return values;});
            function(java,"getElements",a->rules.values(a.length>1?plain(a[1]):current,arg(a,0),true));
            function(java,"getElement",a->{List<Object> out=rules.values(a.length>1?plain(a[1]):current,arg(a,0),true);return out.isEmpty()?null:out.get(0);});
            function(java,"setContent",a->{current=a.length>0?plain(a[0]):"";if(a.length>1)currentUrl=RuntimeHttp.join(base,arg(a,1));return null;});
            function(java,"put",a->{state.put(sourceId,"rule."+arg(a,0),arg(a,1));return arg(a,1);});function(java,"getVariable",a->state.get(sourceId,"rule."+arg(a,0)));
            function(java,"base64Encode",a->RuntimeBase64.encode(arg(a,0).getBytes(Charset.forName(a.length>1?arg(a,1):"UTF-8")),false));
            function(java,"base64Decode",a->new String(RuntimeBase64.decode(arg(a,0)),Charset.forName(a.length>1?arg(a,1):"UTF-8")));
            function(java,"encodeURI",a->URLEncoder.encode(arg(a,0),a.length>1?arg(a,1):"UTF-8").replace("+","%20"));
            function(java,"md5Encode",a->digest(arg(a,0),"MD5"));function(java,"md5Encode16",a->digest(arg(a,0),"MD5").substring(8,24));function(java,"digestHex",a->digest(arg(a,0),arg(a,1).replace("SHA256","SHA-256")));
            function(java,"hexDecodeToString",a->{String hex=arg(a,0);byte[] bytes=new byte[hex.length()/2];for(int i=0;i<bytes.length;i++)bytes[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);return new String(bytes,Charset.forName(a.length>1?arg(a,1):"UTF-8"));});
            function(java,"randomUUID",a->UUID.randomUUID().toString());
            function(java,"getSource",a->ScriptableObject.getProperty(scope,"source"));
            function(java,"getThemeMode",a->state.get(sourceId,"__ui_dark").equals("true")?2:1);
            function(java,"getThemeConfig",a->new JSONObject().put("isNightTheme",state.get(sourceId,"__ui_dark").equals("true")));
            function(java,"hexDecodeToByteArray",a->{String hex=arg(a,0);if(hex.length()>RuntimeHttp.MAX_BODY*2||hex.length()%2!=0)throw new IllegalArgumentException();List<Integer> out=new ArrayList<>();for(int i=0;i<hex.length();i+=2)out.add((int)(byte)Integer.parseInt(hex.substring(i,i+2),16));return out;});
            function(java,"strToBytes",a->{List<Integer> out=new ArrayList<>();for(byte b:arg(a,0).getBytes(Charset.forName(a.length>1?arg(a,1):"UTF-8")))out.add((int)b);return out;});
            function(java,"upConfig",a->{events.put(new JSONObject().put("type","upConfig").put("config",jsonArg(a,0)));return null;});
            for(String name:Arrays.asList("getUserAgent","getWebViewUA"))function(java,name,a->"Mozilla/5.0 (Linux; Android) YingzhouReader/0.9");
            for(String name:Arrays.asList("log","toast","longToast"))function(java,name,a->{if(!name.equals("log"))event("toast",a);return null;});
            for(String name:Arrays.asList("refreshExplore","refreshContent","refreshBookToc","refreshBookInfo","refreshTocUrl"))function(java,name,a->{refresh=true;events.put(new JSONObject().put("type",name));return null;});
            for(String name:Arrays.asList("startBrowser","startBrowserDp","showBrowser","showReadingBrowser","open","openUrl","reLoginView","openVideoPlayer","copyText","showPhoto"))function(java,name,a->{if(checkingLogin&&name.equals("reLoginView"))throw new UiRequired();event(name,a);return null;});
            // Synchronous UI: block and resume with the user's result.
            function(java,"startBrowserAwait",a->{Object r=awaitUi("startBrowserAwait",arg(a,0),arg(a,1),"","","");return r instanceof Boolean?r:Boolean.TRUE;});
            for(String name:Arrays.asList("webView","webview"))function(java,name,a->{Object r=awaitUi(name,arg(a,1),"",arg(a,0),arg(a,2),"");return r==null?"":String.valueOf(r);});
            function(java,"getCookie",a->state.cookie(sourceId,cookieUrl(arg(a,0))));
            function(java,"setCookie",a->{state.setCookie(sourceId,cookieUrl(arg(a,0)),arg(a,1));return null;});function(java,"removeCookie",a->{state.removeCookie(sourceId,cookieUrl(arg(a,0)));return null;});
            function(java,"getVerificationCode",a->{Object r=awaitUi("getVerificationCode",arg(a,0),"","","","");return r==null?"":String.valueOf(r);});
            // webViewGetSource(html,url,js,sourceRegex[,cacheFirst,delay]): block on
            // the same UI channel; config carries sourceRegex for interception.
            function(java,"webViewGetSource",a->{Object r=awaitUi("webViewGetSource",arg(a,1),"",arg(a,0),arg(a,2),arg(a,3));return r==null?"":String.valueOf(r);});
            for(String name:Arrays.asList("reLoginView","upLoginData"))if(!ScriptableObject.hasProperty(java,name))function(java,name,a->{events.put(new JSONObject().put("type",name).put("title",arg(a,0)).put("required",true));throw new UiRequired();});
            function(java,"t2s",a->convertChinese(arg(a,0),true));function(java,"s2t",a->convertChinese(arg(a,0),false));
            // Archive JsExtensions surface that sources call during discovery; a missing
            // method is a TypeError that kills the whole list, so cover the pure ones.
            function(java,"getTag",a->definition.optString("bookSourceName"));
            function(java,"androidId",a->digest(sourceId,"MD5").substring(0,16));
            // Stable per-source device identity: scripts branch on a missing or
            // changing deviceID and misjudge the environment (e.g. Bilibili).
            function(java,"deviceID",a->stableDeviceId());function(java,"deviceId",a->stableDeviceId());
            function(java,"readBookConfig",a->mutableMap(new JSONObject()));
            function(java,"replaceCookie",a->{state.setCookie(sourceId,cookieUrl(arg(a,0)),arg(a,1));return null;});
            function(java,"head",a->response(request(arg(a,0),"HEAD","",a.length>1?jsonObject(jsonArg(a,1)):null)));
            function(java,"base64DecodeToByteArray",a->{List<Integer> out=new ArrayList<>();for(byte b:RuntimeBase64.decode(arg(a,0)))out.add((int)b);return out;});
            function(java,"bytesToStr",a->{Object p=a.length>0?plain(a[0]):null;List<Object> flat=RuleEvaluator.flat(p);byte[] bytes=new byte[flat.size()];for(int i=0;i<flat.size();i++)bytes[i]=(byte)((Number)flat.get(i)).intValue();return new String(bytes,Charset.forName(a.length>1?arg(a,1):"UTF-8"));});
            function(java,"hexEncodeToString",a->{StringBuilder out=new StringBuilder();for(byte b:arg(a,0).getBytes(Charset.forName(a.length>1?arg(a,1):"UTF-8")))out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();});
            function(java,"htmlFormat",a->Jsoup.parse(arg(a,0)).wholeText().replaceAll("[ \\t]+"," ").trim());
            function(java,"timeFormat",a->{long t=a.length>0?(long)Context.toNumber(a[0]):System.currentTimeMillis();String pattern=a.length>1&&!arg(a,1).isEmpty()?arg(a,1):"yyyy-MM-dd HH:mm:ss";return new java.text.SimpleDateFormat(pattern,Locale.ROOT).format(new Date(t));});
            function(java,"timeFormatUTC",a->{long t=a.length>0?(long)Context.toNumber(a[0]):System.currentTimeMillis();String pattern=a.length>1&&!arg(a,1).isEmpty()?arg(a,1):"yyyy-MM-dd HH:mm:ss";java.text.SimpleDateFormat f=new java.text.SimpleDateFormat(pattern,Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(t));});
            function(java,"toNumChapter",a->{Matcher m=Pattern.compile("\\d+").matcher(arg(a,0));return m.find()?Integer.parseInt(m.group()):0;});
            function(java,"toURL",a->RuntimeHttp.join(resolveBase(currentUrl),arg(a,0)));
            function(java,"getThemeConfigMap",a->new JSONObject().put("isNightTheme",state.get(sourceId,"__ui_dark").equals("true")));
            function(java,"importScript",a->"");
            function(java,"cacheFile",a->"");function(java,"downloadFile",a->"");
            function(java,"getReadBookConfig",a->"{}");function(java,"getReadBookConfigMap",a->new JSONObject());
            function(java,"queryTTF",a->"");function(java,"queryBase64TTF",a->"");
            function(java,"UTF8ToGBK",a->new String(arg(a,0).getBytes(Charset.forName("UTF-8")),Charset.forName("GBK")));
            function(java,"encodeURIComponent",a->URLEncoder.encode(arg(a,0),"UTF-8").replace("+","%20"));
            // Archive JsExtensions crypto surface (8 corpus sources). Pure in-memory only.
            function(java,"createSymmetricCrypto",a->symmetricCrypto(arg(a,0),arg(a,1),arg(a,2)));
            function(java,"aesBase64DecodeToString",a->new String(crypto(arg(a,2).isEmpty()?"AES/CBC/PKCS5Padding":arg(a,2),arg(a,1),arg(a,3),Cipher.DECRYPT_MODE,RuntimeBase64.decode(arg(a,0))),"UTF-8"));
            function(java,"aesBase64EncodeToString",a->RuntimeBase64.encode(crypto(arg(a,2).isEmpty()?"AES/CBC/PKCS5Padding":arg(a,2),arg(a,1),arg(a,3),Cipher.ENCRYPT_MODE,arg(a,0).getBytes("UTF-8")),false));
            function(java,"HMacBase64",a->{Mac mac=Mac.getInstance(arg(a,1).isEmpty()?"HmacSHA256":arg(a,1));mac.init(new SecretKeySpec(arg(a,2).getBytes("UTF-8"),mac.getAlgorithm()));return RuntimeBase64.encode(mac.doFinal(arg(a,0).getBytes("UTF-8")),false);});
            function(java,"HMacHex",a->{Mac mac=Mac.getInstance(arg(a,1).isEmpty()?"HmacSHA256":arg(a,1));mac.init(new SecretKeySpec(arg(a,2).getBytes("UTF-8"),mac.getAlgorithm()));StringBuilder out=new StringBuilder();for(byte b:mac.doFinal(arg(a,0).getBytes("UTF-8")))out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();});
            function(java,"getStrResponse",a->{String u=arg(a,0);if(u.isEmpty()||u.equals("null"))return response(new RuntimeHttp.Response(currentUrl,0,"",Collections.emptyMap()));return response(request(u,"","",a.length>1?jsonObject(jsonArg(a,1)):null));});
            function(java,"searchBook",a->{events.put(new JSONObject().put("type","searchBook").put("title",arg(a,0)).put("url",arg(a,1)));return null;});
            function(java,"clearCookie",a->{state.removeCookie(sourceId,cookieUrl(arg(a,0)));return null;});
            function(java,"sleep",a->{long ms=a.length>0?(long)Context.toNumber(a[0]):0;Thread.sleep(Math.max(0,Math.min(3000,ms)));check();return null;});
            ScriptableObject headerMap=object();function(headerMap,"put",a->scriptHeaders.put(arg(a,0),arg(a,1)));function(headerMap,"get",a->scriptHeaders.get(arg(a,0)));function(headerMap,"remove",a->scriptHeaders.remove(arg(a,0)));ScriptableObject.putProperty(java,"headerMap",headerMap);
        }
        String stableDeviceId()throws Exception {
            String h=digest(sourceId+"\u0000device","SHA-256");
            return h.substring(0,8)+"-"+h.substring(8,12)+"-"+h.substring(12,16)
                +"-"+h.substring(16,20)+"-"+h.substring(20,32);
        }
        byte[] crypto(String transformation,String key,String iv,int mode,byte[] data)throws Exception {
            String algorithm=transformation.split("/")[0];
            Cipher cipher=Cipher.getInstance(transformation);
            SecretKeySpec keySpec=new SecretKeySpec(key.getBytes("UTF-8"),algorithm);
            if(transformation.contains("/ECB/")||iv.isEmpty())cipher.init(mode,keySpec);
            else cipher.init(mode,keySpec,new IvParameterSpec(iv.getBytes("UTF-8")));
            return cipher.doFinal(data);
        }
        Object symmetricCrypto(String transformation,String key,String iv){
            ScriptableObject o=object();
            function(o,"encrypt",a->RuntimeBase64.encode(crypto(transformation,key,iv,Cipher.ENCRYPT_MODE,arg(a,0).getBytes("UTF-8")),false));
            function(o,"encryptBase64",a->RuntimeBase64.encode(crypto(transformation,key,iv,Cipher.ENCRYPT_MODE,arg(a,0).getBytes("UTF-8")),false));
            function(o,"encryptStr",a->RuntimeBase64.encode(crypto(transformation,key,iv,Cipher.ENCRYPT_MODE,arg(a,0).getBytes("UTF-8")),false));
            function(o,"decrypt",a->new String(crypto(transformation,key,iv,Cipher.DECRYPT_MODE,RuntimeBase64.decode(arg(a,0))),"UTF-8"));
            function(o,"decryptBase64",a->new String(crypto(transformation,key,iv,Cipher.DECRYPT_MODE,RuntimeBase64.decode(arg(a,0))),"UTF-8"));
            function(o,"decryptStr",a->{Object p=a.length>0?plain(a[0]):null;byte[] data;
                if(p instanceof Collection){List<Object> flat=RuleEvaluator.flat(p);data=new byte[flat.size()];for(int i=0;i<flat.size();i++)data[i]=(byte)((Number)flat.get(i)).intValue();}
                else {String s=arg(a,0);try{data=RuntimeBase64.decode(s);}catch(Exception e){data=s.getBytes("UTF-8");}}
                return new String(crypto(transformation,key,iv,Cipher.DECRYPT_MODE,data),"UTF-8");});
            return o;
        }
        String convertChinese(String value,boolean toSimplified){
            // Common-character fallback: full conversion tables are not bundled, but
            // throwing killed whole lists in 11 corpus sources; identity for the rest.
            String trad="愛國書畫龍鳳門開關閉問題時實現應當還這裡裡麼為與無萬東車馬風雲電話語說讀誰謝讓給進遠運邊達選適過還進連週遲鍾錢鐵銀銅長門問間聞閱闊隊階際陸陽陰難雙雜雞離雲電霧靈靜類顧風飛飯飲館首香馬驗驚體高髮鬥魚鳥黃黑點黨齊齒齡";
            String simp="爱国书画龙凤门开关闭问题时实现应当还这里里么为与无万东车马风云电话语说读谁谢让给进远运边达选适过还进连周迟钟钱铁银铜长门问间闻阅阔队阶际陆阳阴难双杂鸡离云电雾灵静类顾风飞饭饮馆首香马验惊体高发斗鱼鸟黄黑点党齐齿龄";
            String from=toSimplified?trad:simp,to=toSimplified?simp:trad;
            StringBuilder out=new StringBuilder(value.length());
            for(int i=0;i<value.length();i++){char c=value.charAt(i);int at=from.indexOf(c);out.append(at>=0&&at<to.length()?to.charAt(at):c);}
            return out.toString();
        }
        ScriptableObject response(RuntimeHttp.Response r){ScriptableObject o=object();function(o,"body",a->r.body);function(o,"code",a->r.code);function(o,"url",a->r.url);function(o,"header",a->{for(Map.Entry<String,List<String>> h:r.headers.entrySet())if(h.getKey()!=null&&h.getKey().equalsIgnoreCase(arg(a,0)))return RuntimeText.join("; ",h.getValue());return "";});return o;}
        // loginCheckJs runs on every page response, including non-2xx: scripts
        // refresh guest tokens / clear stale login headers there, and may return
        // a replacement response object or a processed body string. Returning
        // false is the manual-login gate; true/undefined/the result itself keep
        // the original response (callers still enforce the HTTP status).
        private RuntimeHttp.Response checkLogin(String script,RuntimeHttp.Response r,String requestUrl) {
            check();
            if(script.length()>1024*1024)throw new Failure("login","check_failed");
            if(script.startsWith("@js:"))script=script.substring(4).trim();
            if(script.startsWith("<js>")&&script.endsWith("</js>"))script=script.substring(4,script.length()-5);
            Object saved=current;
            String savedUrl=currentUrl;
            String savedJavaUrl=javaUrlOverride;
            checkingLogin=true;
            try {
                Object previousResult=ScriptableObject.getProperty(scope,"result");
                Object previousBase=ScriptableObject.getProperty(scope,"baseUrl");
                ScriptableObject result=response(r);
                try {
                    current=r.body;
                    currentUrl=r.url;
                    javaUrlOverride=requestUrl;
                    if(javaObject!=null){ScriptableObject.putProperty(javaObject,"url",requestUrl);ScriptableObject.putProperty(javaObject,"ruleUrl",ruleUrlValue);}
                    set("result",result);
                    set("baseUrl",r.url);
                    Object verdict;
                    try { verdict=cx.evaluateString(scope,script,"login-check",1,null); }
                    catch (EvaluatorException e) {
                        if (!isInvalidReturn(e)) throw e;
                        verdict=cx.evaluateString(scope,"(function(){"+script+"\n})()","login-check",1,null);
                    }
                    check();syncBookType();
                    if(Boolean.FALSE.equals(verdict))throw new Failure("login","login_required");
                    if(verdict==result||Boolean.TRUE.equals(verdict)||verdict==Undefined.instance)return r;
                    if(verdict instanceof CharSequence){
                        String body=verdict.toString();
                        if(body.equals(r.body))return r;
                        if(body.length()>RuntimeHttp.MAX_BODY)throw new Failure("login","check_failed");
                        // A processed body string is the script's usable result;
                        // on a non-2xx original it replaces the failure too.
                        int code=r.code>=200&&r.code<300?r.code:200;
                        return new RuntimeHttp.Response(r.url,code,body,r.headers);
                    }
                    if(verdict instanceof Scriptable&&!(verdict instanceof Function)){
                        Scriptable replacement=(Scriptable)verdict;
                        Object bodyValue=responseField(replacement,"body");
                        Object codeValue=responseField(replacement,"code");
                        Object urlValue=responseField(replacement,"url");
                        if(bodyValue==null&&codeValue==null&&urlValue==null)
                            throw new Failure("login","check_failed");
                        String body=r.body;
                        if(bodyValue!=null){
                            if(!(bodyValue instanceof CharSequence))throw new Failure("login","check_failed");
                            body=bodyValue.toString();
                            if(body.length()>RuntimeHttp.MAX_BODY)throw new Failure("login","check_failed");
                        }
                        int code=r.code;
                        if(codeValue instanceof Number)code=((Number)codeValue).intValue();
                        else if(codeValue instanceof CharSequence){
                            try{code=Integer.parseInt(codeValue.toString().trim());}catch(NumberFormatException ignored){}
                        }
                        if(code<0||code>599)code=r.code;
                        String url=r.url;
                        if(urlValue instanceof CharSequence&&!urlValue.toString().trim().isEmpty()){
                            String candidate=urlValue.toString().trim();
                            if(RuntimeHttp.isInlineData(candidate))url=candidate;
                            else try{url=RuntimeHttp.checkedUrl(candidate);}catch(IllegalArgumentException ignored){}
                        }
                        return new RuntimeHttp.Response(url,code,body,r.headers);
                    }
                    throw new Failure("login","check_failed");
                } finally {
                    ScriptableObject.putProperty(scope,"result",previousResult);
                    ScriptableObject.putProperty(scope,"baseUrl",previousBase);
                }
            } catch(Failure | java.util.concurrent.CancellationException e){throw e;}
            catch(UiRequired e){throw new Failure("login","login_required");}
            catch(RuntimeException e){throw new Failure("login","check_failed");}
            finally {current=saved;currentUrl=savedUrl;javaUrlOverride=savedJavaUrl;checkingLogin=false;}
        }
        /** Response-object field: StrResponse method (body()) or plain property (body). */
        private Object responseField(Scriptable object,String name){
            Object value=ScriptableObject.getProperty(object,name);
            if(value==null||value==Undefined.instance||value==Scriptable.NOT_FOUND)return null;
            if(value instanceof Function){
                Object out=((Function)value).call(cx,scope,object,new Object[0]);
                return out==Undefined.instance?null:out;
            }
            return value;
        }
        String template(String raw)throws Exception {return template(raw,"UTF-8",false,true);}
        // {{key}} is URL-encoded with the options charset (form encoding in a
        // POST body); an explicit {{encodeURIComponent(key)}} is evaluated as
        // script and never double-encoded. Other {{...}} keep script semantics.
        String template(String raw,String charset,boolean form,boolean encodeKey)throws Exception {
            Matcher m=Pattern.compile("\\{\\{([\\s\\S]*?)\\}\\}").matcher(raw);StringBuffer b=new StringBuffer();
            while(m.find()){
                String rule=m.group(1).trim();
                Object result=encodeKey&&rule.equals("key")?encodedKey(charset,form):eval(m.group(1),current);
                m.appendReplacement(b,Matcher.quoteReplacement(RuleEvaluator.text(result)));
            }
            m.appendTail(b);return b.toString();
        }
        String encodedKey(String charset,boolean form){
            Object value=ScriptableObject.getProperty(scope,"key");
            String keyword=value==null||value==Undefined.instance||value==Scriptable.NOT_FOUND?"":Context.toString(value);
            String encoded;
            try{encoded=URLEncoder.encode(keyword,charset==null||charset.isEmpty()?"UTF-8":charset);}
            catch(Exception e){try{encoded=URLEncoder.encode(keyword,"UTF-8");}catch(Exception ignored){encoded=keyword;}}
            return form?encoded:encoded.replace("+","%20");
        }
        String urlTemplate(String raw,Object input)throws Exception {Matcher m=Pattern.compile("\\{\\{([\\s\\S]*?)\\}\\}").matcher(raw);StringBuffer b=new StringBuffer();while(m.find()){String rule=m.group(1).trim();Object value=rule.equals("key")?encodedKey("UTF-8",false):rule.startsWith("$")||rule.startsWith("@Json:")||rule.startsWith("@json:")?rules.string(input,rule):eval(rule,input);m.appendReplacement(b,Matcher.quoteReplacement(RuleEvaluator.text(value)));}m.appendTail(b);return b.toString();}
        /**
         * Expand a wire spec into {head, optionsJsonOrNull}: split loose options
         * first so {{key}} uses options.charset (form encoding inside body),
         * page-list segments pick by page, and data: envelopes stay verbatim.
         * Unparseable options degrade to the pure URL.
         */
        String[] expandSpecParts(String spec)throws Exception {
            String value=spec.trim();
            String[] parts=RuntimeHttp.splitSpec(value);
            if(parts[1]==null&&value.contains("{{")){
                // Page-list first, like the options branch below: templating
                // first turns <{{page}}> into <3>, which no longer parses as
                // a page list and gets percent-encoded into the URL. Only the
                // head before an (unparseable) ,{options} tail is page-listed,
                // so <a,b> inside an options body string stays untouched.
                String headPart=value,tailPart="";
                boolean dataSpec=value.toLowerCase(Locale.ROOT).startsWith("data:");
                if(!dataSpec){
                    Matcher tail0=Pattern.compile(",\\s*\\{").matcher(value);
                    if(tail0.find()){headPart=value.substring(0,tail0.start());tailPart=value.substring(tail0.start());}
                }
                String templated=template(dataSpec?value:pageList(headPart)+tailPart);
                String[] retry=RuntimeHttp.splitSpec(templated);
                if(retry[1]!=null)return retry;
                if(value.toLowerCase(Locale.ROOT).startsWith("data:"))return new String[]{value,null};
                Matcher tail=Pattern.compile(",\\s*\\{").matcher(templated);
                if(tail.find())return new String[]{templated.substring(0,tail.start()).trim(),null};
                return new String[]{templated,null};
            }
            JSONObject options=parts[1]==null?new JSONObject():new JSONObject(parts[1]);
            String charset=options.optString("charset","");
            String head=parts[0];
            if(!head.toLowerCase(Locale.ROOT).startsWith("data:"))
                head=template(pageList(head),charset,false,true);
            if(parts[1]!=null){
                expandOptionStrings(options,charset);
                parts[1]=options.toString();
            }
            return new String[]{head,parts[1]};
        }
        void expandOptionStrings(JSONObject options,String charset)throws Exception {
            List<String> keys=new ArrayList<>();
            for(Iterator<String> i=options.keys();i.hasNext();)keys.add(i.next());
            for(String key:keys){
                Object value=options.opt(key);
                if(value instanceof String){
                    String text=(String)value;
                    if(!text.contains("{{"))continue;
                    if(key.equals("js")||key.equals("bodyJs"))continue;
                    options.put(key,key.equals("body")
                        ?template(pageList(text),charset,true,true)
                        :template(text,charset,false,false));
                }else if(value instanceof JSONObject){
                    expandOptionStrings((JSONObject)value,charset);
                }else if(value instanceof JSONArray){
                    JSONArray array=(JSONArray)value;
                    for(int i=0;i<array.length();i++){
                        Object item=array.opt(i);
                        if(item instanceof String&&((String)item).contains("{{"))
                            array.put(i,template((String)item,charset,false,false));
                        else if(item instanceof JSONObject)
                            expandOptionStrings((JSONObject)item,charset);
                    }
                }
            }
        }
        /**
         * Source header text. An @js:/<js> header is evaluated once per source
         * (10-minute cache) and never re-entered: a nested request made by the
         * header script itself (guest-login) uses the static/cached headers
         * instead of recursing into the script again.
         */
        String sourceHeaderText()throws Exception {
            String header=definition.optString("header").trim();
            if(!header.startsWith("@js:")&&!header.startsWith("<js>"))return header;
            String cacheKey=sourceId+"\u0000"+digest(header,"SHA-256");
            String[] cached=HEADER_CACHE.get(cacheKey);
            long now=System.currentTimeMillis();
            if(cached!=null&&Long.parseLong(cached[1])>now)return cached[0];
            if(headerEvaluating)return cached!=null?cached[0]:"";
            headerEvaluating=true;
            try{
                String text=RuleEvaluator.text(eval(header,current)).trim();
                if(HEADER_CACHE.size()>128)HEADER_CACHE.clear();
                HEADER_CACHE.put(cacheKey,new String[]{text,String.valueOf(now+600_000L)});
                return text;
            }finally{headerEvaluating=false;}
        }
        // Inline book feeds are UTF-8 text only. No transport, headers, cookies or URL scheme relaxation.
        RuntimeHttp.Response inline(String spec) throws Exception {
            int comma=spec.indexOf(',');
            if (comma<5 || spec.length()>4*RuntimeHttp.MAX_BODY) throw new Failure("list","data");
            String meta=spec.substring(5,comma).trim();
            // Any data:<token>;base64,... envelope is identity data, never a
            // network URL; the token (gydetail/susan/...) is the source's own.
            if (meta.matches(".*[\\s\\p{Cntrl}].*")) throw new Failure("list","data_type");
            String lowerMeta=meta.toLowerCase(Locale.ROOT);
            String token=lowerMeta.split(";",2)[0];
            boolean base64=lowerMeta.contains(";base64");
            String payload=spec.substring(comma+1);
            String value;
            try {
                byte[] bytes;
                if (base64) {
                    if(payload.replaceAll("\\s", "").length()>4*((RuntimeHttp.MAX_BODY+2)/3))
                        throw new Failure("list","data_size");
                    bytes=RuntimeBase64.decode(payload);
                } else if (token.isEmpty()||token.equals("application/json")||token.equals("text/plain")) {
                    bytes=java.net.URLDecoder.decode(payload.replace("+","%2B"),"UTF-8").getBytes("UTF-8");
                } else {
                    bytes=payload.getBytes("UTF-8");
                }
                if (bytes.length>RuntimeHttp.MAX_BODY) throw new Failure("list","data_size");
                String charset="UTF-8";
                Matcher charsetMatcher=Pattern.compile("(?i);charset=([^;,]+)").matcher(meta);
                if(charsetMatcher.find())charset=charsetMatcher.group(1).trim();
                try{value=new String(bytes,charset);}
                catch(Exception badCharset){value=new String(bytes,"UTF-8");}
                if (token.equals("application/json")) {
                    JSONTokener tokener=new JSONTokener(value);
                    Object json=tokener.nextValue();
                    if (!(json instanceof JSONObject || json instanceof JSONArray) || tokener.nextClean()!=0)
                        throw new Failure("list","data_format");
                }
            } catch (Failure e) { throw e; }
            catch (Exception e) { throw new Failure("list","data_format"); }
            received+=value.length();
            if(received>8*1024*1024) throw new Failure("list","data_size");
            // Response URL is the data spec itself: init scripts branch on
            // baseUrl.startsWith("data:") (光遇聚合 gydetail/gycatalog).
            return new RuntimeHttp.Response(spec,200,value,Collections.emptyMap());
        }
        // Only reader page loads opt in. Script helpers (java.ajax/get/post/connect,
        // ajaxAll) and explicit login actions keep raw HTTP semantics, no login check.
        private RuntimeHttp.Response pageRequest(String raw)throws Exception {
            return request(raw,"","",null,checkingLogin ? "" : loginCheckScript(definition));
        }
        RuntimeHttp.Response request(String raw,String method,String body,JSONObject extra)throws Exception {
            return request(raw,method,body,extra,"");
        }
        private RuntimeHttp.Response request(String raw,String method,String body,JSONObject extra,String loginCheck)throws Exception {
            check();String spec=raw.trim();
            ruleUrlValue=spec.length()>2048?spec.substring(0,2048):spec;
            if(spec.startsWith("@js:")||spec.startsWith("<js>")){
                // Expand only the numeric page binding before evaluating a URL script. Other
                // substitutions still belong to the returned URL, never to the script source.
                Object page=ScriptableObject.getProperty(scope,"page");
                if(page instanceof Number)spec=spec.replaceAll("\\{\\{\\s*page\\s*\\}\\}",Integer.toString(Math.max(1,((Number)page).intValue())));
                Object out=eval(spec,current);spec=RuleEvaluator.text(out);
            }
            String[] specParts=expandSpecParts(spec);spec=specParts[0];
            JSONObject options=specParts[1]==null?new JSONObject():new JSONObject(specParts[1]);
            // webView-flagged URLs are tried as plain HTTP first; many sources work without a browser.
            // data: envelopes are identity data: decode locally, never fetch.
            if(spec.toLowerCase(Locale.ROOT).startsWith("data:"))return transform(inline(spec),options);
            if(++requests>32)throw new IllegalArgumentException("书源请求次数超限");
            String url=RuntimeHttp.join(resolveBase(currentUrl),spec);String urlJs=options.optString("js");if(!urlJs.trim().isEmpty()){javaUrlOverride=url;try{url=RuntimeHttp.join(resolveBase(currentUrl),RuleEvaluator.text(eval(urlJs,url)));}finally{javaUrlOverride=null;}}if(stopUrls.contains(url))throw new IllegalArgumentException("已到下一章节边界");String charset=options.optString("charset","");if(method.isEmpty())method=options.optString("method","GET").toUpperCase(Locale.ROOT);if(!Arrays.asList("GET","POST","PUT","DELETE","HEAD").contains(method))throw new IllegalArgumentException("HTTP 方法不支持");if(body.isEmpty())body=options.optString("body","");
            Map<String,String> headers=new LinkedHashMap<>();
            String savedJavaUrl=javaUrlOverride;javaUrlOverride=url;
            try{headers.putAll(RuntimeHttp.headers(headerObject(sourceHeaderText())));}
            finally{javaUrlOverride=savedJavaUrl;}
            try{headers.putAll(state.headersFor(sourceId,url));}catch(Exception ignored){}
            headers.putAll(scriptHeaders);headers.putAll(RuntimeHttp.headers(options.optJSONObject("headers")!=null?options.optJSONObject("headers"):options.optJSONObject("header")));headers.putAll(RuntimeHttp.headers(extra));String cookie="";try{cookie=state.cookie(sourceId,url);}catch(Exception ignored){}if(!cookie.isEmpty()&&!hasHeader(headers,"Cookie"))headers.put("Cookie",cookie);
            if(headers.keySet().stream().noneMatch(k->k.equalsIgnoreCase("User-Agent")))headers.put("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            // Browser-shaped defaults, only where the source declared none:
            // same-origin site APIs (Alice chapter API answers
            // "请通过浏览器正常访问阅读页面") reject bare OkHttp requests
            // with no Referer/Origin/Sec-Fetch. Referer is the page we came
            // from when it is same-origin, else the source origin; Origin
            // and Sec-Fetch-Site only claim same-origin when it is true.
            try{
                String urlOrigin=RuntimeHttp.origin(url);
                boolean sameOrigin=urlOrigin.equals(RuntimeHttp.origin(base))
                    ||urlOrigin.equals(RuntimeHttp.origin(resolveBase(currentUrl)));
                if(!hasHeader(headers,"Referer")){
                    String referer=null;
                    try{String page=resolveBase(currentUrl);
                        if(urlOrigin.equals(RuntimeHttp.origin(page)))referer=page;}catch(Exception ignored){}
                    if(referer==null){try{referer=RuntimeHttp.origin(base)+"/";}catch(Exception ignored){}}
                    if(referer!=null)headers.put("Referer",referer);
                }
                if(sameOrigin&&!hasHeader(headers,"Origin"))headers.put("Origin",urlOrigin);
                if(!hasHeader(headers,"Sec-Fetch-Site")){
                    headers.put("Sec-Fetch-Site",sameOrigin?"same-origin":"cross-site");
                    if(!hasHeader(headers,"Sec-Fetch-Mode"))headers.put("Sec-Fetch-Mode","cors");
                    if(!hasHeader(headers,"Sec-Fetch-Dest"))headers.put("Sec-Fetch-Dest","empty");
                }
                if(!hasHeader(headers,"Accept-Language"))
                    headers.put("Accept-Language","zh-CN,zh;q=0.9,en;q=0.8");
            }catch(Exception ignored){}
            if(!body.isEmpty()&&headers.keySet().stream().noneMatch(k->k.equalsIgnoreCase("Content-Type")))headers.put("Content-Type","application/x-www-form-urlencoded");
            throttle();
            check();long beforeTransport=System.nanoTime();int remain=clock.remainingMillis(beforeTransport);if(remain<=0)throw new Limit();RuntimeHttp.Response response;
            try {
                response=transport.execute(new RuntimeHttp.Request(url,method,body,charset,headers,remain,new HashSet<>(stopUrls)));
            } catch (InterruptedException | java.util.concurrent.CancellationException e) { throw e; }
            catch (Exception e) { throw new Failure("network",e instanceof java.net.SocketTimeoutException ? "timeout" : "transport",e); }
            finally {clock.transport(beforeTransport,System.nanoTime());}
            check();received+=response.body.length();if(received>8*1024*1024)throw new IllegalArgumentException("本次读取总量过大");
            // Persist cookies under the landed URL without a same-origin gate:
            // cross-domain login redirect chains must keep their session.
            // Merge Set-Cookie values into the stored Cookie header value
            // (attributes like Path=/ must not be stored or resent, and a
            // later response must not wipe cookies it did not mention).
            if(definition.optBoolean("enabledCookieJar",true)){
                List<String> setCookies=new ArrayList<>();
                for(Map.Entry<String,List<String>> e:response.headers.entrySet())
                    if(e.getKey()!=null&&e.getKey().equalsIgnoreCase("Set-Cookie"))setCookies.addAll(e.getValue());
                if(!setCookies.isEmpty())try{
                    String existing="";try{existing=state.cookie(sourceId,response.url);}catch(Exception ignored){}
                    state.setCookie(sourceId,response.url,RuntimeText.mergeCookies(existing,setCookies));
                }catch(Exception ignored){}
            }
            if(loginCheck.isEmpty())return transform(response,options);
            // loginCheckJs also runs on non-2xx and may replace the response;
            // callers still enforce the resulting HTTP status.
            return checkLogin(loginCheck,transform(response,options),url);
        }
        RuntimeHttp.Response transform(RuntimeHttp.Response response,JSONObject options)throws Exception {
            String value=response.body;
            // Legado semantics: any non-empty options.type hex-encodes the body.
            // Custom aggregate types (gydetail/gycatalog/gysearch/susan/qtqd/
            // novel/volume/...) rely on it: their init does
            // JSON.parse(java.hexDecodeToString(result)).
            String optionType=options.optString("type").trim();
            if(!optionType.isEmpty()){char[] alphabet="0123456789abcdef".toCharArray();StringBuilder out=new StringBuilder(response.bytes.length*2);for(byte b:response.bytes){out.append(alphabet[(b&255)>>>4]);out.append(alphabet[b&15]);}value=out.toString();}
            String script=options.optString("bodyJs");if(!script.trim().isEmpty()){String savedUrl=currentUrl;Object saved=current;try{currentUrl=response.url;value=RuleEvaluator.text(eval(script,value));}finally{currentUrl=savedUrl;current=saved;}}
            return value.equals(response.body)?response:new RuntimeHttp.Response(response.url,response.code,value,response.headers);
        }
        boolean sameOrigin(String a,String b){try{return RuntimeHttp.origin(a.trim()).equals(RuntimeHttp.origin(b.trim()));}catch(Exception e){return false;}}
        JSONObject headerObject(String h){
            JSONObject parsed=RuntimeHttp.parseOptions(h);if(parsed!=null&&parsed.length()>0)return parsed;
            // Tolerate common broken headers: unquoted values / bare UA string.
            JSONObject out=new JSONObject();Matcher m=Pattern.compile("\"([A-Za-z-]+)\"\\s*:\\s*([^,}\"]+)").matcher(h);
            while(m.find())try{out.put(m.group(1),m.group(2).trim());}catch(Exception ignored){}
            if(out.length()==0&&h.toLowerCase(Locale.ROOT).contains("mozilla"))try{out.put("User-Agent",h.replaceAll("^[\\{\\s\"]+|[\\}\\s\"]+$",""));}catch(Exception ignored){}
            return out;
        }
        // Legado page-list syntax: <,seg> (first page omits the segment),
        // <a,b,c> (segment per page, last repeats), <{{page}}> and <N>.
        String pageList(String spec){
            Object pv=ScriptableObject.getProperty(scope,"page");int pg=pv instanceof Number?((Number)pv).intValue():1;
            Matcher m=Pattern.compile("<([^<>]{0,200})>").matcher(spec);StringBuffer b=new StringBuffer();
            while(m.find()){
                String inner=m.group(1);
                if(!isPageListInner(inner)){m.appendReplacement(b,Matcher.quoteReplacement(m.group(0)));continue;}
                String[] segments=inner.split(",",-1);
                String pick=segments[Math.min(Math.max(pg,1)-1,segments.length-1)];
                m.appendReplacement(b,Matcher.quoteReplacement(pick));
            }
            m.appendTail(b);return b.toString();
        }
        static boolean isPageListInner(String inner){
            if(inner.isEmpty())return false;
            if(!inner.matches("([A-Za-z0-9_.,\\-/?=&%+~]|\\{\\{[^{}<>]*\\}\\})*"))return false;
            return inner.contains(",")||inner.matches("\\d+")
                ||Pattern.compile("\\{\\{[^}]*\\bpage\\b[^}]*\\}\\}").matcher(inner).find();
        }
        // Archive exposes the Book entity: aggregate rules call book.setType(4)
        // (video) / setType(0) (novel) inside bookUrl/name/chapterList rules.
        // A bare object made every such rule throw "setType is not a function"
        // and the whole category failed. Record the declared media instead.
        // Bit flags: 8=novel, 32=audio, 64=pics, 4=video, 128=file.
        // Legacy small ints (bookSourceType / setType(0|4)) keep working.
        static String bookTypeMedia(String value){
            String v=value.trim().toLowerCase(Locale.ROOT).replaceAll("\\.0+$","");
            switch(v){
                case "novel":case "text":return "novel";
                case "audio":return "audio";
                case "pics":case "image":case "comic":return "pics";
                case "file":return "file";
                case "video":return "video";
                default:break;
            }
            try{
                int n=Integer.parseInt(v);
                switch(n){
                    case 0:case 8:return "novel";
                    case 1:case 32:return "audio";
                    case 2:case 64:return "pics";
                    case 3:case 128:return "file";
                    case 4:return "video";
                    default:break;
                }
                if(n>4){
                    if((n&4)!=0)return "video";
                    if((n&32)!=0)return "audio";
                    if((n&64)!=0)return "pics";
                    if((n&8)!=0)return "novel";
                    if((n&128)!=0)return "file";
                }
            }catch(NumberFormatException ignored){}
            return "";
        }
        void book(String url,String name,String author)throws Exception {ScriptableObject b=object();ScriptableObject.putProperty(b,"bookUrl",url);ScriptableObject.putProperty(b,"url",url);ScriptableObject.putProperty(b,"origin",base);ScriptableObject.putProperty(b,"name",name);ScriptableObject.putProperty(b,"author",author);int initialType=declaredBookType==Integer.MIN_VALUE?definition.optInt("bookSourceType"):declaredBookType;ScriptableObject.putProperty(b,"type",initialType);lastBookTypeValue=String.valueOf(initialType);function(b,"setType",a->{String media=bookTypeMedia(arg(a,0));if(!media.isEmpty()){declaredBookMedia=media;try{declaredBookType=Integer.parseInt(arg(a,0).trim().replaceAll("\\.0+$",""));}catch(NumberFormatException ignored){declaredBookType=Integer.MIN_VALUE;}Object shown=declaredBookType==Integer.MIN_VALUE?(Object)arg(a,0):(Object)declaredBookType;ScriptableObject.putProperty(b,"type",shown);lastBookTypeValue=String.valueOf(shown);}return null;});function(b,"getType",a->declaredBookType==Integer.MIN_VALUE?definition.optInt("bookSourceType"):declaredBookType);function(b,"setUseReplaceRule",a->{ScriptableObject.putProperty(b,"useReplaceRule",a.length>0&&Boolean.TRUE.equals(a[0]));return null;});function(b,"getVariable",a->state.get(sourceId,"book."+digest(url,"SHA-256").substring(0,16)+"."+arg(a,0)));function(b,"putVariable",a->{state.put(sourceId,"book."+digest(url,"SHA-256").substring(0,16)+"."+arg(a,0),arg(a,1));return null;});set("book",b);}
        // A data: envelope (gydetail/susan/...) is identity data with no
        // origin: relative refs found inside it (bookUrl /book/1, next-page,
        // toc/chapter links) resolve against the source base, not the
        // envelope. Absolute and data: refs are unaffected by the swap.
        String resolveBase(String url){
            return url!=null&&url.trim().toLowerCase(Locale.ROOT).startsWith("data:")?base:url;
        }
        String absoluteSpec(String baseUrl,String ref)throws Exception {String value=ref.trim();if(value.startsWith("@js:")||value.startsWith("<js>"))value=RuleEvaluator.text(eval(value,current));String[] parts=expandSpecParts(value);return RuntimeHttp.joinSpec(resolveBase(baseUrl),parts[1]==null?parts[0]:parts[0]+","+parts[1]);}
        JSONObject rules(String name){Object o=definition.opt("rule"+name);return o instanceof JSONObject?(JSONObject)o:jsonObject(RuleEvaluator.text(o));}
        String menuKey()throws Exception {return "runtime.menu.v1."+digest(definition.toString(),"SHA-256");}
        String selectionVersion()throws Exception {JSONArray pairs=new JSONArray();for(Map.Entry<String,String> e:new TreeMap<>(selection).entrySet())pairs.put(new JSONArray().put(e.getKey()).put(e.getValue()));return digest(pairs.toString(),"SHA-256");}
        JSONArray displayedMenu()throws Exception {if(renderedMenu!=null)return renderedMenu;JSONObject saved=jsonObject(readState(menuKey()));if(selectionVersion().equals(saved.optString("selection"))&&saved.optJSONArray("items")!=null)return renderedMenu=saved.getJSONArray("items");return menuItems();}
        void saveMenu(JSONArray items)throws Exception {check();writeState(menuKey(),new JSONObject().put("selection",selectionVersion()).put("items",items).toString());}
        JSONArray menuItems()throws Exception {if(renderedMenu!=null)return renderedMenu;return renderedMenu=generateMenu();}
        JSONArray generateMenu()throws Exception {
            Object data=definition.opt("exploreUrl");if(data==null||data==JSONObject.NULL)return new JSONArray();
            if(data instanceof String){String value=((String)data).trim();if(value.startsWith("@js:")||value.startsWith("<js>"))data=eval(value,"");else data=value;}
            if(data instanceof JSONArray)return (JSONArray)data;
            String value=RuleEvaluator.text(data).trim();if(value.isEmpty()||value.equalsIgnoreCase("null")||value.equalsIgnoreCase("undefined"))return new JSONArray();
            // Structure mismatch degrades to line rows instead of failing discovery.
            if(value.startsWith("[")){try{return new JSONArray(MenuJson.escapeLines(value));}catch(Exception ignored){}}
            if(value.startsWith("{")){try{JSONObject root=new JSONObject(MenuJson.escapeLines(value));for(String key:Arrays.asList("items","data","list","exploreItems","children")){JSONArray nested=root.optJSONArray(key);if(nested!=null)return nested;}}catch(Exception ignored){}}
            JSONArray rows=new JSONArray();for(String line:value.split("\\r?\\n|&&")){String text=line.trim();if(text.isEmpty()||text.startsWith("[")||text.startsWith("{")||text.startsWith("]")||text.startsWith("}"))continue;String[] item=text.split("(?:::|：：|:：|：:)",2);String title=item[0].replaceAll("^[\"'\\s]+|[\"',\\s]+$","");if(title.isEmpty())continue;rows.put(new JSONObject().put("title",title).put("url",item.length>1?item[1].trim():""));}return rows;
        }
        void flatten(JSONArray in,List<JSONObject> out){for(int i=0;i<in.length();i++){JSONObject row=in.optJSONObject(i);if(row!=null){out.add(row);JSONArray children=row.optJSONArray("items");if(children!=null)flatten(children,out);}}}
        void displayNames(JSONArray items)throws Exception {List<JSONObject> all=new ArrayList<>();flatten(items,all);for(JSONObject row:all){String view=row.optString("viewName").trim();if(view.isEmpty())continue;try{Object name;if(view.matches("(?s)^'(?:[^'\\\\]|\\\\.)*'$"))name=view.substring(1,view.length()-1);else if(view.matches("(?s)^\"(?:[^\"\\\\]|\\\\.)*\"$"))name=new JSONTokener(view).nextValue();else name=eval(view,row);row.put("displayTitle",RuleEvaluator.text(name));}catch(Exception ignored){row.put("displayTitle",row.optString("title"));}}}
        // Rebuild on every home/explicit action. Categories keep the exact last rendered URL order.
        JSONObject home() throws Exception {
            JSONArray items=menuItems(), classes=new JSONArray();
            List<JSONObject> controls=new ArrayList<>();
            flatten(items,controls);
            readInfo();
            JSONObject visible=new JSONObject();
            for (JSONObject row:controls) {
                String type=row.optString("type"), title=row.optString("title",row.optString("name"));
                if (!Arrays.asList("select","toggle","text","password").contains(type)) continue;
                JSONArray choices=row.optJSONArray("chars");
                String fallback=row.optString("default",choices==null ? "" : choices.optString(0));
                String selected=selection.get(title);
                if (selected==null) selected=row.optString("currentValue",fallback);
                if ("select".equals(type) && choices!=null && choices.length()>0) {
                    boolean valid=false, validDefault=false;
                    for(int i=0;i<choices.length();i++) {
                        valid|=selected.equals(choices.optString(i));
                        validDefault|=fallback.equals(choices.optString(i));
                    }
                    if (!valid) selected=validDefault?fallback:choices.optString(0);
                }
                selection.put(title,selected);
                visible.put(title,selected);
                row.put("currentValue",selected);
            }
            info(Collections.emptyMap());
            displayNames(items);
            saveSelection();
            saveMenu(items);
            JSONObject filters=new JSONObject();
            String section="";
            int linked=0;
            for (JSONObject item:controls) {
                String title=item.optString("title",item.optString("name"));
                if (!linkedItem(item)) {
                    // "——" separators are layout, not a section name: keep the
                    // last meaningful section instead of grouping under symbols.
                    if (!CoverUrls.symbolOnly(title) && item.optString("action").isEmpty() &&
                            !Arrays.asList("select","toggle","text","password","button").contains(item.optString("type"))) section=title.trim();
                    continue;
                }
                // cat:N is the ordinal among ALL linked items (listing resolves
                // it that way), so symbol-only categories still consume one.
                String tid="cat:"+(linked++);
                if (CoverUrls.symbolOnly(title)) continue;
                String own=item.optString("section",section);
                classes.put(new JSONObject().put("type_id",tid).put("type_name",title.trim())
                        .put("section",CoverUrls.symbolOnly(own)?section:own).put("channel","").put("block","分类"));
                JSONArray f=item.optJSONArray("filters");
                if(f!=null) {
                    JSONArray choices=new JSONArray();
                    for(int j=0;j<f.length();j++) {
                        JSONObject d=f.optJSONObject(j);if(d==null)continue;
                        String key=d.optString("key");
                        if(validFilter(key))choices.put(d);
                    }
                    filters.put(tid,choices);
                }
            }
            return new JSONObject().put("class",classes).put("list",new JSONArray()).put("filters",filters)
                    .put("exploreItems",items).put("controlValues",visible);
        }
        boolean validFilter(String key) {
            return key.matches("[\\p{L}\\p{N}_-]+") && !key.equals("page") && !key.equals("key");
        }
        boolean linkedItem(JSONObject item) {
            String url=item.optString("url");
            for(int i=0;i<url.length();i++) if(!Character.isWhitespace(url.charAt(i))&&!Character.isSpaceChar(url.charAt(i)))return true;
            return false;
        }
        void assertAction(String script)throws Exception {List<JSONObject> all=new ArrayList<>();flatten(displayedMenu(),all);for(JSONObject row:all)if(script.equals(row.optString("action")))return;throw new IllegalArgumentException("发现动作已变更，请刷新后重试");}
        JSONObject listing(String op,String id,int page,Map<String,String> filters,String keyword)throws Exception {
            if(page<1||page>10000)throw new IllegalArgumentException("页码无效");String link;JSONObject rule=rules("Search");
            if(op.equals("search")){if(keyword.trim().isEmpty()||keyword.length()>128)throw new IllegalArgumentException("搜索词无效");link=definition.optString("searchUrl");}
            else {List<JSONObject> all=new ArrayList<>();flatten(displayedMenu(),all);List<JSONObject> linked=new ArrayList<>();for(JSONObject row:all)if(linkedItem(row))linked.add(row);if(!id.matches("cat:\\d+"))throw new Failure("list","category_changed");int i=Integer.parseInt(id.substring(4));if(i>=linked.size())throw new Failure("list","category_changed");JSONObject item=linked.get(i);link=item.optString("url");JSONObject exp=rules("Explore");if(!exp.optString("bookList").trim().isEmpty())rule=exp;for(Map.Entry<String,String> f:filters.entrySet()){if(!validFilter(f.getKey()))throw new Failure("list","filter");set(f.getKey(),f.getValue());}}
            if(link.isEmpty())throw new IllegalArgumentException("缺少列表 URL");
            // Paged only when the URL actually templates the page: {{...page...}}
            // or a <,...>/<a,b,c> page list. The bare word "page" in a path or
            // query (e.g. ?pageSize=20) does not paginate by itself.
            boolean paged=link.startsWith("@js:")||link.contains("<,")
                ||Pattern.compile("\\{\\{[^}]*\\bpage\\b[^}]*\\}\\}").matcher(link).find()
                ||Pattern.compile("<[^<>]*,[^<>]*>").matcher(link).find();
            // Filters must reach both globals and infoMap; scripts read either one.
            if(op.equals("category")&&!filters.isEmpty())info(filters);
            set("page",page);set("key",keyword);
            RuntimeHttp.Response response=pageRequest(link);
            if(response.code>=400) throw new Failure("network",response.code<=599?"status_"+response.code:"status");
            currentUrl=response.url;current=response.body;
            // Sources without a page template paginate only via nextPageUrl: walk it
            // sequentially to the requested page, with loop detection. Previously
            // page>1 returned an empty page without ever requesting the next URL.
            if(page>1&&!paged){
                String nextRule=rule.optString("nextPageUrl");
                if(nextRule.trim().isEmpty())return pageResult(new JSONArray(),page,false);
                Set<String> visited=new HashSet<>();visited.add(currentUrl);
                for(int step=2;step<=page;step++){
                    check();set("page",step);
                    String nextRef=rules.string(current,nextRule).trim();
                    if(nextRef.isEmpty()||nextRef.startsWith("#"))return pageResult(new JSONArray(),page,false);
                    String next=absoluteSpec(currentUrl,nextRef);
                    String nextKey=next.split(",\\s*\\{",2)[0];
                    if(!visited.add(nextKey))throw new Failure("list","next_page_loop");
                    response=pageRequest(next);
                    if(response.code>=400) throw new Failure("network",response.code<=599?"status_"+response.code:"status");
                    currentUrl=response.url;current=response.body;
                    // nextKey already recorded this URL; only a redirect to a
                    // different, previously visited URL is a loop.
                    if(!currentUrl.equals(nextKey)&&!visited.add(currentUrl))throw new Failure("list","next_page_loop");
                }
                set("page",page);
            }
            String listRule=rule.optString("bookList").trim();boolean reverseList=listRule.startsWith("-");
            if(reverseList||listRule.startsWith("+"))listRule=listRule.substring(1);
            List<Object> rows=rules.values(current,listRule,true);if(reverseList)Collections.reverse(rows);JSONArray books=new JSONArray();Set<String> seen=new HashSet<>();Object listingInput=current;int badLinks=0;
            for(Object row:rows){check();if(books.length()>=200)break;
                current=row;declaredBookMedia="";declaredBookType=Integer.MIN_VALUE;book("","","");
                String bookUrlRule=rule.optString("bookUrl","href").trim();
                int templateAt=bookUrlRule.indexOf("{{"),scriptAt=bookUrlRule.indexOf("@js:");
                boolean literalTemplate=templateAt>=0&&!bookUrlRule.startsWith("<js>")&&(scriptAt<0||templateAt<scriptAt);
                List<Object> refs=literalTemplate?Collections.<Object>singletonList(urlTemplate(bookUrlRule,row)):rules.values(row,bookUrlRule,false);
                String url=null;boolean invalidLink=false;
                // A chained selector can match both song and artist anchors. URL fields use the first valid value.
                for(Object value:refs){String ref=RuleEvaluator.text(value).trim();if(ref.isEmpty()||ref.startsWith("#"))continue;
                    try {url=absoluteSpec(currentUrl,ref);break;}
                    catch(Failure e){throw e;}
                    catch(IllegalArgumentException invalid){if(!op.equals("category"))throw invalid;invalidLink=true;}}
                if(url==null){if(invalidLink)badLinks++;continue;}
                if(seen.add(url)){JSONObject book=vod(row,rule,url);if(!book.optString("vod_name").isEmpty()){String media=!declaredBookMedia.isEmpty()?declaredBookMedia:declaredMedia(row,rule);if(!media.isEmpty())book.put("contentType",media);
                    // Ordinary books inherit the source kind. An empty override has no effect.
                    if(!media.isEmpty())writeState(mediaKey(url),media);
                    books.put(book);}}}
            if(books.length()==0&&badLinks>0)throw new Failure("list","book_url");
            enrichCovers(books);
            boolean hasNextRule=!rule.optString("nextPageUrl").trim().isEmpty();
            boolean more=books.length()>0&&page<10000&&(paged||hasNextRule);
            if(hasNextRule)more=more&&!rules.string(listingInput,rule.optString("nextPageUrl")).trim().isEmpty();
            JSONObject result=pageResult(books,page,more);
            if(books.length()==0)result.put("msg",(rows.isEmpty()?"列表为空：发现列表结构不匹配，规则未匹配到书目行":"列表为空：规则匹配 "+rows.size()+" 行但无可用书目")+"，坏链接 "+badLinks+"，HTTP "+response.code+"，正文 "+String.valueOf(listingInput).length()+" 字；可刷新发现菜单、换分类或切换书源");
            return result;
        }
        JSONObject pageResult(JSONArray books,int page,boolean more)throws JSONException{return new JSONObject().put("list",books).put("page",page).put("pagecount",page+(more?1:0)).put("limit",Math.max(1,books.length()));}
        String kind(){switch(definition.optInt("bookSourceType")){case 0:return "novel";case 1:return "audio";case 2:return "pics";case 3:return "file";case 4:return "video";default:throw new IllegalArgumentException("未知书源媒体类型");}}
        String rowKind(Object row,JSONObject rule,String url){if(!declaredBookMedia.isEmpty())return declaredBookMedia;String declared=rules.string(row,rule.optString("contentType"));if(declared.isEmpty()&&row instanceof JSONObject)declared=((JSONObject)row).optString("contentType");if(Arrays.asList("audio","video","pics","file","novel").contains(declared))return declared;
            // 下载源（bookSourceType=3）的 .mp4/.mp3 是待下载文件，不误判视频/音频。
            if(definition.optInt("bookSourceType",0)==3)return "file";
            String byExt=chapterMediaByUrl(url);if(!byExt.isEmpty())return byExt;return kind();}
        /** 章节 URL 强扩展名判型（聚合逐章）：只认媒体/文件/图片直链，网页地址返回空走条目类型。 */
        static String chapterMediaByUrl(String url){
            if(url==null)return "";
            String path=RuntimeHttp.splitSpec(url.trim())[0].toLowerCase(Locale.ROOT).split("[?,]",2)[0];
            if(path.matches(".*\\.(mp3|m4a|aac|flac|wav|ogg|oga|opus|weba|ac3)$"))return "audio";
            if(path.matches(".*\\.(mp4|m4v|m3u8|mpd|mkv|webm|avi|mov|ts|m2ts|mpeg|mpg|3gp|flv)$"))return "video";
            if(path.matches(".*\\.(zip|rar|7z|epub|pdf|mobi|azw|azw3|exe|apk)$"))return "file";
            if(path.matches(".*\\.(jpg|jpeg|png|webp|gif|avif|bmp)$"))return "pics";
            return "";
        }
        String mediaKey(String url)throws Exception {return "runtime.media.v1."+digest(url,"SHA-256");}
        String declaredMedia(Object row,JSONObject rule){String value=rules.string(row,rule.optString("contentType"));if(value.isEmpty()&&row instanceof JSONObject)value=((JSONObject)row).optString("contentType");if(Arrays.asList("novel","pics","audio","video","file").contains(value))return value;if(row instanceof JSONObject){String tab=((JSONObject)row).optString("tab").trim();switch(tab){case "漫画":return "pics";case "短剧":case "视频":return "video";case "听书":case "音频":return "audio";case "小说":return "novel";default:break;}}return "";}
        String field(Object row,JSONObject rule,String name){try{String value=rules.string(row,rule.optString(name));return Jsoup.parse(value).text().trim();}catch(RuntimeException e){return "";}}
        String rawField(Object row,JSONObject rule,String name){try{return rules.string(row,rule.optString(name));}catch(RuntimeException e){return "";}}
        static boolean hasHeader(Map<String,String> headers,String name){for(String k:headers.keySet())if(k.equalsIgnoreCase(name)&&!String.valueOf(headers.get(k)).trim().isEmpty())return true;return false;}
        // Archive rich intro carries actions as "label@onclick:script" inside
        // <button>; the plain-text intro must keep the label/emoji and hide the
        // raw script (the action itself stays in actions/detailHtml).
        static String introText(String html){
            if(html==null||html.isEmpty())return "";
            org.jsoup.nodes.Document doc=Jsoup.parse(html);
            for(org.jsoup.nodes.TextNode node:doc.select("button,a,span").textNodes()){
                String text=node.getWholeText();int at=text.indexOf("@onclick:");
                if(at>=0)node.text(text.substring(0,at));
            }
            return doc.text().replaceAll("@onclick:\\S+","").trim();
        }
        // Source scripts throw user-facing diagnoses (未取得正文/正文为空/上游错误码);
        // surface a sanitized short form instead of a generic failure so a blank
        // chapter explains itself. URLs/tokens are stripped.
        static String scriptError(RhinoException e){
            String raw=e.getMessage()==null?"":e.getMessage();
            String msg=raw.replaceAll("https?://\\S+","").replaceAll("[A-Za-z0-9_\\-]{40,}","")
                .replaceAll("\\s+"," ").trim();
            if(msg.length()>120)msg=msg.substring(0,120);
            return msg.isEmpty()?"书源 JavaScript 执行失败":"书源提示："+msg;
        }
        JSONArray htmlActions(String html)throws Exception {JSONArray actions=new JSONArray();for(Element marker:Jsoup.parse(html).select("button,a,span")){String label=marker.ownText();int at=label.indexOf("@onclick:");if(at>=0){String script=label.substring(at+9).trim(),title=label.substring(0,at).trim();if(!script.isEmpty())actions.put(new JSONObject().put("title",title).put("script",script));}}for(Element marker:Jsoup.parse(html).select("a[href],*[onclick],img[src]")){String ref=marker.hasAttr("src")?marker.attr("src"):marker.attr("href"),script=marker.attr("onclick");if(ref.startsWith("javascript:"))script=ref.substring(11);if(ref.contains(",{")){JSONObject meta=RuntimeHttp.parseOptions(ref.substring(ref.indexOf(",{")+1));if(meta!=null&&meta.has("click"))script=meta.optString("click");}if(!script.isEmpty())actions.put(new JSONObject().put("title",marker.text().isEmpty()?marker.attr("alt"):marker.text()).put("script",script));}return actions;}
        /** Run a cover ,{"js":...} resolver (fresh signed URL), bounded. */
        CoverUrls.Parsed resolveCoverJs(CoverUrls.Parsed parsed){
            if(parsed.js.isEmpty()||coverJsResolved>=24||requests>=26)return parsed;
            coverJsResolved++;
            String savedJavaUrl=javaUrlOverride;
            try{
                javaUrlOverride=parsed.url;
                String resolved=RuleEvaluator.text(eval(parsed.js,parsed.url)).trim();
                if(!resolved.isEmpty()){
                    CoverUrls.Parsed again=CoverUrls.parse(resolved);
                    if(!again.url.isEmpty()){
                        Map<String,String> merged=new LinkedHashMap<>(parsed.headers);
                        merged.putAll(again.headers);
                        return new CoverUrls.Parsed(again.url,merged);
                    }
                }
            }catch(Exception ignored){}finally{javaUrlOverride=savedJavaUrl;}
            return parsed;
        }
        /**
         * ruleContent.imageDecode：Archive 语义 result=图片字节数组，返回
         * 解密后字节/新地址。先按字节语义执行（抓图有界：每章 ≤60 张、
         * 单张 ≤2MiB、内嵌总量 ≤6M 字符），无结果再按 URL 变换语义重试
         * （result=图片地址）。任一步失败返回空串，调用方回退原图。
         */
        String decodeImage(String script,String imgUrl,Map<String,String> imgHeaders){
            // 恒等脚本（288 源 起点限免/七猫四合一 imageDecode="result"）：原图即
            // 结果。旧路径逐图抓字节再内嵌 data URI——慢、占章节预算、>1.1MB 图
            // 还要失败回退；直接返回空让调用方保留原图地址，语义等价零请求。
            String bare=script.trim();
            if(bare.equals("result")||bare.equals("result;")||bare.equals("return result")||bare.equals("return result;"))return "";
            if(imageDecodeCount>=60||imageDecodeChars>6_000_000L)return "";
            imageDecodeCount++;
            try{
                byte[] bytes=fetchImageBytes(imgUrl,imgHeaders);
                if(bytes!=null&&bytes.length>0){
                    Object[] arr=new Object[bytes.length];
                    for(int i=0;i<bytes.length;i++)arr[i]=(int)bytes[i];
                    String out=imageDecodeResult(evalRaw(script,cx.newArray(scope,arr),imgUrl));
                    if(!out.isEmpty())return out;
                }
            }catch(Exception ignored){}
            try{
                return imageDecodeResult(evalRaw(script,imgUrl,imgUrl));
            }catch(Exception ignored){return "";}
        }
        /** 解密结果归一：字节数组/base64/data URI/新 URL；不合规返回空串。 */
        String imageDecodeResult(Object value)throws Exception {
            if(value==null||value==Undefined.instance)return "";
            if(value instanceof NativeArray){
                NativeArray a=(NativeArray)value;
                long n=a.getLength();
                if(n<=0||n>1_100_000L)return "";
                byte[] bytes=new byte[(int)n];
                for(int i=0;i<n;i++){
                    Object item=a.get(i,a);
                    if(!(item instanceof Number))return "";
                    bytes[i]=(byte)((Number)item).intValue();
                }
                return embeddedImage(bytes);
            }
            String text=RuleEvaluator.text(value).trim();
            if(text.isEmpty()||text.length()>1_500_000)return "";
            if(text.matches("(?is)data:image/(png|jpeg|jpg|gif|webp|avif);base64,[A-Za-z0-9+/=]+")){
                imageDecodeChars+=text.length();return text;
            }
            if(text.matches("(?is)https?://\\S+"))return RuntimeHttp.checkedUrl(text);
            if(text.length()>=64&&text.matches("[A-Za-z0-9+/=\\s]+")){
                try{return embeddedImage(RuntimeBase64.decode(text.replaceAll("\\s","")));}catch(Exception ignored){return "";}
            }
            return "";
        }
        /** 字节嗅探栅格图魔数后内嵌为 data URI；非图/超限返回空串。 */
        String embeddedImage(byte[] bytes){
            String mime=imageMime(bytes);
            if(mime.isEmpty())return "";
            String uri="data:"+mime+";base64,"+RuntimeBase64.encode(bytes,false);
            if(uri.length()>1_500_000||imageDecodeChars+uri.length()>6_000_000L)return "";
            imageDecodeChars+=uri.length();
            return uri;
        }
        static String imageMime(byte[] b){
            if(b.length>=3&&(b[0]&255)==0xff&&(b[1]&255)==0xd8&&(b[2]&255)==0xff)return "image/jpeg";
            if(b.length>=8&&(b[0]&255)==137&&b[1]==80&&b[2]==78&&b[3]==71)return "image/png";
            if(b.length>=6&&b[0]==71&&b[1]==73&&b[2]==70&&b[3]==56)return "image/gif";
            if(b.length>=12&&b[0]==82&&b[1]==73&&b[2]==70&&b[3]==70&&b[8]==87&&b[9]==69&&b[10]==66&&b[11]==80)return "image/webp";
            if(b.length>=12&&b[4]==102&&b[5]==116&&b[6]==121&&b[7]==112)return "image/avif";
            return "";
        }
        /** 抓图字节供 imageDecode：独立有界通道，不占正文 32 请求额度，仍走 concurrentRate 节流与源 Cookie。 */
        byte[] fetchImageBytes(String imgUrl,Map<String,String> imgHeaders)throws Exception {
            check();throttle();
            Map<String,String> headers=new LinkedHashMap<>(imgHeaders);
            try{headers.putAll(state.headersFor(sourceId,imgUrl));}catch(Exception ignored){}
            String cookie="";try{cookie=state.cookie(sourceId,imgUrl);}catch(Exception ignored){}
            if(!cookie.isEmpty()&&!hasHeader(headers,"Cookie"))headers.put("Cookie",cookie);
            if(headers.keySet().stream().noneMatch(k->k.equalsIgnoreCase("User-Agent")))
                headers.put("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36");
            int remain=clock.remainingMillis(System.nanoTime());
            if(remain<=0)throw new Limit();
            long before=System.nanoTime();
            try{
                RuntimeHttp.Response response=transport.execute(
                    new RuntimeHttp.Request(imgUrl,"GET","","",headers,remain,Collections.emptySet()));
                if(response.code>=400||response.bytes.length==0)return null;
                return response.bytes;
            }finally{clock.transport(before,System.nanoTime());}
        }
        /** eval 的原始结果版：不经 plain() 的 20000 数组上限（图片字节数组），调用方自行有界归一。 */
        Object evalRaw(String script,Object input,String imageUrl)throws Exception {
            check();current=input;set("result",input);set("src",input);set("baseUrl",currentUrl);set("imageUrl",imageUrl);
            if(javaObject!=null){ScriptableObject.putProperty(javaObject,"url",imageUrl);ScriptableObject.putProperty(javaObject,"ruleUrl",ruleUrlValue);}
            String code=script.trim();
            if(code.startsWith("@js:"))code=code.substring(4);
            if(code.startsWith("<js>")&&code.endsWith("</js>"))code=code.substring(4,code.length()-5);
            Object result;
            try{result=cx.evaluateString(scope,code,"source-rule",1,null);}
            catch(RhinoException e){
                if(!isInvalidReturn(e))throw e;
                result=cx.evaluateString(scope,"(function(){"+code+"\n})()","source-rule",1,null);
            }
            check();syncBookType();return result;
        }
        JSONObject vod(Object row,JSONObject rule,String id)throws Exception {
            String title=field(row,rule,"name"),author=field(row,rule,"author"),genre=field(row,rule,"kind"),words=field(row,rule,"wordCount"),introHtml=rawField(row,rule,"intro");
            String cover=rawField(row,rule,"coverUrl");
            String coverDecode=definition.optString("coverDecodeJs").trim();
            if(!cover.trim().isEmpty()&&!coverDecode.isEmpty()){try{Object v=eval(coverDecode,cover);String s=RuleEvaluator.text(v).trim();if(s.matches("(?is)^(https?://|data:image/).*"))cover=s;}catch(Exception ignored){}}
            CoverUrls.Parsed parsed=CoverUrls.parse(cover);
            parsed=resolveCoverJs(parsed);
            if(parsed.url.isEmpty()){
                // Explore/search rules often omit coverUrl (or its selector
                // misses) while the row/detail HTML still carries the cover
                // <img>; Archive parity needs this fallback or covers stay grey.
                String fallback=row instanceof JSONObject?CoverUrls.fallbackFromJson((JSONObject)row)
                    :CoverUrls.fallbackFromHtml(RuleEvaluator.text(row),title);
                if(!fallback.isEmpty())parsed=CoverUrls.parse(fallback);
            }
            String pic="",picHeaders="";
            if(parsed.url.startsWith("data:image/")){
                if(parsed.url.length()<=1_000_000)pic=parsed.url;
            }else if(!parsed.url.isEmpty()){
                try{pic=RuntimeHttp.join(currentUrl,parsed.url);}catch(IllegalArgumentException ignored){try{pic=RuntimeHttp.join(base,parsed.url);}catch(IllegalArgumentException ignored2){}}
                if(!pic.isEmpty())picHeaders=coverHeaders(pic,parsed.headers);
            }
            JSONObject out=new JSONObject().put("vod_id",id).put("vod_name",title).put("vod_actor",author).put("vod_author",author).put("vod_pic",pic).put("type_name",genre).put("vod_content",introText(introHtml)).put("detailHtml",introHtml).put("actions",htmlActions(introHtml)).put("vod_remarks",genre+(words.isEmpty()?"":" · "+words)).put("wordCount",words).put("vod_latest",field(row,rule,"lastChapter")).put("updateTime",field(row,rule,"updateTime")).put("contentType",rowKind(row,rule,id));
            if(!picHeaders.isEmpty())out.put("vod_pic_headers",picHeaders);
            return out;
        }
        /**
         * Per-cover request headers as JSON for the image layer. Archive sends
         * the source header map plus Referer=bookSourceUrl with every cover;
         * image CDNs commonly check that Referer (same-origin guessing fails
         * when the CDN host differs from the source host). Only Referer/UA are
         * inherited from the source header, and explicit @headers lose
         * Cookie/Authorization when the cover host is not the source host.
         */
        String coverHeaders(String pic,Map<String,String> explicit){
            Map<String,String> headers=new LinkedHashMap<>();
            String pageOrigin=null,sourceOrigin=null,picOrigin=null;
            try{pageOrigin=RuntimeHttp.origin(currentUrl);}catch(Exception ignored){}
            try{sourceOrigin=RuntimeHttp.origin(base);}catch(Exception ignored){}
            try{picOrigin=RuntimeHttp.origin(pic);}catch(Exception ignored){}
            String fallbackReferer=pageOrigin!=null?pageOrigin+"/":sourceOrigin!=null?sourceOrigin+"/":null;
            String referer=fallbackReferer;
            boolean sourceDeclared=false;
            // header may be a JS form (@js:/<js> returning a JSON map); the
            // cached/guarded helper keeps its Referer/UA reaching covers
            // without re-running (or recursing into) the script per cover.
            String rawHeader;
            try{rawHeader=sourceHeaderText();}
            catch(Exception ignored){rawHeader="";}
            if(rawHeader.startsWith("{")){
                for(Map.Entry<String,String> e:RuntimeHttp.headers(headerObject(rawHeader)).entrySet()){
                    if(e.getKey().equalsIgnoreCase("Referer")&&!e.getValue().trim().isEmpty()){
                        String cleaned=CoverUrls.cleanReferer(e.getValue(),fallbackReferer);
                        if(cleaned!=null){referer=cleaned;sourceDeclared=true;}
                    }
                    if(e.getKey().equalsIgnoreCase("User-Agent")&&!e.getValue().trim().isEmpty()){
                        headers.put("User-Agent",e.getValue().trim());sourceDeclared=true;
                    }
                }
            }
            if(referer!=null)headers.put("Referer",referer);
            boolean crossHost=picOrigin!=null&&!picOrigin.equals(pageOrigin)&&!picOrigin.equals(sourceOrigin);
            for(Map.Entry<String,String> e:explicit.entrySet()){
                if(crossHost&&(e.getKey().equalsIgnoreCase("Cookie")||e.getKey().equalsIgnoreCase("Authorization")))continue;
                // Canonicalise Referer/UA keys: a lowercase duplicate next to
                // the inherited one would race in the image layer.
                if(e.getKey().equalsIgnoreCase("Referer")){
                    String cleaned=CoverUrls.cleanReferer(e.getValue(),fallbackReferer);
                    if(cleaned!=null)headers.put("Referer",cleaned);
                }else if(e.getKey().equalsIgnoreCase("User-Agent")){
                    if(!e.getValue().trim().isEmpty())headers.put("User-Agent",e.getValue().trim());
                }else headers.put(e.getKey(),e.getValue());
            }
            // Same-origin covers need no help only when nothing was declared:
            // a source-declared Referer/UA is exactly what same-origin
            // anti-hotlink checks, and the interceptor cannot guess it.
            if(explicit.isEmpty()&&!sourceDeclared&&picOrigin!=null&&picOrigin.equals(pageOrigin))return "";
            return headers.isEmpty()?"":new JSONObject(headers).toString();
        }
        /**
         * Some explore/search lists carry no cover at all (no coverUrl rule and
         * no <img> in the row, e.g. MacCMS text lists) while the detail page
         * has one. Fill those from the detail page, bounded: process cache
         * first, at most the remaining request budget, 12s soft deadline, and
         * a failed detail never fails the listing.
         */
        void enrichCovers(JSONArray books)throws Exception {
            JSONObject info=rules("BookInfo");
            if(info.length()==0)return;
            long deadline=System.nanoTime()+12_000_000_000L;
            String savedUrl=currentUrl;Object savedCurrent=current;
            try{
                for(int i=0;i<books.length();i++){
                    JSONObject book=books.optJSONObject(i);
                    if(book==null||!book.optString("vod_pic").isEmpty())continue;
                    String id=book.optString("vod_id");
                    if(id.isEmpty()||id.startsWith("data:")||id.startsWith("javascript:"))continue;
                    String cacheKey=sourceId+"\u0000"+id;
                    String[] cached=COVER_CACHE.get(cacheKey);
                    if(cached!=null){
                        if(!cached[0].isEmpty()){book.put("vod_pic",cached[0]);
                            if(!cached[1].isEmpty())book.put("vod_pic_headers",cached[1]);}
                        continue;
                    }
                    if(requests>=30||System.nanoTime()>deadline)break;
                    String pic="",headers="";
                    try{
                        RuntimeHttp.Response detail=request(id,"","",null);
                        if(detail.code<400){
                            currentUrl=detail.url;current=detail.body;
                            CoverUrls.Parsed parsed=resolveCoverJs(CoverUrls.parse(rawField(detail.body,info,"coverUrl")));
                            if(parsed.url.isEmpty()){
                                String fallback=CoverUrls.fallbackFromHtml(detail.body,book.optString("vod_name"));
                                if(!fallback.isEmpty())parsed=CoverUrls.parse(fallback);
                            }
                            if(parsed.url.startsWith("data:image/")){
                                if(parsed.url.length()<=1_000_000)pic=parsed.url;
                            }else if(!parsed.url.isEmpty()){
                                pic=RuntimeHttp.join(detail.url,parsed.url);
                                headers=coverHeaders(pic,parsed.headers);
                            }
                        }
                    }catch(InterruptedException e){throw e;}
                    catch(Exception ignored){ }
                    finally{currentUrl=savedUrl;current=savedCurrent;}
                    if(COVER_CACHE.size()>2000)COVER_CACHE.clear();
                    COVER_CACHE.put(cacheKey,new String[]{pic,headers});
                    if(!pic.isEmpty()){book.put("vod_pic",pic);
                        if(!headers.isEmpty())book.put("vod_pic_headers",headers);}
                }
            }finally{currentUrl=savedUrl;current=savedCurrent;}
        }
        // 详情/目录拆分：infoOnly=true 只跑 ruleBookInfo 拿详情（目录挂不连坐详情），
        // false 为目录段（详情字段+章节，兼容旧 detail 融合调用与换源）。
        JSONObject detail(String bid,boolean infoOnly)throws Exception {
            bid=absoluteSpec(base,bid);declaredBookMedia="";declaredBookType=Integer.MIN_VALUE;book(bid,"","");JSONObject info=rules("BookInfo"),toc=rules("Toc");String init=info.optString("init"),startUrl=bid;Object early=null;
            if((init.startsWith("<js>")||init.startsWith("@js:"))&&!init.contains("result")){List<Object> values=rules.values("",init,true);if(!values.isEmpty())early=values.get(0);if(early instanceof String&&((String)early).matches("(?is)^https?://.*"))startUrl=(String)early;}
            RuntimeHttp.Response response=pageRequest(startUrl);currentUrl=response.url;current=response.body;Object node=current,originalDetail=current;
            if(!init.isEmpty()&&early==null){List<Object> initial=rules.values(node,init,true);if(!initial.isEmpty()){Object value=initial.get(0);if(value instanceof String&&((String)value).matches("(?is)^https?://.*")){response=pageRequest((String)value);currentUrl=response.url;node=response.body;originalDetail=response.body;}else node=value;}}
            JSONObject book=vod(node,info,bid);String bookMedia=!declaredBookMedia.isEmpty()?declaredBookMedia:declaredMedia(node,info);if(bookMedia.isEmpty())bookMedia=state.get(sourceId,mediaKey(bid));if(!Arrays.asList("novel","pics","audio","video","file").contains(bookMedia))bookMedia="";if(!bookMedia.isEmpty())book.put("contentType",bookMedia);book(bid,book.optString("vod_name"),book.optString("vod_actor"));
            if(infoOnly){book.put("vod_play_from","").put("vod_play_url","");return new JSONObject().put("list",new JSONArray().put(book));}
            String tocRule=info.optString("tocUrl").trim();current=node;
            String preUpdate=toc.optString("preUpdateJs").trim();
            if(!preUpdate.isEmpty()&&!preUpdate.equals("{{}}")){try{Object v=eval(preUpdate,node);String s=RuleEvaluator.text(v).trim();if(s.matches("(?is)^https?://.*"))tocRefOverride=s;}catch(Exception ignored){}}
            // A tocUrl containing {{...}} is a URL template, not a selector:
            // expand it and use the result directly when it looks like a URL.
            String tocRef;
            if(!tocRefOverride.isEmpty())tocRef=tocRefOverride;
            else if(tocRule.isEmpty())tocRef="";
            else if(tocRule.startsWith("@js:")||tocRule.startsWith("<js>"))tocRef=rules.string(node,tocRule);
            else if(tocRule.contains("{{"))tocRef=urlTemplate(tocRule,node);
            else if(tocRule.matches("(?is)^(https?://|/|\\.\\.?/|data:).*"))tocRef=tocRule;
            else tocRef=rules.string(node,tocRule);
            String start=tocRef.isEmpty()?currentUrl:RuntimeHttp.joinSpec(resolveBase(currentUrl),tocRef.trim());
            Map<String,String> chapters=new LinkedHashMap<>();Set<String> seen=new HashSet<>();Deque<String> todo=new ArrayDeque<>();todo.add(start);String selector=toc.optString("chapterList");if(selector.isEmpty())throw new IllegalArgumentException("缺少目录规则");boolean reverse=selector.startsWith("-");if(selector.startsWith("-")||selector.startsWith("+"))selector=selector.substring(1);
            while(!todo.isEmpty()){check();String url=todo.remove();if(!seen.add(url))continue;if(seen.size()>16)throw new IllegalArgumentException("目录分页过多");Object doc;if(url.equals(response.url)&&seen.size()==1)doc=tocRef.isEmpty()?originalDetail:node;else{RuntimeHttp.Response r=pageRequest(url);currentUrl=r.url;doc=r.body;}currentUrl=url;
                for(Object row:rules.values(doc,selector,true)){if(truth(rules.string(row,toc.optString("isVolume"))))continue;String title=rules.string(row,toc.optString("chapterName","text")),ref=rules.string(row,toc.optString("chapterUrl","href"));
                    String formatJs=toc.optString("formatJs").trim();
                    if(!formatJs.isEmpty()&&!title.isEmpty()){try{set("title",title);set("index",chapters.size()+1);Object v=eval(formatJs,row);String s=RuleEvaluator.text(v).trim();if(!s.isEmpty()&&s.length()<300)title=s;}catch(Exception ignored){}}
                    if(truth(rules.string(row,toc.optString("isVip")))||truth(rules.string(row,toc.optString("isPay"))))title=title+" [VIP]";if(title.isEmpty()||ref.isEmpty()||ref.startsWith("#")||ref.startsWith("javascript:"))continue;chapters.putIfAbsent(absoluteSpec(url,ref),title);if(chapters.size()>30000)throw new IllegalArgumentException("目录过大");}
                for(Object ref:rules.values(doc,toc.optString("nextTocUrl"),false)){String text=RuleEvaluator.text(ref).trim();if(text.isEmpty()||text.startsWith("#"))continue;String next=absoluteSpec(url,text);if(!seen.contains(next))todo.add(next);}
            }
            // chapterList rules may re-declare the type (video episodes);
            // it must reach the chapter tokens so playback uses video logic.
            if(!declaredBookMedia.isEmpty()){bookMedia=declaredBookMedia;book.put("contentType",bookMedia);writeState(mediaKey(bid),bookMedia);}
            if(chapters.isEmpty())throw new IllegalArgumentException("未识别到可公开阅读的章节");List<Map.Entry<String,String>> ordered=new ArrayList<>(chapters.entrySet());if(reverse)Collections.reverse(ordered);List<String> entries=new ArrayList<>();int length=0;
            for(int i=0;i<ordered.size();i++){Map.Entry<String,String> e=ordered.get(i);String title=e.getValue().replace('$','＄').replace('#','＃');// 聚合逐章判型：章节直链强扩展名覆盖条目类型写入 token，网页型章节沿用条目类型；下载源整源 file 不被 .mp4 章节翻成视频。
            String chapterMedia=bookMedia;if(chapterMedia.isEmpty()&&definition.optInt("bookSourceType",0)==3)chapterMedia="file";if(!"file".equals(chapterMedia)){String byUrl=chapterMediaByUrl(e.getKey());if(!byUrl.isEmpty())chapterMedia=byUrl;}
            String token=token(bid,e.getKey(),e.getValue(),i+1<ordered.size()?ordered.get(i+1).getKey():"",chapterMedia);String entry=title+"$"+token;length+=entry.length();if(length>16*1024*1024)throw new IllegalArgumentException("目录过大");entries.add(entry);}
            book.put("vod_play_from","正文").put("vod_play_url",RuntimeText.join("#",entries));return new JSONObject().put("list",new JSONArray().put(book));
        }
        JSONObject mediaResult(String spec,String media,JSONObject rule)throws Exception {
            String[] specParts=RuntimeHttp.splitSpec(spec);String url=specParts[0];
            JSONObject options=specParts[1]==null?new JSONObject():new JSONObject(specParts[1]);
            url=RuntimeHttp.checkedUrl(url);
            String method=options.optString("method","GET");if(!method.equalsIgnoreCase("GET")||!options.optString("body").isEmpty())throw new IllegalArgumentException("播放器尚不支持媒体 POST 请求");
            Map<String,String> headers=new LinkedHashMap<>();String baseOrigin=null;try{baseOrigin=RuntimeHttp.origin(base);}catch(Exception ignored){}if(baseOrigin!=null&&baseOrigin.equals(RuntimeHttp.origin(url))){try{headers.putAll(RuntimeHttp.headers(headerObject(sourceHeaderText())));}catch(Exception ignored){}}headers.putAll(RuntimeHttp.headers(options.optJSONObject("headers")!=null?options.optJSONObject("headers"):options.optJSONObject("header")));headers.putAll(state.headersFor(sourceId,url));String scopedCookie=state.cookie(sourceId,url);if(!scopedCookie.isEmpty()&&!hasHeader(headers,"Cookie"))headers.put("Cookie",scopedCookie);
            String format=options.optString("format",options.optString("mimeType",options.optString("type")));if(format.isEmpty())format=rule.optString("format");if(format.equalsIgnoreCase("m3u8")||format.equalsIgnoreCase("hls"))format="application/vnd.apple.mpegurl";if(format.equalsIgnoreCase("mpd")||format.equalsIgnoreCase("dash"))format="application/dash+xml";
            JSONObject out=new JSONObject().put("url",url).put("parse",0).put("contentType",media).put("header",new JSONObject(headers));if(!format.isEmpty())out.put("format",format);String sub=options.optString("subContent",options.optString("subtitle"));if(sub.isEmpty()&&!rule.optString("subContent").isEmpty())sub=rules.string(current,rule.optString("subContent"));if(!sub.isEmpty()){out.put("subContent",sub);if(sub.matches("(?is)^https?://.*"))out.put("subtitle",RuntimeHttp.checkedUrl(sub));}return out;
        }
        JSONArray parseToken(String token)throws Exception {if(!token.matches("[A-Za-z0-9_-]{1,8192}"))throw new IllegalArgumentException("章节标识无效");JSONArray a=new JSONArray(new String(RuntimeBase64.decode(token),Charset.forName("UTF-8")));if((a.length()!=3&&a.length()!=4&&a.length()!=5)||!a.optString(0).matches("[a-f0-9]{16}")||(a.length()==5&&!Arrays.asList("novel","pics","audio","video","file").contains(a.optString(4))))throw new IllegalArgumentException("章节标识无效");return a;}
        // Identity content rules return the chapter URL/body itself; for media
        // chapters the link is already direct, so do not pre-fetch the page.
        static boolean identityContentRule(String rule){
            String v=rule==null?"":rule.trim();
            if(v.startsWith("@js:"))v=v.substring(4).trim();
            else if(v.startsWith("<js>")&&v.endsWith("</js>"))v=v.substring(4,v.length()-5).trim();
            v=v.replaceAll(";+$","").trim();
            return v.equals("baseUrl")||v.equals("result")||v.equals("chapterUrl")||v.equals("url");
        }
        JSONObject content(String token,String bid,String nextToken)throws Exception {
            JSONArray t=parseToken(token);String checksum=t.getString(0),link=RuntimeHttp.joinSpec(base,t.getString(1)),title=t.getString(2);boolean boundary=t.length()>=4;
            if(!bid.isEmpty()&&!digest(bid,"SHA-256").substring(0,16).equals(checksum))throw new IllegalArgumentException("章节不属于当前书籍");if(boundary&&!t.optString(3).isEmpty())stopUrls.add(RuntimeHttp.joinSpec(link,t.getString(3)));
            if(!nextToken.isEmpty()){JSONArray n=parseToken(nextToken);if(!n.getString(0).equals(checksum))throw new IllegalArgumentException("分页边界不属于当前书籍");if(!n.getString(1).equals(link)){stopUrls.add(RuntimeHttp.joinSpec(base,n.getString(1)));boundary=true;}}
            if(stopUrls.contains(link))throw new IllegalArgumentException("章节分页边界无效");set("chapter",new JSONObject().put("title",title).put("url",link));book(bid,"","");JSONObject r=rules("Content");String media=declaredMedia(null,r);if(media.isEmpty())media=t.length()==5?t.getString(4):rowKind(null,r,link);
            // 逐章复判：旧 token/条目类型与本章直链强扩展名冲突时以本章为准（聚合混排、下载文件不误判视频）；file 声明不被扩展名翻案。
            if(definition.optInt("bookSourceType",0)==3)media="file";
            if(!"file".equals(media)){String byUrl=chapterMediaByUrl(link);if(!byUrl.isEmpty()&&!byUrl.equals(media)&&(!"pics".equals(media)||"audio".equals(byUrl)||"video".equals(byUrl)||"file".equals(byUrl)))media=byUrl;}
            // sourceRegex hit: the chapter URL is already the direct link.
            String sourceRegex=r.optString("sourceRegex").trim();
            if(!sourceRegex.isEmpty()){
                boolean hit=false;
                try{hit=Pattern.compile(sourceRegex).matcher(RuntimeHttp.splitSpec(link)[0]).find();}
                catch(Exception ignored){}
                if(hit){
                    if(media.equals("audio")||media.equals("video")||media.equals("file"))
                        return mediaResult(absoluteSpec(currentUrl,link),media,r);
                    String[] linkParts=RuntimeHttp.splitSpec(link);
                    JSONObject direct=new JSONObject().put("url",linkParts[0]).put("contentType",media)
                        .put("parse",0).put("html","").put("actions",new JSONArray());
                    if(linkParts[1]!=null){
                        JSONObject linkOptions=new JSONObject(linkParts[1]);
                        Map<String,String> directHeaders=RuntimeHttp.headers(
                            linkOptions.optJSONObject("headers")!=null?linkOptions.optJSONObject("headers")
                            :linkOptions.optJSONObject("header"));
                        if(!directHeaders.isEmpty())direct.put("header",new JSONObject(directHeaders));
                    }
                    return direct;
                }
            }
            if(media.equals("file"))throw new IllegalArgumentException("此章节是下载文件，文件阅读尚未适配");
            if(media.equals("audio")||media.equals("video")){String target=link;boolean directMedia=link.toLowerCase(Locale.ROOT).split("[?,]",2)[0].matches(".*\\.(mp3|m4a|aac|flac|wav|ogg|opus|mp4|m3u8|mpd|mkv|webm)$");if(!directMedia&&!identityContentRule(r.optString("content"))&&!r.optString("content").isEmpty()){RuntimeHttp.Response loaded=pageRequest(link);currentUrl=loaded.url;target=rules.string(loaded.body,r.optString("content"));}target=absoluteSpec(currentUrl,target);return mediaResult(target,media,r);}if(media.equals("pics")&&"pics".equals(chapterMediaByUrl(link))){// 漫画直链章：章节地址本身就是图片，不抓网页解析；imageDecode 同样执行。
            String imgUrl=RuntimeHttp.splitSpec(absoluteSpec(currentUrl,link))[0];String decode=r.optString("imageDecode").trim();Map<String,String> imgHeaders=new LinkedHashMap<>();try{imgHeaders.put("Referer",RuntimeHttp.origin(currentUrl)+"/");}catch(Exception ignored){}if(!decode.isEmpty()&&decode.length()<=100_000){String decoded=decodeImage(decode,imgUrl,imgHeaders);if(!decoded.isEmpty()){imgUrl=decoded;if(decoded.startsWith("data:image/"))imgHeaders.clear();}}JSONObject direct=new JSONObject().put("url","pics://"+new JSONArray().put(imgUrl)).put("contentType","pics").put("parse",0).put("html","").put("actions",new JSONArray()).put("header",new JSONObject(imgHeaders)).put("picsHeaders",new JSONArray().put(new JSONObject(imgHeaders)));return direct;}Deque<String> todo=new ArrayDeque<>();Set<String> seen=new HashSet<>();todo.add(link);List<String> text=new ArrayList<>(),htmlParts=new ArrayList<>();JSONArray actions=new JSONArray();Set<String> images=new LinkedHashSet<>();Map<String,JSONObject> imageHeaders=new LinkedHashMap<>();int length=0;
            while(!todo.isEmpty()){check();String url=todo.remove();if(stopUrls.contains(url)||!seen.add(url))continue;if(seen.size()>16)throw new IllegalArgumentException("正文分页过多");RuntimeHttp.Response response=pageRequest(url);currentUrl=response.url;if(stopUrls.contains(currentUrl))continue;Object doc=response.body;
                if(seen.size()==1&&!r.optString("title").isEmpty()){String value=rules.string(doc,r.optString("title"));if(!value.isEmpty())title=value;}
                for(Object v:rules.values(doc,r.optString("content"),false)){String value=RuleEvaluator.text(v);if(media.equals("pics")){
                        List<String> refs=new ArrayList<>();
                        if(value.contains("<img"))for(Element e:Jsoup.parse(value).select("img")){
                            String ref=e.attr("data-src");
                            if(ref.trim().isEmpty())ref=e.attr("src");
                            if(ref.trim().isEmpty())ref=e.attr("data-original");
                            refs.add(ref);
                        }else refs.addAll(Arrays.asList(value.split("\\r?\\n")));
                        String imageDecode=r.optString("imageDecode").trim();
                        for(String rawRef:refs){
                            String ref=rawRef.trim();
                            if(ref.isEmpty())continue;
                            // 内嵌图（源直接给 data:image）有界放行；其它 data: 仍丢弃。
                            if(ref.toLowerCase(Locale.ROOT).startsWith("data:")){
                                if(ref.length()<=1_500_000&&ref.matches("(?is)data:image/(png|jpeg|jpg|gif|webp|avif);base64,[A-Za-z0-9+/=]+")
                                    &&images.add(ref))imageHeaders.put(ref,new JSONObject());
                                continue;
                            }
                            // img src may embed ,{"headers":{...}}: split with
                            // joinSpec so headers travel with the pics result
                            // instead of being encoded into the image URL.
                            String[] imgParts=RuntimeHttp.splitSpec(RuntimeHttp.joinSpec(resolveBase(currentUrl),ref));
                            String imgUrl=imgParts[0];
                            Map<String,String> imgHeaders=new LinkedHashMap<>();
                            if(imgParts[1]!=null){
                                JSONObject imgOptions=new JSONObject(imgParts[1]);
                                imgHeaders.putAll(RuntimeHttp.headers(
                                    imgOptions.optJSONObject("headers")!=null?imgOptions.optJSONObject("headers")
                                    :imgOptions.optJSONObject("header")));
                            }
                            if(!hasHeader(imgHeaders,"Referer")){
                                try{imgHeaders.put("Referer",RuntimeHttp.origin(currentUrl)+"/");}
                                catch(Exception ignored){}
                            }
                            // ruleContent.imageDecode 执行（漫画图解密钩子）：
                            // 有界尝试，失败回退原图 URL，绝不拖垮整章。
                            if(!imageDecode.isEmpty()&&imageDecode.length()<=100_000){
                                String decoded=decodeImage(imageDecode,imgUrl,imgHeaders);
                                if(!decoded.isEmpty()){
                                    imgUrl=decoded;
                                    if(decoded.startsWith("data:image/"))imgHeaders=new LinkedHashMap<>();
                                }
                            }
                            if(images.add(imgUrl))imageHeaders.put(imgUrl,new JSONObject(imgHeaders));
                        }
                        if(images.size()>300)throw new IllegalArgumentException("本章图片过多");
                    }
                    else {htmlParts.add(value);for(Element marker:Jsoup.parse(value).select("img[src],a[href]")){String ref=marker.hasAttr("src")?marker.attr("src"):marker.attr("href");if(ref.contains(",{")){JSONObject meta=RuntimeHttp.parseOptions(ref.substring(ref.indexOf(",{")+1));if(meta!=null&&meta.has("click"))actions.put(new JSONObject().put("type","script").put("script",meta.optString("click")).put("image",ref.substring(0,ref.indexOf(",{"))));}else if(ref.startsWith("javascript:"))actions.put(new JSONObject().put("type","script").put("script",ref.substring(11)).put("title",marker.text()));}String plain=Jsoup.parse(value.replaceAll("(?i)<br\\s*/?>","\n").replaceAll("(?i)</p>","\n")).wholeText().trim();length+=plain.length();if(length>RuntimeHttp.MAX_BODY)throw new IllegalArgumentException("本章正文过长");if(!plain.isEmpty())text.add(plain);}}
                for(Object v:rules.values(doc,r.optString("nextContentUrl"),false)){String ref=RuleEvaluator.text(v).trim();if(ref.isEmpty()||ref.startsWith("#"))continue;String next=absoluteSpec(currentUrl,ref);if(seen.contains(next)||stopUrls.contains(next))continue;if(!boundary)throw new IllegalArgumentException("旧章节缺少分页边界，请刷新目录");todo.add(next);}
            }
            for(int i=0;i<events.length();i++){JSONObject ev=events.optJSONObject(i);if(ev!=null&&ev.optString("type").equals("openVideoPlayer"))return mediaResult(absoluteSpec(currentUrl,ev.optString("url")),"video",r);}
            String uri;if(!images.isEmpty())uri="pics://"+new JSONArray(images);else if(!text.isEmpty()){String result=RuntimeText.join("\n",text),replace=r.optString("replaceRegex");if(!replace.isEmpty()){String[] p=replace.split("##",-1);int i=p[0].isEmpty()?1:0;if(i<p.length&&!p[i].isEmpty())result=result.replaceAll(p[i],i+1<p.length?p[i+1]:"");}if(result.trim().isEmpty())throw new IllegalArgumentException("本章没有可读正文");uri="novel://"+new JSONObject().put("title",title).put("content",result);}else throw new IllegalArgumentException("本章没有可读正文：规则提取文本 0 字、富文本 "+RuntimeText.join("\n",htmlParts).length()+" 字；可能是付费/登录章节、正文已下架或正文规则不匹配，请刷新目录后重试或换源");JSONObject result=new JSONObject().put("url",uri).put("contentType",media).put("parse",0).put("html",RuntimeText.join("\n",htmlParts)).put("actions",actions);
            if(!images.isEmpty()){
                JSONArray picsHeaders=new JSONArray();
                JSONObject mergedHeaders=new JSONObject();
                for(String image:images){
                    JSONObject headers=imageHeaders.get(image);
                    picsHeaders.put(headers==null?new JSONObject():headers);
                    if(headers!=null)for(Iterator<String> i=headers.keys();i.hasNext();){
                        String key=i.next();
                        if(!mergedHeaders.has(key))mergedHeaders.put(key,headers.optString(key));
                    }
                }
                result.put("header",mergedHeaders).put("picsHeaders",picsHeaders);
            }
            return result;
        }
    }
    static boolean truth(String s){return !s.isEmpty()&&!s.equals("0")&&!s.equalsIgnoreCase("false");}
    static String digest(String value,String algorithm)throws Exception {byte[] bytes=MessageDigest.getInstance(algorithm).digest(value.getBytes(Charset.forName("UTF-8")));StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}
    static String token(String bid,String url,String title,String next)throws Exception {JSONArray row=new JSONArray().put(digest(bid,"SHA-256").substring(0,16)).put(url).put(title).put(next);return RuntimeBase64.encode(row.toString().getBytes(Charset.forName("UTF-8")),true);}
    /** Fifth field carries item media; the historical 3/4-field decoder remains accepted. */
    static String token(String bid,String url,String title,String next,String media)throws Exception {
        if(media==null||media.isEmpty())return token(bid,url,title,next);
        if(!Arrays.asList("novel","pics","audio","video","file").contains(media))throw new IllegalArgumentException("未知书源媒体类型");
        JSONArray row=new JSONArray().put(digest(bid,"SHA-256").substring(0,16)).put(url).put(title).put(next).put(media);
        return RuntimeBase64.encode(row.toString().getBytes(Charset.forName("UTF-8")),true);
    }
}
