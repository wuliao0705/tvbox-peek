package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONObject;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

/** No network or resource files. Every reply and every marker is synthetic. */
public final class LegadoLoginCheckResponse7df5Test {
    private static final String BASE="https://fixture.invalid/";
    private static final String BODY="<a href='one'>SAMPLE</a>";
    private final RuntimeState.Memory memory=new RuntimeState.Memory();
    private int calls;

    private JSONObject source(Object script) throws Exception {
        return new JSONObject().put("bookSourceUrl",BASE).put("loginCheckJs",script)
                .put("searchUrl","/search").put("exploreUrl","Samples::/list")
                .put("ruleSearch",new JSONObject().put("bookList","a").put("bookUrl","href").put("name","text"));
    }
    private LegadoRuntime runtime(JSONObject source,int code) throws Exception {
        return new LegadoRuntime("local",source.toString(),memory,request->{
            calls++;
            return new RuntimeHttp.Response(BASE+"final/path?tag=URL_MARK",code,BODY,
                    Collections.singletonMap("X-Fixture",Arrays.asList("HEADER_MARK","second")));
        });
    }
    private JSONObject search(LegadoRuntime runtime) throws Exception {
        return runtime.call("search","",1,Collections.emptyMap(),"sample","","");
    }
    private LegadoRuntime.Failure expect(String stage,String code,org.junit.function.ThrowingRunnable work) {
        LegadoRuntime.Failure error=assertThrows(LegadoRuntime.Failure.class,work);
        assertEquals(stage,error.stage);
        assertEquals(code,error.code);
        assertNull(error.getCause());
        for(String marker:Arrays.asList("fixture.invalid","URL_MARK","HEADER_MARK","AUTH_SECRET_FIXTURE","SAMPLE","RULE_MARK"))
            assertFalse(error.toString().contains(marker));
        return error;
    }
    @Test public void falseStopsParsingWithManualLoginHint() throws Exception {
        LegadoRuntime.Failure error=expect("login","login_required",()->search(runtime(source("false"),200)));
        assertTrue(error.getMessage().contains("登录设置"));
        assertEquals(1,calls);
    }
    @Test public void standardResponseMethodsAcceptTheOriginalResponseObject() throws Exception {
        String script="(function(a){return a.url()==='"+BASE+"final/path?tag=URL_MARK'&&a.code()===200&&a.body().indexOf('SAMPLE')>=0&&a.header('x-fixture').indexOf('HEADER_MARK')>=0?a:false})(result)";
        assertEquals("SAMPLE",search(runtime(source(script),200)).getJSONArray("list").getJSONObject(0).getString("vod_name"));
        assertEquals(1,calls);
    }
    @Test public void trueAndExactBodyAreExplicitSupportedSuccessValues() throws Exception {
        for(String script:new String[]{"true","result.body()"})
            assertEquals("SAMPLE",search(runtime(source(script),200)).getJSONArray("list").getJSONObject(0).getString("vod_name"));
    }
    @Test public void malformedCheckFailsWithoutLeakingScriptOrResponse() throws Exception {
        LegadoRuntime.Failure error=expect("login","check_failed",()->search(runtime(source("throw new Error('RULE_MARK')"),200)));
        assertTrue(error.getMessage().contains("检查"));
        assertEquals(1,calls);
    }
    @Test public void sourceStateAndLibraryAreAvailableWithoutCallingLogin() throws Exception {
        JSONObject config=source("@js: if (!observed(result)) throw Error('RULE_MARK'); source.put('probe', 'seen'); result")
                .put("jsLib","function observed(r){return source.get('mode')==='observe' && r.url()===baseUrl && r.body().includes('SAMPLE');}")
                .put("loginUrl","@js:source.put('unexpected','yes')");
        memory.put("local","mode","observe");
        assertEquals(1,search(runtime(config,200)).getJSONArray("list").length());
        assertEquals("seen",memory.get("local","probe"));
        assertEquals("",memory.get("other","probe"));
        assertEquals("",memory.get("local","unexpected"));
        assertEquals("",memory.loginHeaders("local"));
        assertEquals("",memory.loginInfo("local"));
        assertEquals("",memory.cookie("local",BASE));
        assertEquals(1,calls);
    }
    @Test public void helperReadsOneSyntheticReplyWithoutReenteringTheCheck() throws Exception {
        String script="<js>source.put('count',String(Number(source.get('count'))+1)); "
                +"if(java.connect('/extra').code()!==200) throw Error('RULE_MARK'); result</js>";
        assertEquals(1,search(runtime(source(script),200)).getJSONArray("list").length());
        assertEquals(2,calls);
        assertEquals("1",memory.get("local","count"));
    }
    @Test public void invalidStatusCanBeClearedWithinThisSourceOnly() throws Exception {
        memory.putLoginHeader("local","{\"X-Fixture\":\"stale\"}");
        memory.putLoginHeader("other","{\"X-Fixture\":\"untouched\"}");
        String script="if(source.getLoginHeaderMap()['X-Fixture']!=='stale') throw Error('RULE_MARK'); source.removeLoginHeader(); false";
        expect("login","login_required",()->search(runtime(source(script),200)));
        assertEquals("{}",memory.loginHeaders("local"));
        assertEquals("{\"X-Fixture\":\"untouched\"}",memory.loginHeaders("other"));
    }
    @Test public void scriptErrorCannotExposeResponseOrSyntheticState() throws Exception {
        memory.put("local","probe","AUTH_SECRET_FIXTURE");
        String script="throw Error(source.get('probe')+result.url()+result.header('X-Fixture')+result.body())";
        expect("login","check_failed",()->search(runtime(source(script),200)));
    }
    @Test public void responseReplacementsAreUsedAndInvalidVerdictsAreRejected() throws Exception {
        // A returned string is the processed body replacing the response body.
        JSONObject fromString=search(runtime(source("'<a href=\\'two\\'>STRING_BODY</a>'"),200))
                .getJSONArray("list").getJSONObject(0);
        assertEquals("STRING_BODY",fromString.getString("vod_name"));
        assertEquals(BASE+"final/two",fromString.getString("vod_id"));
        // A returned object replaces code/body/url fields; absent url keeps
        // the original final URL as the parser base.
        JSONObject fromObject=search(runtime(source("({code:200,body:\"<a href='three'>OBJECT_BODY</a>\"})"),200))
                .getJSONArray("list").getJSONObject(0);
        assertEquals("OBJECT_BODY",fromObject.getString("vod_name"));
        assertEquals(BASE+"final/three",fromObject.getString("vod_id"));
        // null and script errors are still check failures, without leaking markers.
        for(String script:new String[]{"null","if ("})
            expect("login","check_failed",()->search(runtime(source(script),200)));
    }
    @Test public void plainCheckIsDetectedWithoutOtherJavascript() throws Exception {
        assertTrue(LegadoRuntime.needsJavascript(source("false").toString()));
        assertFalse(LegadoRuntime.needsJavascript(source("   ").toString()));
    }
    @Test public void categoryDetailAndTocUsePageChecks() throws Exception {
        LegadoRuntime reader=runtime(source("false"),200);
        expect("login","login_required",()->reader.call("category","cat:0",1,Collections.emptyMap(),"","",""));
        expect("login","login_required",()->reader.call("detail",BASE+"book",1,Collections.emptyMap(),"","",""));
        JSONObject config=source("var n=Number(source.get('n'))+1; source.put('n', String(n)); n===1")
                .put("ruleBookInfo",new JSONObject().put("tocUrl","/toc"))
                .put("ruleToc",new JSONObject().put("chapterList","a"));
        expect("login","login_required",()->runtime(config,200).call("detail",BASE+"book",1,Collections.emptyMap(),"","",""));
        assertEquals("2",memory.get("local","n"));
        assertEquals(4,calls);
    }
    @Test public void checkRunsOnHttpErrorsAndCanReplaceTheResponse() throws Exception {
        // loginCheckJs also runs on non-2xx (guest-token refresh, clearing
        // stale login headers). Returning true keeps the original response:
        // 302 (<400) still parses, >=400 is still enforced by the caller.
        String approve="source.put('ran','yes'); true";
        assertEquals("SAMPLE",search(runtime(source(approve),302))
                .getJSONArray("list").getJSONObject(0).getString("vod_name"));
        assertEquals("yes",memory.get("local","ran"));
        for(int code:new int[]{401,403,503}) {
            memory.put("local","ran","");
            expect("network","status_"+code,()->search(runtime(source(approve),code)));
            assertEquals("yes",memory.get("local","ran"));
        }
        // false on a non-2xx is still the manual-login gate.
        expect("login","login_required",()->search(runtime(source("false"),503)));
        // A replacement body string rescues a non-2xx page (status becomes 200),
        // as does a replacement object carrying an explicit 2xx code...
        assertEquals("RESCUED",search(runtime(source("'<a href=\\'x\\'>RESCUED</a>'"),503))
                .getJSONArray("list").getJSONObject(0).getString("vod_name"));
        assertEquals("RESCUED",search(runtime(source("({code:200,body:\"<a href='y'>RESCUED</a>\"})"),403))
                .getJSONArray("list").getJSONObject(0).getString("vod_name"));
        // ...but an object without a code keeps the original error status.
        expect("network","status_503",
                ()->search(runtime(source("({body:\"<a href='z'>RESCUED</a>\"})"),503)));
        assertEquals(8,calls);
    }
    @Test public void chapterResponseIsCheckedBeforeParsing() throws Exception {
        JSONObject config=source("true").put("ruleToc",new JSONObject().put("chapterList","a"));
        JSONObject detail=runtime(config,200).call("detail",BASE+"book",1,Collections.emptyMap(),"","","");
        String entry=detail.getJSONArray("list").getJSONObject(0).getString("vod_play_url");
        String token=entry.substring(entry.indexOf('$')+1);
        LegadoRuntime reader=runtime(source("false"),200);
        expect("login","login_required",()->reader.call("content",token,1,Collections.emptyMap(),"",BASE+"book",""));
        assertEquals(2,calls);
    }
    @Test public void explicitReLoginViewOnlyShowsTheManualHint() throws Exception {
        expect("login","login_required",()->search(runtime(source("java.reLoginView(); result"),200)));
        assertEquals(1,calls);
    }
    @Test public void undefinedOnlyContinuesParsingAndDoesNotSaveASession() throws Exception {
        assertEquals(1,search(runtime(source("void 0"),200)).getJSONArray("list").length());
        assertEquals("",memory.loginInfo("local"));
        assertEquals("",memory.loginHeaders("local"));
        assertEquals("",memory.cookie("local",BASE));
    }
    @Test public void transformedBodyIsCheckedBeforeItReachesListRules() throws Exception {
        JSONObject options=new JSONObject().put("bodyJs","result.replace('SAMPLE','TRANSFORMED')");
        JSONObject config=source("result.body().includes('TRANSFORMED')")
                .put("searchUrl","/search,"+options.toString());
        assertEquals("TRANSFORMED",search(runtime(config,200)).getJSONArray("list").getJSONObject(0).getString("vod_name"));
    }
    @Test public void checkCannotReplaceTheParserInputOrItsFinalBase() throws Exception {
        JSONObject config=source("java.setContent('POISON','/mutated'); result");
        JSONObject item=search(runtime(config,200)).getJSONArray("list").getJSONObject(0);
        assertEquals("SAMPLE",item.getString("vod_name"));
        assertEquals(BASE+"final/one",item.getString("vod_id"));
    }
    @Test public void mediaPageIsCheckedButDirectMediaHasNoSyntheticPageRequest() throws Exception {
        String token=LegadoRuntime.token(BASE+"book",BASE+"audio","sample","","audio");
        JSONObject config=source("false").put("ruleContent",new JSONObject().put("content","a@href"));
        LegadoRuntime reader=runtime(config,200);
        expect("login","login_required",()->reader.call("content",token,1,Collections.emptyMap(),"",BASE+"book",""));
        assertEquals(1,calls);
        config.put("ruleContent",new JSONObject());
        JSONObject direct=runtime(config,200).call("content",token,1,Collections.emptyMap(),"",BASE+"book","");
        assertEquals(BASE+"audio",direct.getString("url"));
        assertEquals(1,calls);
    }
    @Test public void inlineDataAndExplicitHelperCallsKeepTheirOldSemantics() throws Exception {
        JSONObject config=source("false").put("searchUrl","data:text/plain,"+java.net.URLEncoder.encode(BODY,"UTF-8").replace("+","%20"));
        assertEquals(1,search(runtime(config,200)).getJSONArray("list").length());
        assertEquals(0,calls);
        JSONObject helper=runtime(source("false"),200).action("java.connect('/probe').body()",Collections.emptyMap());
        assertEquals(BODY,helper.getString("value"));
        assertEquals(1,calls);
    }
    @Test public void noCheckStillParsesAndPreservesNetworkError() throws Exception {
        for(Object script:new Object[]{null,JSONObject.NULL,"   "}) {
            assertEquals("SAMPLE",search(runtime(source(script),200)).getJSONArray("list").getJSONObject(0).getString("vod_name"));
            expect("network","status_401",()->search(runtime(source(script),401)));
        }
    }

    @Test public void nextPageUrlStepsAreLoginCheckedToo() throws Exception {
        JSONObject config=source("var n=Number(source.get('n'))+1; source.put('n', String(n)); n===1")
                .put("ruleExplore",new JSONObject().put("bookList","a").put("bookUrl","href")
                        .put("name","text").put("nextPageUrl",".next@href"));
        LegadoRuntime reader=new LegadoRuntime("local",config.toString(),memory,request->{
            calls++;
            String body=request.url.endsWith("/list2")?BODY:BODY+"<a class='next' href='/list2'>next</a>";
            return new RuntimeHttp.Response(request.url,200,body,Collections.emptyMap());
        });
        expect("login","login_required",()->reader.call("category","cat:0",2,Collections.emptyMap(),"","",""));
        assertEquals("2",memory.get("local","n"));
        assertEquals(2,calls);
    }
}
