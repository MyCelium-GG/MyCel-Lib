package my.celium.org.internal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import my.celium.org.config.ConfigStrings;
import my.celium.org.config.ConfigValue;
import my.celium.org.config.MycelConfig;

/**
 * Internal: the unsaved changes of one open config screen. They outlive the widgets, so switching
 * tabs or resizing the window keeps them, and nothing reaches the live config before
 * {@link #apply}. Values that were not touched are never written back.
 */
public final class ConfigEdits {
    private record Edit(Object value, String text, String error) {
    }

    private final MycelConfig config;
    private final Map<ConfigValue<?>, Edit> edits = new LinkedHashMap<>();

    public ConfigEdits(MycelConfig config) {
        this.config = config;
    }

    /** The edited value, or the live one. An invalid edit counts as the live one. */
    public Object value(ConfigValue<?> value) {
        Edit edit = edits.get(value);
        return edit == null || edit.error != null ? value.get() : edit.value;
    }

    /** What the text box shows: the typed text, or the live value. */
    public String text(ConfigValue<?> value) {
        Edit edit = edits.get(value);
        return edit == null ? ConfigStrings.valueToString(value) : edit.text;
    }

    /** Why the edit cannot be applied, or {@code null} when it can. */
    public String error(ConfigValue<?> value) {
        Edit edit = edits.get(value);
        return edit == null ? null : edit.error;
    }

    /** Whether the row shows the default; an invalid edit never does. */
    public boolean isDefault(ConfigValue<?> value) {
        return error(value) == null && value(value).equals(value.getDefault());
    }

    /** One value back to its default, still unsaved. */
    public void reset(ConfigValue<?> value) {
        set(value, value.getDefault());
    }

    public void set(ConfigValue<?> value, Object edited) {
        if (edited.equals(value.get())) {
            edits.remove(value);
        } else {
            edits.put(value, new Edit(edited, display(edited), null));
        }
    }

    /** Records typed text; returns why it is not valid, or {@code null}. */
    public String type(ConfigValue<?> value, String text) {
        if (text.equals(ConfigStrings.valueToString(value))) {
            edits.remove(value);
            return null;
        }
        try {
            edits.put(value, new Edit(parse(value, text), text, null));
            return null;
        } catch (NumberFormatException e) {
            edits.put(value, new Edit(null, text, "not a number"));
        } catch (IllegalArgumentException e) {
            edits.put(value, new Edit(null, text, e.getMessage() == null ? "not valid" : e.getMessage()));
        }
        return error(value);
    }

    public boolean valid() {
        return edits.values().stream().allMatch(edit -> edit.error == null);
    }

    /** Whether every edit in {@code category} can be applied. */
    public boolean valid(String category) {
        return config.valuesIn(category).stream().allMatch(value -> error(value) == null);
    }

    /** Every value back to its default, still unsaved. */
    public void resetToDefaults() {
        config.values().forEach(this::reset);
    }

    /** Puts the edits into the live config with one save. Does nothing while one is invalid. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public boolean apply() {
        if (!valid()) {
            return false;
        }
        config.edit(() -> edits.forEach((value, edit) -> ((ConfigValue) value).set(edit.value)));
        edits.clear();
        config.save();
        return true;
    }

    private static Object parse(ConfigValue<?> value, String text) {
        if (value instanceof ConfigValue.IntegerValue v) {
            return v.validate(Integer.parseInt(text.trim()));
        }
        if (value instanceof ConfigValue.LongValue v) {
            return v.validate(Long.parseLong(text.trim()));
        }
        if (value instanceof ConfigValue.DoubleValue v) {
            return v.validate(Double.parseDouble(text.trim()));
        }
        if (value instanceof ConfigValue.StringValue v) {
            return v.validate(text);
        }
        if (value instanceof ConfigValue.StringListValue v) {
            List<String> entries = new ArrayList<>();
            for (String part : text.split(",")) {
                if (!part.isBlank()) {
                    entries.add(part.trim());
                }
            }
            return v.validate(entries);
        }
        throw new IllegalArgumentException("cannot be edited here");
    }

    private static String display(Object value) {
        if (value instanceof List<?> list) {
            return String.join(", ", list.stream().map(String::valueOf).toList());
        }
        return String.valueOf(value);
    }
}
