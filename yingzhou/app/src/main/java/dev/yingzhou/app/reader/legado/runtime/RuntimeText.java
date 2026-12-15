package dev.yingzhou.app.reader.legado.runtime;

final class RuntimeText {
    private RuntimeText() { }
    static String join(String separator,Iterable<?> values){StringBuilder b=new StringBuilder();boolean first=true;for(Object value:values){if(!first)b.append(separator);first=false;b.append(value==null?"":value);}return b.toString();}
}
