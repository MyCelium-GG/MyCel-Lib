package my.celium.org.forge;

import java.util.HashSet;
import java.util.Set;

import my.celium.org.Mycel;
import my.celium.org.internal.NetworkHooks;
import my.celium.org.logging.MycelLog;
import my.celium.org.network.MycelNetwork;
import my.celium.org.network.PacketContext;
import my.celium.org.network.PacketDefinition;
import my.celium.org.network.PacketDirection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.Channel;
import net.minecraftforge.network.ChannelBuilder;
import net.minecraftforge.network.payload.PayloadFlow;
import net.minecraftforge.network.payload.PayloadProtocol;

/**
 * Forge networking wiring over {@code ChannelBuilder.payloadChannel()}.
 *
 * <p>Mycel owns one shared play channel ({@code mycel}, protocol v1) and
 * registers every {@link MycelNetwork} definition on it. The channel is built
 * during {@code FMLCommonSetupEvent} - after every mod constructor ran, so
 * dependent mods' packets are included - and handlers are scheduled onto the
 * game thread via {@code enqueueWork}. Handler lambdas are server-safe;
 * client-only behaviour lives in the mod-provided handler.
 *
 * <p>The channel is optional both ways, so a client with Mycel can join a
 * server without it and the other way round. Every Mycel packet shares the
 * channel, so {@code MycelNetwork.canSend} can only tell whether the other side has
 * Mycel, not one particular mod.
 */
public final class ForgeNetworking {
    private static final Set<Identifier> REGISTERED = new HashSet<>();
    private static volatile boolean built;
    private static PayloadFlow<RegistryFriendlyByteBuf, CustomPacketPayload> serverFlow;
    private static PayloadFlow<RegistryFriendlyByteBuf, CustomPacketPayload> clientFlow;
    private static volatile Channel<CustomPacketPayload> channel;

    private ForgeNetworking() {
    }

    /** Hooks channel creation into mod setup. Called once from {@code MycelForge}. */
    public static void init(BusGroup modBusGroup) {
        FMLCommonSetupEvent.getBus(modBusGroup).addListener(ForgeNetworking::onSetup);
    }

    private static void onSetup(FMLCommonSetupEvent event) {
        flushAndBuild();
    }

    private static synchronized void flushAndBuild() {
        if (built) {
            return;
        }
        PayloadProtocol<RegistryFriendlyByteBuf, CustomPacketPayload> play = ChannelBuilder
                .named(Mycel.MOD_ID)
                .networkProtocolVersion(1)
                .acceptedVersions(Channel.VersionTest.exact(1))
                .optional()
                .payloadChannel()
                .play();
        serverFlow = play.serverbound();
        clientFlow = play.clientbound();
        int serverCount = 0;
        int clientCount = 0;
        for (PacketDefinition<?> definition : MycelNetwork.definitions()) {
            if (definition.direction() == PacketDirection.TO_SERVER) {
                if (registerServerbound(serverFlow, definition)) {
                    serverCount++;
                }
            } else {
                if (registerClientbound(clientFlow, definition)) {
                    clientCount++;
                }
            }
        }
        // Both flows belong to one builder: build() creates the whole channel,
        // and calling it once per flow would register every handler twice.
        if (serverCount + clientCount > 0) {
            channel = serverFlow.build();
        }
        built = true;
        NetworkHooks.setOnRegister(late -> MycelLog.error(
                "Packet {} was registered after the network setup and will not work; register it in the mod constructor",
                late.id()));
        NetworkHooks.setPresence((player, id) -> {
            Channel<CustomPacketPayload> current = channel;
            return current != null && current.isRemotePresent(player.connection.getConnection());
        });
        // Forge's play channel only encodes payloads sent through it.
        NetworkHooks.setSenders(
                (player, payload) -> channel.send(payload, player.connection.getConnection()),
                payload -> channel.send(payload,
                        net.minecraft.client.Minecraft.getInstance().getConnection().getConnection()));
        // Only ever asked on the client, so the client class stays unloaded on servers.
        NetworkHooks.setServerPresence(id -> {
            Channel<CustomPacketPayload> current = channel;
            var connection = net.minecraft.client.Minecraft.getInstance().getConnection();
            return current != null && connection != null && current.isRemotePresent(connection.getConnection());
        });
    }

    private static <T extends CustomPacketPayload> boolean registerServerbound(
            PayloadFlow<RegistryFriendlyByteBuf, CustomPacketPayload> flow, PacketDefinition<T> definition) {
        if (!REGISTERED.add(definition.id())) {
            return false;
        }
        flow.add(definition.type(), adapt(definition.codec()), (payload, context) -> {
            context.enqueueWork(() -> {
                try {
                    Player sender = context.getSender();
                    ServerPlayer serverPlayer = sender instanceof ServerPlayer player ? player : null;
                    MinecraftServer server = sender != null && sender.level() instanceof ServerLevel level
                            ? level.getServer()
                            : null;
                    NetworkHooks.handle(definition, payload, new PacketContext(PacketDirection.TO_SERVER, server, serverPlayer));
                } catch (RuntimeException e) {
                    MycelLog.warn("Serverbound packet {} failed", definition.id(), e);
                }
            });
            // Unhandled payloads are dispatched again on the game thread, from a buffer already read.
            context.setPacketHandled(true);
        });
        return true;
    }

    private static <T extends CustomPacketPayload> boolean registerClientbound(
            PayloadFlow<RegistryFriendlyByteBuf, CustomPacketPayload> flow, PacketDefinition<T> definition) {
        if (!REGISTERED.add(definition.id())) {
            return false;
        }
        flow.add(definition.type(), adapt(definition.codec()), (payload, context) -> {
            context.enqueueWork(() -> {
                try {
                    NetworkHooks.handle(definition, payload, new PacketContext(PacketDirection.TO_CLIENT, null, null));
                } catch (RuntimeException e) {
                    MycelLog.warn("Clientbound packet {} failed", definition.id(), e);
                }
            });
            context.setPacketHandled(true);
        });
        return true;
    }

    /** Adapts a plain-buffer codec to the registry-buffer variant Forge's play phase uses. */
    private static <T extends CustomPacketPayload> StreamCodec<RegistryFriendlyByteBuf, T> adapt(
            StreamCodec<net.minecraft.network.FriendlyByteBuf, T> codec) {
        return StreamCodec.of(codec::encode, codec::decode);
    }
}
