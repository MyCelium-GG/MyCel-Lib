package my.celium.org.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import my.celium.org.Mycel;
import my.celium.org.TestPlatform;
import my.celium.org.config.ConfigBuilder;
import my.celium.org.config.MycelConfig;
import my.celium.org.internal.PlatformHolder;
import my.celium.org.metadata.ModMetadata;
import my.celium.org.util.TextUtil;

class MycelRootCommandTest {
    @BeforeAll
    static void setUp(@TempDir Path dir) {
        PlatformHolder.setForTesting(new TestPlatform(dir));
        Mycel.registerMod(ModMetadata.builder("rootcmd_plain", "Plain Mod", "1.0.0").build());
        ConfigBuilder builder = Mycel.config(
                Mycel.registerMod(ModMetadata.builder("rootcmd_config", "Config Mod", "1.0.0").build()));
        builder.booleanValue("on", true, "d");
        builder.build();
    }

    @Test
    void aModWithoutSettingsIsNotCalledUnknown() {
        assertTrue(TextUtil.plain(MycelRootCommand.noConfig("rootcmd_plain")).endsWith("Plain Mod has no settings."));
        assertTrue(TextUtil.plain(MycelRootCommand.noConfig("nope")).contains("No Mycel mod called 'nope'"));
    }

    @Test
    void onlyModsWithAConfigAreListed() {
        List<String> ids = Mycel.getConfigs().stream().map(MycelConfig::modId).toList();
        assertTrue(ids.contains("rootcmd_config"));
        assertFalse(ids.contains("rootcmd_plain"));
        assertEquals(1, ids.stream().filter("rootcmd_config"::equals).count());
    }
}
