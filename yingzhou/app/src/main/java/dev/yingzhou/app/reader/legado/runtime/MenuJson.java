package dev.yingzhou.app.reader.legado.runtime;

/** Some Archive exports contain literal line breaks inside quoted menu data. */
final class MenuJson {
    private MenuJson() { }
    static String escapeLines(String raw) {
        StringBuilder out=new StringBuilder(raw.length());
        boolean quoted=false, escaped=false;
        for(int i=0;i<raw.length();i++) {
            char c=raw.charAt(i);
            if (quoted && !escaped && (c=='\n'||c=='\r'||c=='\t')) {
                out.append(c=='\n'?"\\n":c=='\r'?"\\r":"\\t");
            } else out.append(c);
            if (!escaped && c=='"') quoted=!quoted;
            escaped=quoted && !escaped && c=='\\';
        }
        return out.toString();
    }
}
