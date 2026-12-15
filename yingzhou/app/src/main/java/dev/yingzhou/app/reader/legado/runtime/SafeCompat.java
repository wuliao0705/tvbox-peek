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
        ScriptableObject jsoup=obj();fn(jsoup,"parse",a->node(Jsoup.parse(str(a,0))));fn(jsoup,"parseBodyFragment",a->node(Jsoup.parseBodyFragment(str(a,0))));path(p,"org.jsoup.Jsoup",jsoup);
        BaseFunction bi=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){return box(a.length>1&&a[1] instanceof Scriptable?new BigInteger(num(a,0),bytes(a[1])):new BigInteger(str(a,0),a.length>1?num(a,1):10));}public boolean hasInstance(Scriptable i){return i instanceof BigBox;}};
        bi.setParentScope(scope);bi.setPrototype(ScriptableObject.getFunctionPrototype(scope));fn(bi,"valueOf",a->box(new BigInteger(str(a,0).replaceAll("\\.0$",""))));ScriptableObject.putProperty(bi,"ONE",box(BigInteger.ONE));path(p,"java.math.BigInteger",bi);
        BaseFunction string=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){return SafeCompat.this.string(a.length>0&&a[0] instanceof Scriptable?new String(bytes(a[0]),Charset.forName(a.length>1?str(a,1):"UTF-8")):str(a,0));}};string.setParentScope(scope);string.setPrototype(ScriptableObject.getFunctionPrototype(scope));fn(string,"valueOf",a->str(a,0));path(p,"java.lang.String",string);path(p,"java.lang.Byte",obj());
        ScriptableObject md=obj();fn(md,"getInstance",a->{String algorithm=str(a,0);if(!Arrays.asList("MD5","SHA-1","SHA-256","SHA-512").contains(algorithm))throw new IllegalArgumentException();ScriptableObject d=obj();fn(d,"digest",b->array(MessageDigest.getInstance(algorithm).digest(bytes(b[0]))));return d;});path(p,"java.security.MessageDigest",md);
        ScriptableObject uuid=obj();fn(uuid,"randomUUID",a->UUID.randomUUID().toString());path(p,"java.util.UUID",uuid);
        BaseFunction hashmap=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){Map<String,Object> values=new LinkedHashMap<>();ScriptableObject map=obj();fn(map,"put",b->values.put(str(b,0),b.length>1?b[1]:null));fn(map,"get",b->values.get(str(b,0)));fn(map,"remove",b->values.remove(str(b,0)));fn(map,"containsKey",b->values.containsKey(str(b,0)));fn(map,"size",b->values.size());return map;}};hashmap.setParentScope(scope);hashmap.setPrototype(ScriptableObject.getFunctionPrototype(scope));path(p,"java.util.HashMap",hashmap);
        ScriptableObject arrays=obj();fn(arrays,"copyOfRange",a->array(Arrays.copyOfRange(bytes(a[0]),num(a,1),num(a,2))));path(p,"java.util.Arrays",arrays);
        ScriptableObject b64=obj();fn(b64,"getEncoder",a->{ScriptableObject o=obj();fn(o,"encodeToString",b->RuntimeBase64.encode(bytes(b[0]),false));return o;});fn(b64,"getDecoder",a->{ScriptableObject o=obj();fn(o,"decode",b->array(RuntimeBase64.decode(str(b,0))));return o;});path(p,"java.util.Base64",b64);
        BaseFunction key=bytesConstructor(),iv=bytesConstructor();path(p,"javax.crypto.spec.SecretKeySpec",key);path(p,"javax.crypto.spec.IvParameterSpec",iv);
        ScriptableObject cipher=obj();ScriptableObject.putProperty(cipher,"ENCRYPT_MODE",1);ScriptableObject.putProperty(cipher,"DECRYPT_MODE",2);fn(cipher,"getInstance",a->{String algorithm=str(a,0);if(!Arrays.asList("AES/CBC/PKCS5Padding","AES/ECB/PKCS5Padding","AES/CBC/NoPadding").contains(algorithm))throw new IllegalArgumentException();Cipher c=Cipher.getInstance(algorithm);ScriptableObject o=obj();fn(o,"init",b->{byte[] k=bytes(ScriptableObject.getProperty((Scriptable)b[1],"bytes"));SecretKeySpec ks=new SecretKeySpec(k,"AES");if(b.length>2)c.init(num(b,0),ks,new IvParameterSpec(bytes(ScriptableObject.getProperty((Scriptable)b[2],"bytes"))));else c.init(num(b,0),ks);return null;});fn(o,"doFinal",b->array(c.doFinal(bytes(b[0]))));return o;});path(p,"javax.crypto.Cipher",cipher);path(p,"java.security.SecureRandom",obj());
    }
    BaseFunction bytesConstructor(){BaseFunction f=new BaseFunction(){public Scriptable construct(Context c,Scriptable s,Object[] a){ScriptableObject o=obj();ScriptableObject.putProperty(o,"bytes",array(bytes(a[0])));return o;}};f.setParentScope(scope);f.setPrototype(ScriptableObject.getFunctionPrototype(scope));return f;}
}
