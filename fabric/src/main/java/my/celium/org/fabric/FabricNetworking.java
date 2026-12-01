package my.celium.org.fabric;

import java.util.HashSet;
import java.util.Set;

import my.celium.org.internal.Guard;
import my.celium.org.internal.NetworkHooks;
import my.celium.org.network.MycelNetwork;
import my.celium.org.network.PacketContext;
import my.celium.org.network.PacketDefinition;
import my.celium.org.network.PacketDirection;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Fabric networking wiring. Packets registered past Mycel's own entrypoint are
 * wired as they come; the flush methods stay public for mods that call them.
 */
public final class FabricNetworking {
    private static final Set<Identifier> SERVERBOUND = new HashSet<>();
    private static final Set<Identifier> SERVERBOUND_TYPES = new HashSet<>();
    private static final Set<Identifier> CLIENTBOUND_TYPES = new HashSet<>();
    private static final Set<Identifier> CLIENTBOUND_HANDLERS = new HashSet<>();

    private static boolean clientReady;

    private FabricNetworking() {
    }

    /** Packets registered after Mycel's entrypoint: wire them right away. */
    private static synchronized void late(PacketDefinition<?> definition) {
        wire(definition);
        if (clientReady) {
            wireClient(definition);
        }
    }

    /** Registers serverbound packets (call from the main entrypoint; idempotent). */
    public static synchronized void flush() {
        NetworkHooks.setPresence((player, id) -> ServerPlayNetworking.canSend(player, id));
        NetworkHooks.setOnRegister(FabricNetworking::late);
        for (PacketDefinition<?> definition : MycelNetwork.definitions()) {
            wire(definition);
        }
    }

    /** One packet that cannot be registered must not keep the others from working. */
    private static void wire(PacketDefinition<?> definition) {
        Guard.run("Registering packet " + definition.id(), () -> {
            if (definition.direction() == PacketDirection.TO_SERVER) {
                registerServerbound(definition);
            } else {
                registerClientboundType(definition);
            }
        });
    }

    private static void wireClient(PacketDefinition<?> definition) {
        Guard.run("Registering packet " + definition.id(), () -> {
            if (definition.direction() == PacketDirection.TO_CLIENT) {
                registerClientboundHandler(definition);
            } else {
                registerServerboundType(definition);
            }
        });
    }

    /** Registers clientbound handlers (call from the client entrypoint; idempotent). */
    public static synchronized void flushClient() {
        NetworkHooks.setServerPresence(ClientPlayNetworking::canSend);
        clientReady = true;
        for (PacketDefinition<?> definition : MycelNetwork.definitions()) {
            wireClient(definition);
        }
    }

    private static <T extends CustomPacketPayload> void registerServerbound(PacketDefinition<T> definition) {
        registerServerboundType(definition);
        if (!SERVERBOUND.add(definition.id())) {
            return;
        }
        ServerPlayNetworking.registerGlobalReceiver(definition.type(), (payload, context) -> {
            PacketContext ctx = new PacketContext(PacketDirection.TO_SERVER, context.server(), context.player());
            context.server().execute(() -> NetworkHooks.handle(definition, payload, ctx));
        });
    }

    private static <T extends CustomPacketPayload> void registerServerboundType(PacketDefinition<T> definition) {
        // flush() and flushClient() both reach here on a client; Fabric throws
        // "already registered" on the second call.
        if (!SERVERBOUND_TYPES.add(definition.id())) {
            return;
        }
        PayloadTypeRegistry.serverboundPlay().register(definition.type(), definition.codec());
    }

    private static <T extends CustomPacketPayload> void registerClientboundType(PacketDefinition<T> definition) {
        if (!CLIENTBOUND_TYPES.add(definition.id())) {
            return;
        }
        PayloadTypeRegistry.clientboundPlay().register(definition.type(), definition.codec());
    }

    private static <T extends CustomPacketPayload> void registerClientboundHandler(PacketDefinition<T> definition) {
        registerClientboundType(definition);
        if (!CLIENTBOUND_HANDLERS.add(definition.id())) {
            return;
        }
        ClientPlayNetworking.registerGlobalReceiver(definition.type(), (payload, context) -> {
            PacketContext ctx = new PacketContext(PacketDirection.TO_CLIENT, null, null);
            context.client().execute(() -> NetworkHooks.handle(definition, payload, ctx));
        });
    }
}
