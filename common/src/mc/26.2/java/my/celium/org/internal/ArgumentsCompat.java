package my.celium.org.internal;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import my.celium.org.command.Arguments;
import net.minecraft.commands.CommandSourceStack;

/** Command argument types for this Minecraft line: Brigadier's own. See {@link my.celium.org.command.Arguments}. */
public final class ArgumentsCompat {
    private ArgumentsCompat() {
    }

    public static ArgumentType<String> word() {
        return StringArgumentType.word();
    }

    public static ArgumentType<String> string() {
        return StringArgumentType.string();
    }

    public static ArgumentType<String> greedyString() {
        return StringArgumentType.greedyString();
    }

    public static ArgumentType<Integer> integer(int min, int max) {
        return IntegerArgumentType.integer(min, max);
    }

    public static ArgumentType<Double> doubleArg(double min, double max) {
        return DoubleArgumentType.doubleArg(min, max);
    }

    public static ArgumentType<Boolean> bool() {
        return BoolArgumentType.bool();
    }

    public static SuggestionProvider<CommandSourceStack> suggest(Arguments.Suggester suggester) {
        return (context, builder) -> suggester.suggest(
                new Arguments.Asker(context.getSource().getServer(), context.getSource().getEntity()), context, builder);
    }
}
