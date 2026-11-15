package my.celium.org.internal;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import my.celium.org.command.Arguments;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;

/**
 * Command argument types for 26.4: Minecraft's own, because the 26.4 server refuses Brigadier's
 * ("Invalid argument type"). See {@link my.celium.org.command.Arguments}.
 */
public final class ArgumentsCompat {
    private ArgumentsCompat() {
    }

    public static ArgumentType<String> word() {
        return StringArgument.word();
    }

    public static ArgumentType<String> string() {
        return StringArgument.string();
    }

    public static ArgumentType<String> greedyString() {
        return StringArgument.greedyString();
    }

    public static ArgumentType<Integer> integer(int min, int max) {
        return IntegerArgument.integer(min, max);
    }

    public static ArgumentType<Double> doubleArg(double min, double max) {
        return DoubleArgument.doubleArg(min, max);
    }

    public static ArgumentType<Boolean> bool() {
        return BooleanArgument.bool();
    }

    /** 26.4 only accepts its own suggestion types; server-only ones get the server and the asking entity. */
    public static SuggestionProvider<CommandSourceStack> suggest(Arguments.Suggester suggester) {
        return SuggestionProviders.serverOnly((server, context, builder) -> suggester.suggest(
                new Arguments.Asker(server, context.getSource().entity()), context, builder));
    }
}
