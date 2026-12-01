package my.celium.org.diag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MycelDumpTest {
    @Test
    void redactsAddressesButKeepsLoopbackAndVersions() {
        String out = MycelDump.redact("Steve[/203.0.113.42:51234] logged in; bound to 127.0.0.1 and 0.0.0.0, NeoForge 26.3.0.1-beta, mod v1.0.2.3");
        assertFalse(out.contains("203.0.113.42"), out);
        assertTrue(out.contains("<ip>:51234"), out);
        assertTrue(out.contains("127.0.0.1"), out);
        assertTrue(out.contains("0.0.0.0"), out);
        assertTrue(out.contains("26.3.0.1-beta"), out);
        assertTrue(out.contains("v1.0.2.3"), out);
    }

    @Test
    void redactsIpv6() {
        String out = MycelDump.redact("from /2001:db8:85a3:0:0:8a2e:370:7334 at 12:34:56");
        assertFalse(out.contains("2001:db8"), out);
        assertTrue(out.contains("12:34:56"), out);
    }

    @Test
    void redactsTokens() {
        String out = MycelDump.redact("--username Steve --accessToken eyJhbGciOi.abc.def --version 26.3");
        assertFalse(out.contains("eyJhbGciOi"), out);
        assertTrue(out.contains("--accessToken <redacted>"), out);
        assertTrue(out.contains("--version 26.3"), out);
    }

    @Test
    void redactsHomeFolder() {
        String home = System.getProperty("user.home");
        String out = MycelDump.redact("Loading " + home + "/.minecraft/mods/x.jar");
        assertEquals("Loading ~/.minecraft/mods/x.jar", out);
    }

    @Test
    void readsPasteKeyFromBodyOrLocation() {
        assertEquals("6IvVPnXHVn", MycelDump.keyOf("{\"key\":\"6IvVPnXHVn\"}", null));
        assertEquals("abc123", MycelDump.keyOf("not json", "abc123"));
        assertNull(MycelDump.keyOf("{\"key\":\"../evil\"}", null));
        assertNull(MycelDump.keyOf("", null));
    }

    @Test
    void tailStartsAtWholeLine(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("latest.log");
        Files.writeString(file, "first line\nsecond line\nthird\n", StandardCharsets.UTF_8);
        assertEquals("third\n", MycelDump.tail(file, 10));
        assertEquals("first line\nsecond line\nthird\n", MycelDump.tail(file, 1000));
    }

    @Test
    void redactsShortIpv6ButNotJavaOrLoopback() {
        String out = MycelDump.redact("from [2001:db8::1]:25565 and fe80::1ff:fe23:4567:890a, loopback ::1, Foo::bar, Add::add, 12:34:56");
        assertFalse(out.contains("2001:db8"), out);
        assertFalse(out.contains("fe80"), out);
        for (String kept : new String[] {"loopback ::1", "Foo::bar", "Add::add", "12:34:56"}) {
            assertTrue(out.contains(kept), out);
        }
    }

    @Test
    void redactsCredentialsAndUserFolders() {
        String out = MycelDump.redact("""
                password=hunter2 "apiKey": "abc123" Authorization: Bearer s3cr3t
                https://discord.com/api/webhooks/123/verysecret
                jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig
                C:\\Users\\Anna\\mods and C:/Users/Ben/x and /home/carla/x and /Users/dora/x https://a.com/home/page
                """);
        for (String secret : new String[] {"hunter2", "abc123", "s3cr3t", "verysecret", "eyJ", "Anna", "Ben", "carla", "dora"}) {
            assertFalse(out.contains(secret), secret + " in " + out);
        }
        assertTrue(out.contains("https://a.com/home/page"), out);
    }

    @Test
    void uploadsStillWorkAfterAWorldWasLeft() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] answer = "{\"key\":\"abcd1234\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(201, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
        var target = java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/post");
        try {
            assertEquals("abcd1234", MycelDump.upload(target, "{}").get());
            my.celium.org.internal.MycelExecutors.drain();
            assertEquals("abcd1234", MycelDump.upload(target, "{}").get());
            assertTrue(MycelDump.cooldownSeconds() > 0);
        } finally {
            server.stop(0);
        }
        // Nobody listens there any more: it fails, and does not make the player wait.
        org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class,
                () -> MycelDump.upload(target, "{}").get());
        assertEquals(0, MycelDump.cooldownSeconds());
    }
}
