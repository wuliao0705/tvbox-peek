package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

/** Production Runtime/Rhino; transport is fixture-only. No media request or playback. */
public class LegadoMusicListingRound2Test {
    private static String resource(String name) throws Exception {
        try(InputStream in=LegadoMusicListingRound2Test.class.getClassLoader().getResourceAsStream("legado/"+name)) {
            assertNotNull("Missing test fixture: "+name,in);
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;
            while((n=in.read(b))!=-1)out.write(b,0,n);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static JSONArray sources() throws Exception {return new JSONArray(resource("music-round2-sources.json"));}
    private static final class Fixture {
        final RuntimeState.Memory state=new RuntimeState.Memory();
        final List<String> requests=new ArrayList<>();
        final LegadoRuntime runtime;
        String body;
        Fixture(JSONObject source,String text) throws Exception {
            body=text;
            runtime=new LegadoRuntime("music-round2",source.toString(),state,request->{
                assertEquals("GET",request.method);
                assertFalse("Never fetch media",request.url.matches("(?i).*\\.(mp3|m4a|flac)(?:[?,].*)?$"));
                requests.add(request.url);
                return new RuntimeHttp.Response(request.url,200,body,Collections.emptyMap());
            });
        }
        JSONObject page(int n) throws Exception {return runtime.call("category","cat:0",n,Collections.emptyMap(),"","","");}
    }
    private void actualXiao(int index) throws Exception {
        JSONObject src=sources().getJSONObject(index);
        String sample=resource("music-round2-xiao.json");
        Fixture f=new Fixture(src,sample);
        assertEquals(10,f.runtime.call("home","",1,Collections.emptyMap(),"","","").getJSONArray("class").length());
        JSONArray expected=new JSONObject(sample).getJSONObject("result").getJSONArray("list");
        JSONArray list=f.page(1).getJSONArray("list");
        assertEquals(expected.length(),list.length());
        for(int i=0;i<list.length();i++) {
            JSONObject original=expected.getJSONObject(i),book=list.getJSONObject(i);
            assertTrue(book.getString("vod_id").contains("musicid="+original.getString("id")+"&"));
            assertEquals(original.getString("title").trim(),book.getString("vod_name"));
            assertEquals("♡ "+original.optString("prefer"),book.getString("wordCount"));
            assertEquals("audio",book.getString("contentType"));
        }
        JSONObject saved=new JSONObject(f.state.get("music-round2","rule.json"));
        assertEquals(expected.getJSONObject(expected.length()-1).getString("id"),saved.getString("id"));
        assertEquals(1,f.requests.size());assertTrue(f.requests.get(0).contains("pagenum=1"));
        assertEquals(list.toString(),f.page(1).getJSONArray("list").toString());
    }
    @Test public void actualLightXiaoBareJsonTemplatesAndPut() throws Exception {actualXiao(0);}
    @Test public void actualXiaoBareJsonTemplatesAndPut() throws Exception {actualXiao(1);}
    @Test public void actualWudingMultiAnchorChoosesSongRatherThanArtist() throws Exception {
        Fixture f=new Fixture(sources().getJSONObject(2),resource("music-round2-wuding.html"));
        JSONArray list=f.page(1).getJSONArray("list");assertEquals(20,list.length());
        assertTrue(list.getJSONObject(0).getString("vod_id").matches("http://5sing\\.kugou\\.com/yc/\\d+\\.html"));
        for(int i=0;i<list.length();i++)assertEquals("audio",list.getJSONObject(i).getString("contentType"));
        assertEquals(20,f.page(2).getJSONArray("list").length());
        assertTrue(f.requests.get(1).contains("p=2"));
    }
    @Test public void smallJsonMissingOptionalFieldsEmptyEndAndDedup() throws Exception {
        JSONObject source=sources().getJSONObject(0);
        Fixture f=new Fixture(source,"{\"result\":{\"list\":[{\"id\":\"0007\",\"title\":\"一\",\"prefer\":0},{\"id\":\"0007\",\"title\":\"重复\"},{\"id\":\"8\",\"title\":\"二\"}]}}");
        JSONArray list=f.page(1).getJSONArray("list");assertEquals(2,list.length());
        assertTrue(list.getJSONObject(0).getString("vod_id").contains("musicid=0007&"));
        assertEquals("♡ 0",list.getJSONObject(0).getString("wordCount"));
        assertEquals("",list.getJSONObject(1).getString("vod_author"));
        f.body="{\"result\":{\"list\":[]}}";JSONObject empty=f.page(2);
        assertEquals(0,empty.getJSONArray("list").length());assertEquals(2,empty.getInt("pagecount"));
    }
    @Test public void bareJsonContainerAndCssChainSelectIndependently() throws Exception {
        RuleEvaluator r=new RuleEvaluator((code,input)->{throw new AssertionError("No JS expected");});
        assertEquals(2,r.values("{\"result\":{\"list\":[{\"id\":1},{\"id\":2}]}}","result.list",true).size());
        // string() takes the first match on this line; both candidates stay in values()
        // for the listing first-valid-URL walk.
        assertEquals("[/song, /artist]",r.values("<dd class='l_info'><a href='/song'>歌</a><p><a href='/artist'>作者</a></p></dd>",".l_info@tag.a@href",false).toString());
    }
    @Test public void audioTokenRemainsAudioWithoutFetchingMedia() throws Exception {
        Fixture f=new Fixture(sources().getJSONObject(0),"{}");
        String book="http://fixture.example/book",media="http://fixture.example/song.mp3?x=a+b";
        String token=LegadoRuntime.token(book,media,"离线歌曲","","audio");
        JSONObject result=f.runtime.call("content",token,1,Collections.emptyMap(),"",book,"");
        assertEquals(media,result.getString("url"));assertEquals("audio",result.getString("contentType"));
        assertEquals(0,f.requests.size());
    }
}
