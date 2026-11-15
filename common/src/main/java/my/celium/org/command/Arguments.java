package my.celium.org.command;

import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import my.celium.org.internal.ArgumentsCompat;

/**
 * Command argument types that work on every Minecraft line. From 26.4 on, the server only accepts
 * Minecraft's own argument types in the command tree ({@code StringArgumentType.word()} fails with
 * "Invalid argument type"), while 26.1 to 26.3 only know Brigadier's. Build arguments with these and
 * read them back as before, for example with {@code StringArgumentType.getString(context, "name")}.
 *
 * <pre>{@code
 * Commands.argument("player", Arguments.word())
 * Commands.argument("amount", Arguments.integer(1, 64))
 * Commands.argument("home", Arguments.word()).suggests(Arguments.suggest((asker, context, builder) -> {
 *     for (String home : homesOf(asker.player())) builder.suggest(home);
 *     return builder.buildFuture();
 * }))
 * }</pre>
 *
 * <p>Suggestions go through {@link #suggest}: 26.4 refuses plain {@code SuggestionProvider} lambdas
 * ("Invalid suggestion type") and no longer hands them a {@code CommandSourceStack}.
 *
 * @since 1.7.0
 */
public final class Arguments {
    private Arguments() {
    }

    /** One word: letters, digits and {@code _ - . +}. */
    public static ArgumentType<String> word() {
        return ArgumentsCompat.word();
    }

    /** One word, or a quoted string with spaces. */
    public static ArgumentType<String> string() {
        return ArgumentsCompat.string();
    }

    /** Everything to the end of the command. */
    public static ArgumentType<String> greedyString() {
        return ArgumentsCompat.greedyString();
    }

    public static ArgumentType<Integer> integer() {
        return ArgumentsCompat.integer(Integer.MIN_VALUE, Integer.MAX_VALUE);
    }

    public static ArgumentType<Integer> integer(int min) {
        return ArgumentsCompat.integer(min, Integer.MAX_VALUE);
    }

    public static ArgumentType<Integer> integer(int min, int max) {
        return ArgumentsCompat.integer(min, max);
    }

    public static ArgumentType<Double> doubleArg() {
        return ArgumentsCompat.doubleArg(-Double.MAX_VALUE, Double.MAX_VALUE);
    }

    public static ArgumentType<Double> doubleArg(double min) {
        return ArgumentsCompat.doubleArg(min, Double.MAX_VALUE);
    }

    public static ArgumentType<Double> doubleArg(double min, double max) {
        return ArgumentsCompat.doubleArg(min, max);
    }

    /** {@code true} or {@code false}. */
    public static ArgumentType<Boolean> bool() {
        return ArgumentsCompat.bool();
    }

    /**
     * Tab suggestions that work on every line. Read typed arguments from {@code context} as usual
     * ({@code StringArgumentType.getString(context, "name")}); who is typing is in {@code asker}.
     */
    public static SuggestionProvider<CommandSourceStack> suggest(Suggester suggester) {
        return ArgumentsCompat.suggest(suggester);
    }

    /** Computes tab suggestions. */
    @FunctionalInterface
    public interface Suggester {
        CompletableFuture<Suggestions> suggest(Asker asker, CommandContext<?> context, SuggestionsBuilder builder)
                throws CommandSyntaxException;
    }

    /**
     * Who asks for suggestions.
     *
     * @param server the server
     * @param entity the entity typing the command, or {@code null} for the console
     */
    public record Asker(MinecraftServer server, Entity entity) {
        /** The player typing the command, or {@code null}. */
        public ServerPlayer player() {
            return entity instanceof ServerPlayer player ? player : null;
        }
    }
}
