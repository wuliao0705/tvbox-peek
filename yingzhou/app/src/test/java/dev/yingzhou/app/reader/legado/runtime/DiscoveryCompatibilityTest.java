package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class DiscoveryCompatibilityTest {
    private static final String BASE="https://reader.example.org";
    private final List<String> visited = new ArrayList<>();
    private final RuntimeState.Memory store = new RuntimeState.Memory();
    private LegadoRuntime reader(Object menu) throws Exception {
        JSONObject s = new JSONObject().put("bookSourceUrl",BASE).put("exploreUrl",menu)
            .put("ruleExplore",new JSONObject().put("bookList",".bookbox").put("name","h4 a@text").put("bookUrl","h4 a@href"));
        return new LegadoRuntime("sample", s.toString(),store, req -> {
            visited.add(req.url);
            return new RuntimeHttp.Response(req.url,200,"<div class=bookbox><h4><a href='/book/23'>测试书</a></h4></div>",Collections.emptyMap());
        });
    }
    private JSONObject fetch(LegadoRuntime r,String op,String id,int page) throws Exception {
        return r.call(op,id,page,Collections.emptyMap(),"","","");
    }
    @Test public void scriptUsesPageBeforeChoosingTheAddress() throws Exception {
        JSONArray m = new JSONArray().put(new JSONObject().put("title","精选榜单").put("url",""))
          .put(new JSONObject().put("title","榜单").put("url","/hot.html"))
          .put(new JSONObject().put("title","全部分类").put("url",""))
          .put(new JSONObject().put("title","经典").put("url","@js:var p=parseInt(\"{{page}}\")||1; p==1?\"/classic.html\":\"/classic-\"+p+\".html\""))
          .put(new JSONObject().put("title","书库").put("url","/all-{{page}}.html"));
        LegadoRuntime r=reader(m);
        assertEquals(3,fetch(r,"home","",1).getJSONArray("class").length());
        for(int i=1;i<=2;i++)assertEquals(1,fetch(r,"category","cat:1",i).getJSONArray("list").length());
        fetch(r,"category","cat:2",2);
        fetch(r,"category","cat:0",2);
        // The unpaged hot list is fetched once before the nextPageUrl walk finds no next rule.
        assertEquals(Arrays.asList(BASE+"/classic.html",BASE+"/classic-2.html",BASE+"/all-2.html",BASE+"/hot.html"),visited);
    }
    @Test public void saveActionPersistsBothFiltersAndChangesTheNextAddress() throws Exception {
        String action="infoMap.save(0,true);java.refreshExplore();";
        String m="@js:var category=infoMap.get('分类')||'全部', order=infoMap.get('排序')||'更新';"+
            "[{type:'select',title:'分类',chars:['全部','经典'],default:category,action:'"+action+"'},"+
            "{type:'select',title:'排序',chars:['更新','字数'],default:order,action:'"+action+"'},"+
            "{title:'书单',url:'/books?cat='+(category=='全部'?0:1)+'&sort='+(order=='字数'?1:0)}]";
        LegadoRuntime r=reader(m);fetch(r,"home","",1);
        Map<String,String> values=new HashMap<>();values.put("分类","经典");values.put("排序","字数");
        r.explore(action,values);
        LegadoRuntime restored=reader(m);
        JSONObject cv=fetch(restored,"home","",1).getJSONObject("controlValues");
        assertEquals("经典",cv.getString("分类"));assertEquals("字数",cv.getString("排序"));
        assertFalse(cv.has("save"));
        fetch(restored,"category","cat:0",1);
        assertEquals(Collections.singletonList(BASE+"/books?cat=1&sort=1"),visited);
    }
    @Test public void rawMenuLineBreaksKeepScriptAndJsonEscapes() throws Exception {
        String raw="[\n{\"title\":\"新书\",\"url\":\"@js:\n\tvar p=page; \\\"/p/\\\"+p\"}]";
        LegadoRuntime r=reader(raw);fetch(r,"home","",1);fetch(r,"category","cat:0",3);
        assertEquals(BASE+"/p/3",visited.get(0));
    }
    @Test public void chapterClockSeparatesTransportFromScriptAndCapsTotal() {
        // Merged numbers: 55s wall for chapter and non-chapter alike (keeps the
        // 30s per-request cap and deep nextPageUrl walks), 20s active budget.
        long sec=1_000_000_000L;RuleClock c=new RuleClock(0,true);
        c.transport(sec,11*sec);assertFalse(c.expired(21*sec));assertTrue(c.expired(30*sec));
        assertEquals(34_000,c.remainingMillis(21*sec));c.transport(21*sec,40*sec);
        assertFalse(c.expired(48*sec));assertTrue(c.expired(55*sec));assertTrue(c.wallExpired(55*sec));
        RuleClock other=new RuleClock(sec,false);other.transport(sec,11*sec);
        assertFalse(other.expired(21*sec));assertTrue(other.expired(31*sec));
        assertEquals(55_000,new RuleClock(0,false).remainingMillis(0));
    }
}
