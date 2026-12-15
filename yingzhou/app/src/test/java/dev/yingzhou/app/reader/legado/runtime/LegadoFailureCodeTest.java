package dev.yingzhou.app.reader.legado.runtime;

import org.junit.Test;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.Scriptable;
import static org.junit.Assert.*;

public class LegadoFailureCodeTest {
    private RhinoException thrown(String message) {
        Context cx=Context.enter();
        cx.setOptimizationLevel(-1);
        try {
            Scriptable scope=cx.initSafeStandardObjects();
            scope.put("message",scope,message);
            cx.evaluateString(scope,"throw new Error(message)","private-library",1,null);
            throw new AssertionError("Expected script error");
        } catch (RhinoException error) { return error; }
        finally { Context.exit(); }
    }
    @Test public void actualRhinoErrorIdentifiesAccountLoginGate() {
        String code=LegadoRuntime.scriptFailureCode(thrown("请先到书源登录设置，用自己的番茄账号完成官方登录"));
        assertEquals("login_required",code);
        LegadoRuntime.Failure failure=new LegadoRuntime.Failure("list",code);
        assertTrue(failure.getMessage().contains("登录设置"));
        assertEquals("list",failure.stage);
    }
    @Test public void actualRhinoErrorIdentifiesMissingDeviceIdentity() {
        assertEquals("device_identity",LegadoRuntime.scriptFailureCode(thrown("官方设备注册未返回有效身份，已停止")));
        assertTrue(new LegadoRuntime.Failure("list","device_identity").getMessage().contains("设备身份"));
    }
    @Test public void deviceCooldownAndCacheMismatchAreClassified() {
        assertEquals("device_cooldown",LegadoRuntime.scriptFailureCode(thrown("设备初始化刚尝试过，请10分钟后手动再试")));
        assertEquals("device_identity",LegadoRuntime.scriptFailureCode(thrown("官方设备注册返回空响应，已停止")));
        assertEquals("cache_mismatch",LegadoRuntime.scriptFailureCode(thrown("书单缓存不匹配，请刷新发现")));
        assertTrue(new LegadoRuntime.Failure("list","device_cooldown").getMessage().contains("10分钟"));
    }
    @Test public void arbitraryScriptTextNeverReachesPublicFailure() {
        String raw="https://private.example/path?token=fixture-only-value";
        String code=LegadoRuntime.scriptFailureCode(thrown(raw));
        assertEquals("js",code);
        String shown=new LegadoRuntime.Failure("list",code).getMessage();
        assertFalse(shown.contains(raw)); assertFalse(shown.contains("fixture-only-value"));
    }
    @Test public void similarUntrustedMessagesAreNotTreatedAsKnownGates() {
        assertEquals("js",LegadoRuntime.scriptFailureCode(thrown("请先到书源登录设置，用自己的番茄账号完成官方登录附带任意数据")));
        assertEquals("js",LegadoRuntime.scriptFailureCode(thrown("官方设备注册未返回有效身份，已停止 / private")));
    }
}
