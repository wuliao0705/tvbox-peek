package dev.yingzhou.app.reader.legado.runtime;

import java.io.ByteArrayOutputStream;

/** API-24 safe base64, accepting URL-safe or standard alphabet with optional padding. */
final class RuntimeBase64 {
    private static final String ALPHABET="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    static String encode(byte[] bytes,boolean url){StringBuilder b=new StringBuilder((bytes.length+2)/3*4);for(int i=0;i<bytes.length;i+=3){int n=(bytes[i]&255)<<16;int remain=bytes.length-i;if(remain>1)n|=(bytes[i+1]&255)<<8;if(remain>2)n|=bytes[i+2]&255;b.append(ALPHABET.charAt((n>>>18)&63)).append(ALPHABET.charAt((n>>>12)&63));b.append(remain>1?ALPHABET.charAt((n>>>6)&63):'=');b.append(remain>2?ALPHABET.charAt(n&63):'=');}String result=b.toString();return url?result.replace('+','-').replace('/','_').replace("=",""):result;}
    static byte[] decode(String value){if(value.length()>4*RuntimeHttp.MAX_BODY)throw new IllegalArgumentException("Base64 过长");ByteArrayOutputStream out=new ByteArrayOutputStream();int bits=0,n=0;for(int i=0;i<value.length();i++){char c=value.charAt(i);if(Character.isWhitespace(c))continue;if(c=='=')break;if(c=='-')c='+';if(c=='_')c='/';int v=ALPHABET.indexOf(c);if(v<0)throw new IllegalArgumentException("Base64 无效");n=(n<<6)|v;bits+=6;if(bits>=8){bits-=8;out.write((n>>>bits)&255);}}return out.toByteArray();}
}
