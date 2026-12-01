package my.celium.org.internal;

import java.util.regex.Pattern;

import my.celium.org.config.ConfigStrings;
import my.celium.org.config.ConfigValue;
import my.celium.org.config.ValueKind;

/** Internal: which settings hold something like a password, so reports and other players never see them. */
public final class Secrets {
    private static final Pattern NAME = Pattern.compile(
            "(?i)token|secret|passw|api[_-]?key|webhook|credential");

    private Secrets() {
    }

    public static boolean isSecret(ConfigValue<?> value) {
        boolean text = value.kind() == ValueKind.STRING || value.kind() == ValueKind.STRING_LIST;
        return text && NAME.matcher(ConfigStrings.pathOf(value)).find();
    }
}
