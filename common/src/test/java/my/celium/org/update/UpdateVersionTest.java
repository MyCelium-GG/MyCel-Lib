package my.celium.org.update;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UpdateVersionTest {
    @Test
    void numericSegmentsCompareNumerically() {
        assertTrue(UpdateChecker.compareVersions("1.2.0", "1.1.9") > 0);
        assertTrue(UpdateChecker.compareVersions("1.10.0", "1.9.9") > 0);
        assertEquals(0, UpdateChecker.compareVersions("1.2", "1.2.0"));
        assertTrue(UpdateChecker.compareVersions("1.2.1", "1.2") > 0);
        assertTrue(UpdateChecker.compareVersions("2.0.0", "10.0.0") < 0);
    }

    @Test
    void qualifiersLoseToReleases() {
        assertTrue(UpdateChecker.compareVersions("1.2.0", "1.2.0-beta") > 0);
        assertTrue(UpdateChecker.compareVersions("1.2.0-beta", "1.2.0-alpha") > 0);
        assertEquals(0, UpdateChecker.compareVersions("1.0.0", "1.0.0"));
    }

    @Test
    void tolerantOfOddInputs() {
        assertEquals(0, UpdateChecker.compareVersions("1", "1.0.0.0"));
        assertTrue(UpdateChecker.compareVersions("1.0.1", "1.0.0-anything") > 0);
    }

    @Test
    void numbersInsideNamesAndLongNumbers() {
        assertTrue(UpdateChecker.compareVersions("1.0-beta10", "1.0-beta9") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0-rc.10", "1.0-rc.9") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0.20261130123456", "1.0.20261129123456") > 0);
        assertTrue(UpdateChecker.compareVersions("v1.2.0", "1.1.0") > 0);
        assertEquals(0, UpdateChecker.compareVersions("1.2.0+26.3", "1.2.0"));
        assertEquals(0, UpdateChecker.compareVersions("", ""));
    }

    @Test
    void documentsOnlyYieldPlainVersionsAndWebLinks() {
        var mod = my.celium.org.metadata.ModMetadata.builder("updatetest", "T", "1.0.0").build();
        UpdateResult good = UpdateChecker.parse(mod, "{\"version\":\"1.1.0\",\"url\":\"https://example.com/x\"}", 5);
        assertTrue(good.updateAvailable());
        assertEquals("https://example.com/x", good.url());
        for (String url : new String[] {"javascript:alert(1)", "file:///etc/passwd", "not a url", "https://", ""}) {
            var json = new com.google.gson.JsonObject();
            json.addProperty("version", "1.1.0");
            json.addProperty("url", url);
            assertEquals(null, UpdateChecker.parse(mod, json.toString(), 5).url(), url);
        }
        for (String version : new String[] {"", "1.0 \u00a7cred", "x".repeat(65), "1.0\n2"}) {
            var json = new com.google.gson.JsonObject();
            json.addProperty("version", version);
            org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                    () -> UpdateChecker.parse(mod, json.toString(), 5), version);
        }
    }

    @Test
    void comparingIsAConsistentOrder() {
        String[] all = {"", "1", "1.0", "v1.0", "1.0.0-beta", "1.0-beta9", "1.0-beta10", "1.0-rc.1", "1.0.1", "1.10", "1.9",
            "1.0+26.3", "1.0.a1", "1.0.a01", "1.0.a-", "1.0.a_b", "2", "2.0-SNAPSHOT", "x", "1..2", "99999999999999999999"};
        for (String a : all) {
            assertEquals(0, UpdateChecker.compareVersions(a, a), a);
            for (String b : all) {
                int ab = Integer.signum(UpdateChecker.compareVersions(a, b));
                assertEquals(-ab, Integer.signum(UpdateChecker.compareVersions(b, a)), a + " / " + b);
                for (String c : all) {
                    if (ab <= 0 && UpdateChecker.compareVersions(b, c) <= 0) {
                        assertTrue(UpdateChecker.compareVersions(a, c) <= 0, a + " / " + b + " / " + c);
                    }
                }
            }
        }
    }
}
