package my.celium.org.fabric;

import java.util.HashMap;
import java.util.Map;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

import my.celium.org.Mycel;
import my.celium.org.client.ClientHooks;
import my.celium.org.config.MycelConfig;

/**
 * Gives every mod with a Mycel config its settings button in Mod Menu. Only Mod Menu loads this
 * class, so it stays optional. A mod that brings its own Mod Menu screen keeps it.
 */
public final class MycelModMenu implements ModMenuApi {
    /** Mod Menu asks again whenever it looks for a screen, so mods that start after Mycel are included. */
    @Override
    public Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
        Map<String, ConfigScreenFactory<?>> screens = new HashMap<>();
        for (MycelConfig config : Mycel.getConfigs()) {
            if (!config.values().isEmpty()) {
                screens.put(config.modId(), parent -> ClientHooks.createConfigScreen(parent, config));
            }
        }
        return screens;
    }
}
