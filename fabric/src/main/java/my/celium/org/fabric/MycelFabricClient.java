package my.celium.org.fabric;

import net.fabricmc.api.ClientModInitializer;

/**
 * Fabric client entrypoint: registers clientbound packet handlers.
 * Config screens reach players through {@link MycelModMenu}.
 */
public final class MycelFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        FabricNetworking.flushClient();
    }
}
