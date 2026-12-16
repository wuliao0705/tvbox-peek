package dev.yingzhou.app.reader.legado.runtime;

import org.mozilla.javascript.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.select.Elements;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.nio.charset.Charset;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Explicit plain-JS facades for corpus-used pure operations. Never a NativeJavaObject/Class. */
final class SafeCompat {
    final Context cx;final Scriptable scope;
    SafeCompat(Context cx,Scriptable scope){this.cx=cx;this.scope=scope;}
    interface Fn{Object run(Object[] args)throws Exception;}
    ScriptableObject obj(){return (ScriptableObject)cx.newObject(scope);}
    String str(Object[] a,int i){return i<a.length?Context.toString(a[i]):"";}
    int num(Object[] a,int i){return (int)Context.toNumber(a[i]);}
    void fn(ScriptableObject o,String name,Fn f){BaseFunction b=new BaseFunction(){public Object call(Context c,Scriptable s,Scriptable t,Object[] a){try{return f.run(a);}catch(Exception e){throw Context.reportRuntimeError("纯数据兼容操作失败");}}};b.setParentScope(scope);b.setPrototype(ScriptableObject.getFunctionPrototype(scope));o.defineProperty(name,b,ScriptableObject.READONLY|ScriptableObject.PERMANENT);}
    void path(ScriptableObject root,String path,Object value){String[] p=path.split("\\.");ScriptableObject o=root;for(int i=0;i<p.length-1;i++){Object v=ScriptableObject.getProperty(o,p[i]);if(!(v instanceof ScriptableObject)){v=obj();ScriptableObject.putProperty(o,p[i],v);}o=(ScriptableObject)v;}ScriptableObject.putProperty(o,p[p.length-1],value);}
    byte[] bytes(Object value){if(value instanceof Scriptable){Scriptable a=(Scriptable)value;int n=(int)Context.toNumber(ScriptableObject.getProperty(a,"length"));if(n<0||n>RuntimeHttp.MAX_BODY)throw new IllegalArgumentException();byte[] b=new byte[n];for(int i=0;i<n;i++)b[i]=(byte)(int)Context.toNumber(a.get(i,a));return b;}return Context.toString(value).getBytes(Charset.forName("UTF-8"));}
    Object array(byte[] bytes){Object[] a=new Object[bytes.length];for(int i=0;i<a.length;i++)a[i]=(int)bytes[i];return cx.newArray(scope,a);}
    long numL(Object[] a,int i){return i<a.length?(long)Context.toNumber(a[i]):0;}
    interface Ctor{Scriptable make(Object[] args)throws Exception;}
    BaseFunction makeCtor(Ctor ctor){BaseFunction f=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){try{return ctor.make(a);}catch(Exception e){throw Context.reportRuntimeError("纯数据兼容操作失败");}}};f.setParentScope(scope);f.setPrototype(ScriptableObject.getFunctionPrototype(scope));return f;}
    String hex(byte[] bytes){StringBuilder b=new StringBuilder(bytes.length*2);for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}
    String digestHex(String algorithm,Object[] a)throws Exception{byte[] data=a.length>0&&a[0] instanceof Scriptable?bytes(a[0]):str(a,0).getBytes(Charset.forName(a.length>1?str(a,1):"UTF-8"));return hex(MessageDigest.getInstance(algorithm).digest(data));}
    List<Object> listOf(Object value){List<Object> out=new ArrayList<>();if(value instanceof Scriptable){Scriptable s=(Scriptable)value;Object backing=ScriptableObject.getProperty(s,"_list");if(backing instanceof List){out.addAll((List<?>)backing);return out;}Object length=ScriptableObject.getProperty(s,"length");int n=length instanceof Number?Math.max(0,Math.min(RuntimeHttp.MAX_BODY,((Number)length).intValue())):0;for(int i=0;i<n;i++)out.add(s.get(i,s));}return out;}
    ScriptableObject listFacade(List<Object> values){ScriptableObject o=obj();int[] synced={0};Runnable sync=()->{for(int i=0;i<values.size();i++)o.put(i,o,values.get(i));for(int i=values.size();i<synced[0];i++)o.delete(i);synced[0]=values.size();ScriptableObject.putProperty(o,"length",values.size());};ScriptableObject.putProperty(o,"_list",values);
        fn(o,"add",a->{if(a.length>=2&&a[0] instanceof Number){values.add(Math.max(0,Math.min(values.size(),num(a,0))),a[1]);sync.run();return null;}values.add(a.length>0?a[0]:null);sync.run();return Boolean.TRUE;});
        fn(o,"addAll",a->{if(a.length>=2&&a[0] instanceof Number)values.addAll(Math.max(0,Math.min(values.size(),num(a,0))),listOf(a[1]));else if(a.length>0)values.addAll(listOf(a[0]));sync.run();return Boolean.TRUE;});
        fn(o,"get",a->values.get(num(a,0)));fn(o,"set",a->{Object old=values.set(num(a,0),a.length>1?a[1]:null);sync.run();return old;});
        fn(o,"remove",a->{Object result;if(a.length>0&&a[0] instanceof Number)result=values.remove(num(a,0));else result=values.remove(a.length>0?a[0]:null);sync.run();return result;});
        fn(o,"size",a->values.size());fn(o,"isEmpty",a->values.isEmpty());fn(o,"clear",a->{values.clear();sync.run();return null;});
        fn(o,"contains",a->values.contains(a.length>0?a[0]:null));fn(o,"indexOf",a->values.indexOf(a.length>0?a[0]:null));fn(o,"lastIndexOf",a->values.lastIndexOf(a.length>0?a[0]:null));
        fn(o,"toArray",a->cx.newArray(scope,values.toArray()));fn(o,"subList",a->listFacade(new ArrayList<>(values.subList(num(a,0),num(a,1)))));
        fn(o,"iterator",a->{int[] index={0};ScriptableObject it=obj();fn(it,"hasNext",b->index[0]<values.size());fn(it,"next",b->values.get(index[0]++));fn(it,"remove",b->{values.remove(--index[0]);sync.run();return null;});return it;});
        fn(o,"forEach",a->{if(a.length>0&&a[0] instanceof Function)for(int i=0;i<values.size();i++)((Function)a[0]).call(cx,scope,scope,new Object[]{values.get(i),i,o});return null;});
        fn(o,"sort",a->{sortValues(values,a.length>0?a[0]:null);sync.run();return null;});
        fn(o,"join",a->RuntimeText.join(a.length>0?str(a,0):",",values));fn(o,"toString",a->values.toString());sync.run();return o;}
    void sortValues(List<Object> values,Object comparator){if(comparator instanceof Function)values.sort((x,y)->(int)Context.toNumber(((Function)comparator).call(cx,scope,scope,new Object[]{x,y})));else values.sort((x,y)->String.valueOf(x).compareTo(String.valueOf(y)));}
    String b64Encode(byte[] data,int kind,boolean padding){String s=RuntimeBase64.encode(data,false);if(kind==1)s=s.replace('+','-').replace('/','_');if(!padding)s=s.replaceAll("=+$","");return s;}
    String b64Wrap(String s,int width,String separator,boolean trailing){StringBuilder b=new StringBuilder();for(int i=0;i<s.length();i+=width){if(i>0)b.append(separator);b.append(s,i,Math.min(s.length(),i+width));if(trailing)b.append(separator);}return b.toString();}
    byte[] b64Decode(String value){StringBuilder clean=new StringBuilder(value.length());for(int i=0;i<value.length();i++){char c=value.charAt(i);if(Character.isLetterOrDigit(c)||c=='+'||c=='/'||c=='-'||c=='_'||c=='=')clean.append(c);}return RuntimeBase64.decode(clean.toString());}
    ScriptableObject encoderFacade(int kind,boolean padding){ScriptableObject o=obj();fn(o,"encodeToString",a->{String s=b64Encode(bytes(a[0]),kind,padding);return kind==2?b64Wrap(s,76,"\r\n",false):s;});fn(o,"encode",a->{String s=b64Encode(bytes(a[0]),kind,padding);if(kind==2)s=b64Wrap(s,76,"\r\n",false);return array(s.getBytes(Charset.forName("UTF-8")));});fn(o,"withoutPadding",a->encoderFacade(kind,false));return o;}
    ScriptableObject decoderFacade(int kind){ScriptableObject o=obj();fn(o,"decode",a->array(b64Decode(a.length>0&&a[0] instanceof Scriptable?new String(bytes(a[0]),Charset.forName("UTF-8")):str(a,0))));return o;}
    String hostOf(String url){try{String host=new java.net.URI(url.trim()).getHost();if(host!=null)return host.toLowerCase(Locale.ROOT);}catch(Exception ignored){}String value=url.trim().replaceFirst("(?i)^[a-z][a-z0-9+.-]*://","");int slash=value.indexOf('/');if(slash>=0)value=value.substring(0,slash);int at=value.lastIndexOf('@');if(at>=0)value=value.substring(at+1);int colon=value.indexOf(':');if(colon>=0)value=value.substring(0,colon);return value.toLowerCase(Locale.ROOT);}
    String mergeCookiePairs(String existing,String value){Map<String,String> pairs=new LinkedHashMap<>();if(existing!=null)for(String part:existing.split(";")){String pair=part.trim();int eq=pair.indexOf('=');if(eq>0)pairs.put(pair.substring(0,eq).trim(),pair);}Set<String> attributes=new HashSet<>(Arrays.asList("path","domain","expires","max-age","secure","httponly","samesite","version","comment"));if(value!=null)for(String part:value.split(";")){String pair=part.trim();int eq=pair.indexOf('=');if(eq<=0)continue;String name=pair.substring(0,eq).trim();if(attributes.contains(name.toLowerCase(Locale.ROOT)))continue;if(pair.substring(eq+1).trim().isEmpty())pairs.remove(name);else pairs.put(name,pair);}return RuntimeText.join("; ",pairs.values());}
    void callCallback(Object arg,Object value){if(arg instanceof Function)((Function)arg).call(cx,scope,scope,new Object[]{value});}
    ScriptableObject cookieManagerInstance;final Map<String,String> cookieStore=new LinkedHashMap<>();
    ScriptableObject bigEndian,littleEndian;
    ScriptableObject orderFacade(boolean little){if(little&&littleEndian!=null)return littleEndian;if(!little&&bigEndian!=null)return bigEndian;ScriptableObject o=obj();ScriptableObject.putProperty(o,"_order",little?java.nio.ByteOrder.LITTLE_ENDIAN:java.nio.ByteOrder.BIG_ENDIAN);fn(o,"toString",a->little?"LITTLE_ENDIAN":"BIG_ENDIAN");if(little)littleEndian=o;else bigEndian=o;return o;}
    ScriptableObject byteBufferFacade(java.nio.ByteBuffer buf){ScriptableObject o=obj();ScriptableObject.putProperty(o,"_buffer",buf);
        fn(o,"array",a->array(buf.array()));fn(o,"arrayOffset",a->buf.arrayOffset());fn(o,"capacity",a->buf.capacity());fn(o,"hasArray",a->buf.hasArray());fn(o,"isDirect",a->buf.isDirect());
        fn(o,"position",a->{if(a.length>0){buf.position(num(a,0));return o;}return buf.position();});fn(o,"limit",a->{if(a.length>0){buf.limit(num(a,0));return o;}return buf.limit();});
        fn(o,"remaining",a->buf.remaining());fn(o,"hasRemaining",a->buf.hasRemaining());fn(o,"flip",a->{buf.flip();return o;});fn(o,"clear",a->{buf.clear();return o;});
        fn(o,"rewind",a->{buf.rewind();return o;});fn(o,"mark",a->{buf.mark();return o;});fn(o,"reset",a->{buf.reset();return o;});fn(o,"compact",a->{buf.compact();return o;});
        fn(o,"duplicate",a->byteBufferFacade(buf.duplicate()));fn(o,"slice",a->byteBufferFacade(buf.slice()));fn(o,"asReadOnlyBuffer",a->byteBufferFacade(buf.asReadOnlyBuffer()));
        fn(o,"order",a->{if(a.length==0)return orderFacade(buf.order()==java.nio.ByteOrder.LITTLE_ENDIAN);Object order=a[0] instanceof Scriptable?ScriptableObject.getProperty((Scriptable)a[0],"_order"):null;buf.order(order instanceof java.nio.ByteOrder?(java.nio.ByteOrder)order:(str(a,0).toUpperCase(Locale.ROOT).contains("LITTLE")?java.nio.ByteOrder.LITTLE_ENDIAN:java.nio.ByteOrder.BIG_ENDIAN));return o;});
        fn(o,"put",a->{if(a.length>=3)buf.put(bytes(a[0]),num(a,1),num(a,2));else if(a.length==2)buf.put(num(a,0),(byte)num(a,1));else if(a[0] instanceof Number)buf.put((byte)num(a,0));else{Object other=a[0] instanceof Scriptable?ScriptableObject.getProperty((Scriptable)a[0],"_buffer"):null;if(other instanceof java.nio.ByteBuffer)buf.put((java.nio.ByteBuffer)other);else buf.put(bytes(a[0]));}return o;});
        fn(o,"get",a->{if(a.length==0)return (int)buf.get();if(a[0] instanceof Number)return (int)buf.get(num(a,0));byte[] tmp=new byte[bytes(a[0]).length];if(a.length>=3)buf.get(tmp,num(a,1),num(a,2));else buf.get(tmp);if(a[0] instanceof Scriptable){Scriptable target=(Scriptable)a[0];for(int i=0;i<tmp.length;i++)target.put(i,target,(int)tmp[i]);}return o;});
        fn(o,"putInt",a->{if(a.length>=2)buf.putInt(num(a,0),num(a,1));else buf.putInt(num(a,0));return o;});fn(o,"getInt",a->a.length>0?buf.getInt(num(a,0)):buf.getInt());
        fn(o,"putShort",a->{if(a.length>=2)buf.putShort(num(a,0),(short)num(a,1));else buf.putShort((short)num(a,0));return o;});fn(o,"getShort",a->a.length>0?(int)buf.getShort(num(a,0)):(int)buf.getShort());
        fn(o,"putChar",a->{if(a.length>=2)buf.putChar(num(a,0),(char)num(a,1));else buf.putChar((char)num(a,0));return o;});fn(o,"getChar",a->a.length>0?(int)buf.getChar(num(a,0)):(int)buf.getChar());
        fn(o,"putLong",a->{if(a.length>=2)buf.putLong(num(a,0),numL(a,1));else buf.putLong(numL(a,0));return o;});fn(o,"getLong",a->(double)(a.length>0?buf.getLong(num(a,0)):buf.getLong()));
        fn(o,"putFloat",a->{if(a.length>=2)buf.putFloat(num(a,0),(float)Context.toNumber(a[1]));else buf.putFloat((float)Context.toNumber(a[0]));return o;});fn(o,"getFloat",a->(double)(a.length>0?buf.getFloat(num(a,0)):buf.getFloat()));
        fn(o,"putDouble",a->{if(a.length>=2)buf.putDouble(num(a,0),Context.toNumber(a[1]));else buf.putDouble(Context.toNumber(a[0]));return o;});fn(o,"getDouble",a->a.length>0?buf.getDouble(num(a,0)):buf.getDouble());
        fn(o,"toString",a->buf.toString());return o;}
    ScriptableObject urlFacade(Object[] a)throws Exception{String spec;if(a.length>=4)spec=str(a,0)+"://"+str(a,1)+(num(a,2)>=0?":"+num(a,2):"")+str(a,3);else if(a.length>=2){String base=a[0] instanceof Scriptable?String.valueOf(ScriptableObject.getProperty((Scriptable)a[0],"_url")):str(a,0);try{spec=new java.net.URI(base).resolve(str(a,1)).toString();}catch(Exception e){spec=str(a,1);}}else spec=str(a,0);
        java.net.URI uri;try{uri=new java.net.URI(spec.trim());}catch(Exception e){uri=new java.net.URI(spec.trim().replace(" ","%20"));}
        if(uri.getScheme()==null)throw new IllegalArgumentException("URL 缺少协议");
        String protocol=uri.getScheme(),host=uri.getHost()!=null?uri.getHost():hostOf(spec),path=uri.getRawPath()==null?"":uri.getRawPath(),query=uri.getRawQuery(),ref=uri.getRawFragment(),authority=uri.getRawAuthority(),userInfo=uri.getRawUserInfo(),full=uri.toString();
        int port=uri.getPort(),defaultPort="https".equalsIgnoreCase(protocol)?443:"http".equalsIgnoreCase(protocol)?80:"ftp".equalsIgnoreCase(protocol)?21:-1;
        ScriptableObject o=obj();ScriptableObject.putProperty(o,"_url",full);
        fn(o,"getProtocol",b->protocol);fn(o,"getHost",b->host);fn(o,"getPort",b->port);fn(o,"getDefaultPort",b->defaultPort);fn(o,"getPath",b->path);
        fn(o,"getQuery",b->query);fn(o,"getRef",b->ref);fn(o,"getFile",b->query==null?path:path+"?"+query);fn(o,"getAuthority",b->authority);fn(o,"getUserInfo",b->userInfo);
        fn(o,"toString",b->full);fn(o,"toExternalForm",b->full);fn(o,"hashCode",b->full.hashCode());
        fn(o,"equals",b->b.length>0&&b[0] instanceof Scriptable&&full.equals(String.valueOf(ScriptableObject.getProperty((Scriptable)b[0],"_url"))));
        fn(o,"openConnection",b->{throw new UnsupportedOperationException("URL 仅解析");});fn(o,"openStream",b->{throw new UnsupportedOperationException("URL 仅解析");});return o;}
    ScriptableObject string(String value){ScriptableObject o=obj();fn(o,"toString",a->value);fn(o,"valueOf",a->value);fn(o,"getBytes",a->array(value.getBytes(Charset.forName(a.length>0?str(a,0):"UTF-8"))));fn(o,"matches",a->value.matches(str(a,0)));fn(o,"substring",a->a.length>1?value.substring(num(a,0),num(a,1)):value.substring(num(a,0)));fn(o,"length",a->value.length());fn(o,"trim",a->value.trim());fn(o,"contains",a->value.contains(str(a,0)));fn(o,"startsWith",a->value.startsWith(str(a,0)));return o;}
    static final class BigBox extends NativeObject{final BigInteger value;BigBox(BigInteger v){value=v;}}
    BigInteger big(Object v){if(v instanceof BigBox)return ((BigBox)v).value;return new BigInteger(Context.toString(v).replaceAll("\\.0$",""));}
    BigBox box(BigInteger v){if(v.bitLength()>16384)throw new IllegalArgumentException();BigBox o=new BigBox(v);o.setParentScope(scope);o.setPrototype(ScriptableObject.getObjectPrototype(scope));
        fn(o,"toString",a->v.toString(a.length>0?num(a,0):10));fn(o,"toByteArray",a->array(v.toByteArray()));fn(o,"intValue",a->v.intValue());
        fn(o,"and",a->box(v.and(big(a[0]))));fn(o,"or",a->box(v.or(big(a[0]))));fn(o,"xor",a->box(v.xor(big(a[0]))));fn(o,"not",a->box(v.not()));fn(o,"add",a->box(v.add(big(a[0]))));fn(o,"subtract",a->box(v.subtract(big(a[0]))));fn(o,"multiply",a->box(v.multiply(big(a[0]))));fn(o,"shiftLeft",a->box(v.shiftLeft(Math.max(-4096,Math.min(4096,num(a,0))))));fn(o,"shiftRight",a->box(v.shiftRight(Math.max(-4096,Math.min(4096,num(a,0))))));return o;}
    Object elements(Elements es){ScriptableObject o=obj();fn(o,"size",a->es.size());fn(o,"get",a->node(es.get(num(a,0))));fn(o,"text",a->es.text());fn(o,"html",a->es.html());fn(o,"remove",a->{es.remove();return o;});fn(o,"attr",a->a.length>1?elements(es.attr(str(a,0),str(a,1))):es.attr(str(a,0)));fn(o,"select",a->elements(es.select(str(a,0))));return o;}
    Object node(Element e){ScriptableObject o=obj();fn(o,"select",a->elements(e.select(str(a,0))));fn(o,"text",a->a.length==0?e.text():node(e.text(str(a,0))));fn(o,"html",a->a.length==0?e.html():node(e.html(str(a,0))));fn(o,"outerHtml",a->e.outerHtml());fn(o,"toString",a->e.outerHtml());fn(o,"data",a->e.data());fn(o,"attr",a->a.length>1?node(e.attr(str(a,0),str(a,1))):e.attr(str(a,0)));fn(o,"hasAttr",a->e.hasAttr(str(a,0)));fn(o,"removeAttr",a->node(e.removeAttr(str(a,0))));fn(o,"append",a->node(e.append(str(a,0))));fn(o,"remove",a->{e.remove();return null;});fn(o,"clearAttributes",a->{e.clearAttributes();return o;});fn(o,"tagName",a->e.tagName());fn(o,"unwrap",a->{e.unwrap();return null;});fn(o,"empty",a->node(e.empty()));fn(o,"body",a->e instanceof Document?node(((Document)e).body()):o);return o;}
    void install(){
        ScriptableObject p=obj();ScriptableObject.putProperty(scope,"Packages",p);
        ScriptableObject jsoup=obj();fn(jsoup,"parse",a->node(Jsoup.parse(str(a,0))));fn(jsoup,"parseBodyFragment",a->node(Jsoup.parseBodyFragment(str(a,0))));path(p,"org.jsoup.Jsoup",jsoup);ScriptableObject orgRoot=obj();path(orgRoot,"jsoup.Jsoup",jsoup);ScriptableObject.putProperty(scope,"org",orgRoot);
        BaseFunction bi=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){return box(a.length>1&&a[1] instanceof Scriptable?new BigInteger(num(a,0),bytes(a[1])):new BigInteger(str(a,0),a.length>1?num(a,1):10));}public boolean hasInstance(Scriptable i){return i instanceof BigBox;}};
        bi.setParentScope(scope);bi.setPrototype(ScriptableObject.getFunctionPrototype(scope));fn(bi,"valueOf",a->box(new BigInteger(str(a,0).replaceAll("\\.0$",""))));ScriptableObject.putProperty(bi,"ONE",box(BigInteger.ONE));path(p,"java.math.BigInteger",bi);
        BaseFunction string=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){return SafeCompat.this.string(a.length>0&&a[0] instanceof Scriptable?new String(bytes(a[0]),Charset.forName(a.length>1?str(a,1):"UTF-8")):str(a,0));}};string.setParentScope(scope);string.setPrototype(ScriptableObject.getFunctionPrototype(scope));fn(string,"valueOf",a->str(a,0));path(p,"java.lang.String",string);path(p,"java.lang.Byte",obj());
        ScriptableObject md=obj();fn(md,"getInstance",a->{String algorithm=str(a,0);if(!Arrays.asList("MD5","SHA-1","SHA-256","SHA-512").contains(algorithm))throw new IllegalArgumentException();ScriptableObject d=obj();fn(d,"digest",b->array(MessageDigest.getInstance(algorithm).digest(bytes(b[0]))));return d;});path(p,"java.security.MessageDigest",md);
        ScriptableObject uuid=obj();fn(uuid,"randomUUID",a->UUID.randomUUID().toString());path(p,"java.util.UUID",uuid);
        BaseFunction hashmap=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){Map<String,Object> values=new LinkedHashMap<>();ScriptableObject map=obj();fn(map,"put",b->values.put(str(b,0),b.length>1?b[1]:null));fn(map,"get",b->values.get(str(b,0)));fn(map,"remove",b->values.remove(str(b,0)));fn(map,"containsKey",b->values.containsKey(str(b,0)));fn(map,"size",b->values.size());return map;}};hashmap.setParentScope(scope);hashmap.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.util.HashMap",hashmap);
        ScriptableObject arrays=obj();fn(arrays,"copyOfRange",a->array(Arrays.copyOfRange(bytes(a[0]),num(a,1),num(a,2))));
        fn(arrays,"copyOf",a->{List<Object> src=listOf(a[0]);int n=Math.max(0,Math.min(RuntimeHttp.MAX_BODY,num(a,1)));boolean numeric=true,byteLike=true;for(Object v:src){if(!(v instanceof Number)){numeric=false;byteLike=false;break;}int x=((Number)v).intValue();if(x<-128||x>255)byteLike=false;}Object[] out=new Object[n];for(int i=0;i<n;i++){if(i<src.size()){Object v=src.get(i);out[i]=byteLike?(int)(byte)((Number)v).intValue():v;}else out[i]=numeric?0:null;}return cx.newArray(scope,out);});
        fn(arrays,"fill",a->{Scriptable target=(Scriptable)a[0];int from=a.length>=4?num(a,1):0,to=a.length>=4?num(a,2):listOf(a[0]).size();Object value=a.length>=4?a[3]:a[1];for(int i=from;i<to;i++)target.put(i,target,value);return null;});
        fn(arrays,"asList",a->a.length==1&&a[0] instanceof Scriptable?listFacade(listOf(a[0])):listFacade(new ArrayList<>(Arrays.asList(a))));
        fn(arrays,"equals",a->{List<Object> x=listOf(a[0]),y=listOf(a[1]);if(x.size()!=y.size())return false;for(int i=0;i<x.size();i++){Object u=x.get(i),v=y.get(i);if(u instanceof Number&&v instanceof Number){if(((Number)u).doubleValue()!=((Number)v).doubleValue())return false;}else if(!Objects.equals(u,v))return false;}return true;});
        fn(arrays,"sort",a->{List<Object> values=listOf(a[0]);sortValues(values,a.length>1?a[1]:null);Scriptable target=(Scriptable)a[0];for(int i=0;i<values.size();i++)target.put(i,target,values.get(i));return null;});
        path(p,"java.util.Arrays",arrays);
        ScriptableObject b64=obj();fn(b64,"getEncoder",a->encoderFacade(0,true));fn(b64,"getDecoder",a->decoderFacade(0));
        fn(b64,"getUrlEncoder",a->encoderFacade(1,true));fn(b64,"getUrlDecoder",a->decoderFacade(1));
        fn(b64,"getMimeEncoder",a->encoderFacade(2,true));fn(b64,"getMimeDecoder",a->decoderFacade(2));path(p,"java.util.Base64",b64);
        BaseFunction secretKeySpec=bytesConstructor(),ivSpec=bytesConstructor();path(p,"javax.crypto.spec.SecretKeySpec",secretKeySpec);path(p,"javax.crypto.spec.IvParameterSpec",ivSpec);path(p,"javax.crypto.spec.DESedeKeySpec",bytesConstructor());
        BaseFunction gcmSpec=makeCtor(a->{int tagBits=num(a,0);byte[] rawIv=bytes(a[1]);final byte[] ivBytes=a.length>=4?Arrays.copyOfRange(rawIv,num(a,2),num(a,2)+num(a,3)):rawIv;ScriptableObject o=obj();ScriptableObject.putProperty(o,"bytes",array(ivBytes));ScriptableObject.putProperty(o,"tagBits",tagBits);fn(o,"getIV",b->array(ivBytes));fn(o,"getTLen",b->tagBits);return o;});
        path(p,"javax.crypto.spec.GCMParameterSpec",gcmSpec);
        ScriptableObject cipher=obj();ScriptableObject.putProperty(cipher,"ENCRYPT_MODE",1);ScriptableObject.putProperty(cipher,"DECRYPT_MODE",2);
        fn(cipher,"getInstance",a->{String rawAlgorithm=str(a,0).replace("PKCS7Padding","PKCS5Padding");final String algorithm=rawAlgorithm.toUpperCase(Locale.ROOT).contains("/GCM/")?rawAlgorithm.split("/")[0]+"/GCM/NoPadding":rawAlgorithm;
            if(!Arrays.asList("AES","AES/CBC/PKCS5Padding","AES/ECB/PKCS5Padding","AES/CBC/NoPadding","AES/ECB/NoPadding","AES/GCM/NoPadding","AES/CTR/NoPadding","DESede","DESede/CBC/PKCS5Padding","DESede/ECB/PKCS5Padding","DESede/CBC/NoPadding","DES","DES/CBC/PKCS5Padding","DES/ECB/PKCS5Padding","DES/CBC/NoPadding").contains(algorithm))throw new IllegalArgumentException();
            Cipher c=Cipher.getInstance(algorithm);String keyAlgorithm=algorithm.split("/")[0];ScriptableObject o=obj();
            fn(o,"init",b->{byte[] k=bytes(ScriptableObject.getProperty((Scriptable)b[1],"bytes"));SecretKeySpec ks=new SecretKeySpec(k,keyAlgorithm);
                if(b.length>2&&b[2]!=null){Scriptable spec=(Scriptable)b[2];byte[] ivBytes=bytes(ScriptableObject.getProperty(spec,"bytes"));Object tag=ScriptableObject.getProperty(spec,"tagBits");
                    if(tag instanceof Number)c.init(num(b,0),ks,new GCMParameterSpec(((Number)tag).intValue(),ivBytes));
                    else if(algorithm.contains("GCM"))c.init(num(b,0),ks,new GCMParameterSpec(128,ivBytes));
                    else c.init(num(b,0),ks,new IvParameterSpec(ivBytes));}
                else c.init(num(b,0),ks);return null;});
            fn(o,"doFinal",b->array(b.length==0?c.doFinal():b.length>=3?c.doFinal(bytes(b[0]),num(b,1),num(b,2)):c.doFinal(bytes(b[0]))));
            fn(o,"update",b->{byte[] out=b.length>=3?c.update(bytes(b[0]),num(b,1),num(b,2)):c.update(bytes(b[0]));return array(out==null?new byte[0]:out);});
            fn(o,"updateAAD",b->{if(b.length>=3)c.updateAAD(bytes(b[0]),num(b,1),num(b,2));else c.updateAAD(bytes(b[0]));return null;});
            fn(o,"getIV",b->{byte[] ivBytes=c.getIV();return ivBytes==null?null:array(ivBytes);});fn(o,"getBlockSize",b->c.getBlockSize());fn(o,"getAlgorithm",b->algorithm);return o;});
        path(p,"javax.crypto.Cipher",cipher);
        // In-memory stream facades used by Fanqie/Hongguo sources. No file or socket access.
        BaseFunction baos=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();ScriptableObject o=obj();fn(o,"write",b->{if(b.length==1&&b[0] instanceof Number)out.write(num(b,0));else if(b.length>=3)out.write(bytes(b[0]),num(b,1),num(b,2));else out.write(bytes(b[0]));return null;});fn(o,"toByteArray",b->array(out.toByteArray()));fn(o,"size",b->out.size());fn(o,"close",b->null);fn(o,"flush",b->null);ScriptableObject.putProperty(o,"_out",out);return o;}};
        baos.setParentScope(scope);baos.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.io.ByteArrayOutputStream",baos);
        BaseFunction bais=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){byte[] data=a.length>0?bytes(a[0]):new byte[0];int[] pos={0};ScriptableObject o=obj();fn(o,"read",b->{if(pos[0]>=data.length)return -1;if(b.length==0)return data[pos[0]++]&255;byte[] buf=bytes(b[0]);int n=Math.min(buf.length,data.length-pos[0]);Object[] arr=new Object[buf.length];for(int i=0;i<buf.length;i++)arr[i]=i<n?(int)data[pos[0]+i]:(int)buf[i];pos[0]+=n;if(b[0] instanceof Scriptable){Scriptable target=(Scriptable)b[0];for(int i=0;i<arr.length;i++)target.put(i,target,arr[i]);}return n;});fn(o,"available",b->data.length-pos[0]);fn(o,"close",b->null);return o;}};
        bais.setParentScope(scope);bais.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.io.ByteArrayInputStream",bais);
        ScriptableObject byteBuffer=obj();
        fn(byteBuffer,"allocate",a->byteBufferFacade(java.nio.ByteBuffer.allocate(Math.max(0,Math.min(RuntimeHttp.MAX_BODY,num(a,0))))));
        fn(byteBuffer,"allocateDirect",a->byteBufferFacade(java.nio.ByteBuffer.allocate(Math.max(0,Math.min(RuntimeHttp.MAX_BODY,num(a,0))))));
        fn(byteBuffer,"wrap",a->{byte[] data=bytes(a[0]);return byteBufferFacade(a.length>=3?java.nio.ByteBuffer.wrap(data,num(a,1),num(a,2)):java.nio.ByteBuffer.wrap(data));});
        path(p,"java.nio.ByteBuffer",byteBuffer);
        ScriptableObject byteOrder=obj();ScriptableObject.putProperty(byteOrder,"BIG_ENDIAN",orderFacade(false));ScriptableObject.putProperty(byteOrder,"LITTLE_ENDIAN",orderFacade(true));
        fn(byteOrder,"nativeOrder",a->orderFacade(java.nio.ByteOrder.nativeOrder()==java.nio.ByteOrder.LITTLE_ENDIAN));path(p,"java.nio.ByteOrder",byteOrder);
        BaseFunction gzipOut=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){try{Object target=a[0];java.io.ByteArrayOutputStream sink=(java.io.ByteArrayOutputStream)ScriptableObject.getProperty((Scriptable)target,"_out");java.util.zip.GZIPOutputStream gz=new java.util.zip.GZIPOutputStream(sink);ScriptableObject o=obj();fn(o,"write",b->{gz.write(bytes(b[0]));return null;});fn(o,"close",b->{gz.close();return null;});fn(o,"finish",b->{gz.finish();return null;});return o;}catch(Exception e){throw Context.reportRuntimeError("GZIPOutputStream 构造失败");}}};
        gzipOut.setParentScope(scope);gzipOut.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.util.zip.GZIPOutputStream",gzipOut);
        BaseFunction gzipIn=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){try{byte[] data=bytes(a[0]);java.util.zip.GZIPInputStream gz=new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(data));ScriptableObject o=obj();fn(o,"read",b->{if(b.length==0)return gz.read();byte[] buf=new byte[Math.max(1,bytes(b[0]).length)];int n=gz.read(buf);if(n>0&&b[0] instanceof Scriptable){Scriptable target=(Scriptable)b[0];for(int i=0;i<n;i++)target.put(i,target,(int)buf[i]);}return n;});fn(o,"close",b->{gz.close();return null;});return o;}catch(Exception e){throw Context.reportRuntimeError("GZIPInputStream 构造失败");}}};
        gzipIn.setParentScope(scope);gzipIn.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.util.zip.GZIPInputStream",gzipIn);
        BaseFunction secureRandom=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){java.security.SecureRandom random=new java.security.SecureRandom();ScriptableObject o=obj();fn(o,"nextBytes",b->{byte[] buf=bytes(b[0]);random.nextBytes(buf);if(b[0] instanceof Scriptable){Scriptable target=(Scriptable)b[0];for(int i=0;i<buf.length;i++)target.put(i,target,(int)buf[i]);}return null;});fn(o,"nextInt",b->b.length>0?random.nextInt(Math.max(1,num(b,0))):random.nextInt());return o;}};
        secureRandom.setParentScope(scope);secureRandom.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.security.SecureRandom",secureRandom);
        BaseFunction uri=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){try{java.net.URI u=a.length>=4?new java.net.URI(str(a,0),null,str(a,2),null):new java.net.URI(str(a,0));ScriptableObject o=obj();fn(o,"getHost",b->u.getHost());fn(o,"getScheme",b->u.getScheme());fn(o,"getPath",b->u.getPath());fn(o,"toASCIIString",b->u.toASCIIString());fn(o,"toString",b->u.toString());return o;}catch(Exception e){throw Context.reportRuntimeError("URI 构造失败");}}};
        uri.setParentScope(scope);uri.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.net.URI",uri);
        ScriptableObject system=obj();fn(system,"currentTimeMillis",a->(double)System.currentTimeMillis());fn(system,"nanoTime",a->(double)System.nanoTime());
        fn(system,"arraycopy",a->{List<Object> src=listOf(a[0]);int srcPos=num(a,1),dstPos=num(a,3),length=num(a,4);Scriptable dst=(Scriptable)a[2];if(srcPos<0||dstPos<0||length<0||srcPos+length>src.size())throw new IndexOutOfBoundsException();Object[] copy=new Object[length];for(int i=0;i<length;i++)copy[i]=src.get(srcPos+i);for(int i=0;i<length;i++)dst.put(dstPos+i,dst,copy[i]);return null;});
        fn(system,"getProperty",a->{Map<String,String> props=new HashMap<>();props.put("os.name","Android");props.put("java.version","17");props.put("file.separator","/");props.put("line.separator","\n");props.put("user.dir","/");String value=props.get(str(a,0));return value!=null?value:a.length>1?str(a,1):null;});
        path(p,"java.lang.System",system);
        ScriptableObject thread=obj();fn(thread,"sleep",a->{long millis=a.length>0?numL(a,0):0;if(a.length>1)millis+=num(a,1)/1000000;millis=Math.max(0,Math.min(3000,millis));if(millis>0)Thread.sleep(millis);return null;});
        fn(thread,"currentThread",a->{ScriptableObject o=obj();fn(o,"getName",b->"main");fn(o,"getId",b->1);fn(o,"isAlive",b->true);fn(o,"interrupt",b->null);return o;});
        path(p,"java.lang.Thread",thread);
        BaseFunction arrayList=makeCtor(a->{List<Object> values=new ArrayList<>();if(a.length>0&&a[0] instanceof Scriptable)values.addAll(listOf(a[0]));return listFacade(values);});
        path(p,"java.util.ArrayList",arrayList);path(p,"java.util.LinkedList",arrayList);
        path(p,"java.net.URL",makeCtor(a->urlFacade(a)));
        ScriptableObject androidBase64=obj();ScriptableObject.putProperty(androidBase64,"DEFAULT",0);ScriptableObject.putProperty(androidBase64,"NO_PADDING",1);
        ScriptableObject.putProperty(androidBase64,"NO_WRAP",2);ScriptableObject.putProperty(androidBase64,"CRLF",4);ScriptableObject.putProperty(androidBase64,"URL_SAFE",8);ScriptableObject.putProperty(androidBase64,"NO_CLOSE",16);
        fn(androidBase64,"encodeToString",a->{int flags=a.length>1?num(a,1):0;String s=b64Encode(bytes(a[0]),(flags&8)!=0?1:0,(flags&1)==0);return (flags&2)!=0?s:b64Wrap(s,76,(flags&4)!=0?"\r\n":"\n",true);});
        fn(androidBase64,"encode",a->{int flags=a.length>1?num(a,1):0;String s=b64Encode(bytes(a[0]),(flags&8)!=0?1:0,(flags&1)==0);if((flags&2)==0)s=b64Wrap(s,76,(flags&4)!=0?"\r\n":"\n",true);return array(s.getBytes(Charset.forName("UTF-8")));});
        fn(androidBase64,"decode",a->array(b64Decode(a.length>0&&a[0] instanceof Scriptable?new String(bytes(a[0]),Charset.forName("UTF-8")):str(a,0))));
        path(p,"android.util.Base64",androidBase64);
        ScriptableObject cookieManager=obj();
        fn(cookieManager,"getInstance",a->{if(cookieManagerInstance==null){cookieManagerInstance=obj();ScriptableObject cm=cookieManagerInstance;
            fn(cm,"getCookie",b->{String host=hostOf(str(b,0));List<String> keys=new ArrayList<>(cookieStore.keySet());keys.sort(Comparator.comparingInt(String::length));String merged="";for(String key:keys)if(host.equals(key)||host.endsWith("."+key))merged=mergeCookiePairs(merged,cookieStore.get(key));return merged.isEmpty()?null:merged;});
            fn(cm,"setCookie",b->{String value=b.length>1?str(b,1):"";String domain=null;for(String part:value.split(";")){String segment=part.trim();if(segment.toLowerCase(Locale.ROOT).startsWith("domain="))domain=segment.substring(7).trim().replaceFirst("^\\.","").toLowerCase(Locale.ROOT);}String key=domain!=null&&!domain.isEmpty()?domain:hostOf(str(b,0));String merged=mergeCookiePairs(cookieStore.get(key),value);if(merged.isEmpty())cookieStore.remove(key);else cookieStore.put(key,merged);if(b.length>2)callCallback(b[2],Boolean.TRUE);return null;});
            fn(cm,"removeAllCookies",b->{cookieStore.clear();if(b.length>0)callCallback(b[0],Boolean.TRUE);return null;});
            fn(cm,"removeSessionCookies",b->{cookieStore.clear();if(b.length>0)callCallback(b[0],Boolean.TRUE);return null;});
            fn(cm,"removeExpiredCookies",b->{if(b.length>0)callCallback(b[0],Boolean.TRUE);return null;});
            fn(cm,"flush",b->null);fn(cm,"hasCookies",b->!cookieStore.isEmpty());fn(cm,"setAcceptCookie",b->null);fn(cm,"acceptCookie",b->true);
            fn(cm,"setAcceptThirdPartyCookies",b->null);fn(cm,"acceptThirdPartyCookies",b->false);}
            return cookieManagerInstance;});
        path(p,"android.webkit.CookieManager",cookieManager);
        ScriptableObject digestUtil=obj();fn(digestUtil,"md5Hex",a->digestHex("MD5",a));fn(digestUtil,"sha1Hex",a->digestHex("SHA-1",a));fn(digestUtil,"sha256Hex",a->digestHex("SHA-256",a));
        fn(digestUtil,"md5",a->digestHex("MD5",a));fn(digestUtil,"sha1",a->digestHex("SHA-1",a));fn(digestUtil,"sha256",a->digestHex("SHA-256",a));
        path(p,"cn.hutool.crypto.digest.DigestUtil",digestUtil);path(p,"cn.hutool.crypto.SecureUtil",digestUtil);
        BaseFunction timeoutEx=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){String message=a.length>0?str(a,0):"";ScriptableObject o=obj();ScriptableObject.putProperty(o,"message",message);ScriptableObject.putProperty(o,"name","TimeoutCancellationException");ScriptableObject.putProperty(o,"_timeoutCancellation",Boolean.TRUE);fn(o,"getMessage",b->message);fn(o,"toString",b->message.isEmpty()?"TimeoutCancellationException":"TimeoutCancellationException: "+message);return o;}public boolean hasInstance(Scriptable i){return i!=null&&Boolean.TRUE.equals(ScriptableObject.getProperty(i,"_timeoutCancellation"));}};
        timeoutEx.setParentScope(scope);timeoutEx.setPrototype(ScriptableObject.getFunctionPrototype(scope));
        path(p,"kotlinx.coroutines.TimeoutCancellationException",timeoutEx);path(p,"io.legato.app.TimeoutCancellationException",timeoutEx);path(p,"io.legato.TimeoutCancellationException",timeoutEx);
        BaseFunction inflater=makeCtor(a->{java.util.zip.Inflater inf=new java.util.zip.Inflater(a.length>0&&Context.toBoolean(a[0]));ScriptableObject o=obj();long[] total={0};
            fn(o,"setInput",b->{byte[] data=bytes(b[0]);if(b.length>=3)inf.setInput(data,num(b,1),num(b,2));else inf.setInput(data);return null;});
            fn(o,"inflate",b->{if(b.length==0){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] chunk=new byte[8192];while(!inf.finished()){int n=inf.inflate(chunk);if(n==0)break;out.write(chunk,0,n);if(out.size()>RuntimeHttp.MAX_BODY)throw new IllegalArgumentException("解压正文过大");}return array(out.toByteArray());}
                byte[] buf=new byte[Math.max(0,bytes(b[0]).length)];int off=b.length>=3?num(b,1):0,length=b.length>=3?num(b,2):buf.length;int n=inf.inflate(buf,off,length);total[0]+=n;if(total[0]>RuntimeHttp.MAX_BODY)throw new IllegalArgumentException("解压正文过大");
                if(b[0] instanceof Scriptable){Scriptable target=(Scriptable)b[0];for(int i=0;i<n;i++)target.put(off+i,target,(int)buf[off+i]);}return n;});
            fn(o,"needsInput",b->inf.needsInput());fn(o,"needsDictionary",b->inf.needsDictionary());fn(o,"finished",b->inf.finished());
            fn(o,"end",b->{inf.end();return null;});fn(o,"reset",b->{inf.reset();total[0]=0;return null;});
            fn(o,"getTotalIn",b->(double)inf.getTotalIn());fn(o,"getTotalOut",b->(double)inf.getTotalOut());
            fn(o,"getBytesRead",b->(double)inf.getBytesRead());fn(o,"getBytesWritten",b->(double)inf.getBytesWritten());return o;});
        path(p,"java.util.zip.Inflater",inflater);
        BaseFunction deflater=makeCtor(a->{int level=a.length>0&&a[0] instanceof Number?num(a,0):java.util.zip.Deflater.DEFAULT_COMPRESSION;boolean nowrap=a.length>1&&Context.toBoolean(a[1]);java.util.zip.Deflater def=new java.util.zip.Deflater(level,nowrap);ScriptableObject o=obj();
            fn(o,"setInput",b->{byte[] data=bytes(b[0]);if(b.length>=3)def.setInput(data,num(b,1),num(b,2));else def.setInput(data);return null;});
            fn(o,"finish",b->{def.finish();return null;});fn(o,"needsInput",b->def.needsInput());fn(o,"finished",b->def.finished());
            fn(o,"deflate",b->{byte[] buf=new byte[Math.max(0,bytes(b[0]).length)];int off=b.length>=3?num(b,1):0,length=b.length>=3?num(b,2):buf.length;int n=def.deflate(buf,off,length);
                if(b[0] instanceof Scriptable){Scriptable target=(Scriptable)b[0];for(int i=0;i<n;i++)target.put(off+i,target,(int)buf[off+i]);}return n;});
            fn(o,"end",b->{def.end();return null;});fn(o,"reset",b->{def.reset();return null;});
            fn(o,"getTotalIn",b->(double)def.getTotalIn());fn(o,"getTotalOut",b->(double)def.getTotalOut());return o;});
        path(p,"java.util.zip.Deflater",deflater);
    }
    BaseFunction bytesConstructor(){BaseFunction f=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){ScriptableObject o=obj();Object encoded=array(bytes(a[0]));String algorithm=a.length>1?str(a,1):null;ScriptableObject.putProperty(o,"bytes",encoded);if(algorithm!=null)ScriptableObject.putProperty(o,"algorithm",algorithm);fn(o,"getEncoded",b->encoded);fn(o,"getIV",b->encoded);fn(o,"getAlgorithm",b->algorithm);return o;}};f.setParentScope(scope);f.setPrototype(ScriptableObject.getFunctionPrototype(scope));return f;}
}
