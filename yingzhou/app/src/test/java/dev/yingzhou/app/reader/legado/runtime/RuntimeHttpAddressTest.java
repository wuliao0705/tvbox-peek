package dev.yingzhou.app.reader.legado.runtime;

import org.junit.Test;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class RuntimeHttpAddressTest {
    @Test public void mixedPrivateAndPublicDnsKeepsPublic() throws Exception {
        List<InetAddress> mixed = Arrays.asList(
            InetAddress.getByName("192.168.1.1"),
            InetAddress.getByName("fd00::1"),
            InetAddress.getByName("8.8.8.8"));
        List<InetAddress> out = RuntimeHttp.publicAddresses(mixed);
        assertEquals(1, out.size());
        assertEquals("8.8.8.8", out.get(0).getHostAddress());
    }
    @Test(expected = IllegalArgumentException.class)
    public void privateOnlyDnsStillBlocked() throws Exception {
        RuntimeHttp.publicAddresses(Arrays.asList(InetAddress.getByName("10.0.0.1")));
    }
}
