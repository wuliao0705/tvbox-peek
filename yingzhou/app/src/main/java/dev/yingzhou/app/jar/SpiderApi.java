package com.github.catvod.crawler;

import com.google.gson.JsonArray;

/** Host callbacks referenced by the real cnb JAR. Unsupported services fail visibly. */
public abstract class SpiderApi {
    public abstract String getAddress(boolean local);
    public abstract String getPort();
    public abstract void log(String message);
    public abstract String multiReq(JsonArray requests);
    public abstract String webParse(String url, String headers);
}
