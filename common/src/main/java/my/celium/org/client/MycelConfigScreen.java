package my.celium.org.client;

import java.util.ArrayList;
import java.util.List;

import my.celium.org.config.ConfigStrings;
import my.celium.org.config.ConfigValue;
import my.celium.org.config.MycelConfig;
import my.celium.org.config.ValueKind;
import my.celium.org.internal.ConfigEdits;
import my.celium.org.util.TextUtil;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Reusable config screen: one tab per category, one row per value, with
 * inline validation, a reset button per value, reset-all and save-on-done.
 *
 * <p>Built only from stable vanilla widgets ({@link Button}, {@link EditBox},
 * {@link StringWidget}) composed in {@link #init()} - no custom rendering, no
 * third-party GUI library. Values are applied to the live config only when
 * every edit is valid and the player presses Done; switching tabs or resizing
 * the window keeps the edits, and "Reset all" waits for Done like any other.
 */
public final class MycelConfigScreen extends Screen {
    private static final int ROW_HEIGHT = 24;
    /** Where the rows start: below the title, and below the tabs when there are any. */
    private int top = 64;
    private static final int BOTTOM_ROWS = 42;
    private static final int RESET_WIDTH = 20;

    private final Screen parent;
    private final MycelConfig config;
    /** Unsaved changes of every tab; the rows only show them. */
    private final ConfigEdits edits;
    private String category;
    private final List<Row> rows = new ArrayList<>();
    private int scroll;
    private Button doneButton;
    private StringWidget scrollHint;

    /**
     * Creates the screen; {@code ClientHooks.createConfigScreen} is the usual way in.
     *
     * @param parent the screen to return to when it closes, or {@code null}
     * @param config the config to edit
     */
    public MycelConfigScreen(Screen parent, MycelConfig config) {
        super(Component.translatableWithFallback("mycel.config.title", "%s settings", config.metadata().name()));
        this.parent = parent;
        this.config = config;
        this.edits = new ConfigEdits(config);
        List<String> categories = config.categories();
        this.category = categories.isEmpty() ? "" : categories.get(0);
    }

    @Override
    protected void init() {
        clearWidgets();
        rows.clear();

        String titleText = this.title.getString();
        int titleWidth = Math.min(this.width - 20, this.font.width(titleText) + 8);
        addRenderableWidget(new StringWidget(this.width / 2 - titleWidth / 2, 10, titleWidth, 12,
                this.title, this.font));

        List<String> categories = config.categories();
        top = categories.size() > 1 ? 56 : 30;
        if (categories.size() > 1) {
            int tabWidth = Math.min(120, (this.width - 20) / categories.size());
            int x = (this.width - tabWidth * categories.size()) / 2;
            for (String tab : categories) {
                Component label = tab.isEmpty()
                        ? Component.translatableWithFallback("mycel.config.general", "General")
                        : Component.translatableWithFallback(config.metadata().id() + ".config.category." + tab, humanize(tab));
                // Done stays off while any tab has a mistake, so show which one.
                Component tabLabel = edits.valid(tab) ? label : Component.literal("! ").append(label);
                Button tabButton = Button.builder(tabLabel, button -> {
                    category = tab;
                    scroll = 0;
                    init();
                }).bounds(x, 28, tabWidth - 4, 20).build();
                tabButton.active = !tab.equals(category);
                addRenderableWidget(tabButton);
                x += tabWidth;
            }
        }

        int index = 0;
        for (ConfigValue<?> value : config.valuesIn(category)) {
            rows.add(Row.create(this, value, top + index * ROW_HEIGHT));
            index++;
        }

        int bottomY = this.height - 28;
        doneButton = Button.builder(Component.translatable("gui.done"), button -> saveAndClose())
                .bounds(this.width / 2 - 105, bottomY, 100, 20).build();
        addRenderableWidget(doneButton);
        addRenderableWidget(Button.builder(Component.translatableWithFallback("mycel.config.reset_all", "Reset all"), button -> {
            edits.resetToDefaults();
            init();
        }).bounds(this.width / 2 + 5, bottomY, 100, 20).build());

        Component hint = Component.translatableWithFallback("mycel.config.scroll", "scroll for more")
                .withStyle(style -> style.withColor(TextUtil.FAINT));
        int hintWidth = this.font.width(hint) + 4;
        scrollHint = new StringWidget(this.width / 2 - hintWidth / 2, this.height - 41, hintWidth, 10, hint, this.font);
        my.celium.org.internal.ClientCompat.setVisible(scrollHint, contentHeight() > visibleHeight());
        addRenderableWidget(scrollHint);

        scroll = Math.max(0, Math.min(scroll, contentHeight() - visibleHeight()));
        repositionRows();
        refreshDoneState();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (contentHeight() > visibleHeight()) {
            scroll = Math.max(0, Math.min(contentHeight() - visibleHeight(),
                    scroll - (int) (scrollY * ROW_HEIGHT)));
            repositionRows();
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreenAndShow(parent);
        }
    }

    private int contentHeight() {
        return rows.size() * ROW_HEIGHT;
    }

    private int visibleHeight() {
        return this.height - top - BOTTOM_ROWS;
    }

    private void repositionRows() {
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = top + i * ROW_HEIGHT - scroll;
            boolean visible = y >= top - 2 && y + ROW_HEIGHT <= this.height - BOTTOM_ROWS;
            row.setY(y, visible);
        }
        if (scrollHint != null) {
            my.celium.org.internal.ClientCompat.setVisible(scrollHint, contentHeight() > visibleHeight());
        }
    }

    void refreshDoneState() {
        if (doneButton == null) {
            return;
        }
        // Covers the other tabs too.
        doneButton.active = edits.valid();
    }

    private void saveAndClose() {
        if (edits.apply()) {
            onClose();
        }
    }

    // ------------------------------------------------------------- one row

    /** {@code ballSizeLimit} or {@code ball_size_limit} becomes "Ball size limit". */
    static String humanize(String key) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '_' || c == '-' || c == '.') {
                out.append(' ');
            } else if (Character.isUpperCase(c) && i > 0 && !Character.isUpperCase(key.charAt(i - 1))) {
                out.append(' ').append(Character.toLowerCase(c));
            } else {
                out.append(out.length() == 0 ? Character.toUpperCase(c) : c);
            }
        }
        return out.toString().replaceAll(" +", " ").trim();
    }

    private abstract static class Row {
        final MycelConfigScreen screen;
        final ConfigValue<?> value;
        final StringWidget label;
        final AbstractWidget editor;
        final Button reset;

        Row(MycelConfigScreen screen, ConfigValue<?> value, int y) {
            this.screen = screen;
            this.value = value;
            this.label = new StringWidget(16, y + 6, labelWidth(), 12,
                    Component.literal(shortLabel("")), screen.font);
            Component hover = hover();
            if (hover != null) {
                this.label.setTooltip(net.minecraft.client.gui.components.Tooltip.create(hover));
            }
            this.editor = createEditor(y);
            Component resetHint = Component.translatableWithFallback("mycel.config.reset", "Reset to default: %s",
                    ConfigStrings.defaultToString(value));
            this.reset = Button.builder(Component.literal("\u21BA"), pressed -> {
                screen.edits.reset(value);
                screen.init();
            }).bounds(widgetX() + widgetWidth() + 4, y + 2, RESET_WIDTH, 20)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(resetHint)).build();
            screen.addRenderableWidget(label);
            screen.addRenderableWidget(editor);
            screen.addRenderableWidget(reset);
            refreshReset();
        }

        static Row create(MycelConfigScreen screen, ConfigValue<?> value, int y) {
            ValueKind kind = value.kind();
            if (kind == ValueKind.BOOLEAN && value instanceof ConfigValue.BooleanValue typed) {
                return new ToggleRow(screen, typed, y);
            }
            if (kind == ValueKind.ENUM) {
                return new EnumRow(screen, value, y);
            }
            if (value instanceof ConfigValue.IntegerValue
                    || value instanceof ConfigValue.LongValue
                    || value instanceof ConfigValue.DoubleValue
                    || value instanceof ConfigValue.StringValue
                    || value instanceof ConfigValue.StringListValue) {
                return new TextRow(screen, value, y);
            }
            // Unknown future kinds render read-only rather than crashing.
            return new ReadOnlyRow(screen, value, y);
        }

        abstract AbstractWidget createEditor(int y);

        int widgetX() {
            return screen.width / 2 + 8;
        }

        int widgetWidth() {
            return Math.min(180, screen.width / 2 - 20 - 4 - RESET_WIDTH);
        }

        private int labelWidth() {
            return Math.max(40, screen.width / 2 - 48);
        }

        /** Nothing to reset while the row shows the default. */
        final void refreshReset() {
            reset.active = !screen.edits.isDefault(value);
        }

        void setY(int y, boolean visible) {
            label.setY(y + 6);
            editor.setY(y + 2);
            reset.setY(y + 2);
            my.celium.org.internal.ClientCompat.setVisible(label, visible);
            my.celium.org.internal.ClientCompat.setVisible(editor, visible);
            my.celium.org.internal.ClientCompat.setVisible(reset, visible);
        }

        /** Marks the row and puts the reason in the editor's tooltip; {@code null} clears it. */
        void mark(String problem) {
            label.setMessage(Component.literal(shortLabel(problem == null ? "" : "! ")));
            editor.setTooltip(problem == null ? null
                    : net.minecraft.client.gui.components.Tooltip.create(Component.literal(problem)));
            refreshReset();
            screen.refreshDoneState();
        }

        /** The setting's name: translated when the mod ships {@code <modid>.config.<key>}, else from the key. */
        private String name() {
            String key = screen.config.metadata().id() + ".config." + value.key();
            return net.minecraft.locale.Language.getInstance().has(key)
                    ? net.minecraft.locale.Language.getInstance().getOrDefault(key)
                    : humanize(value.key());
        }

        /** The name, cut to the space it has: letters differ in width, Chinese and Japanese ones most. */
        private String shortLabel(String mark) {
            String text = mark + name();
            if (screen.font.width(text) <= labelWidth()) {
                return text;
            }
            return screen.font.plainSubstrByWidth(text, labelWidth() - screen.font.width("…")) + "…";
        }

        /** Shown when hovering the name: the description, below the whole name when that was cut. */
        private Component hover() {
            Component description = describe();
            if (screen.font.width(name()) <= labelWidth()) {
                return description;
            }
            return description == null ? Component.literal(name())
                    : Component.literal(name() + "\n").append(description);
        }

        /** {@code <modid>.config.<key>.desc}, else the English one. */
        private Component describe() {
            String key = screen.config.metadata().id() + ".config." + value.key() + ".desc";
            if (net.minecraft.locale.Language.getInstance().has(key)) {
                return Component.translatable(key);
            }
            return value.description().isEmpty() ? null : Component.literal(value.description());
        }
    }

    /** Boolean toggle button. */
    private static final class ToggleRow extends Row {
        ToggleRow(MycelConfigScreen screen, ConfigValue<Boolean> value, int y) {
            super(screen, value, y);
        }

        @Override
        AbstractWidget createEditor(int y) {
            return Button.builder(labelFor(on()), pressed -> {
                screen.edits.set(value, !on());
                pressed.setMessage(labelFor(on()));
                refreshReset();
            }).bounds(widgetX(), y + 2, widgetWidth(), 20).build();
        }

        private boolean on() {
            return Boolean.TRUE.equals(screen.edits.value(value));
        }

        private static Component labelFor(boolean current) {
            return current ? net.minecraft.network.chat.CommonComponents.OPTION_ON
                    : net.minecraft.network.chat.CommonComponents.OPTION_OFF;
        }
    }

    /** Enum cycler button. */
    private static final class EnumRow extends Row {
        EnumRow(MycelConfigScreen screen, ConfigValue<?> value, int y) {
            super(screen, value, y);
        }

        @Override
        AbstractWidget createEditor(int y) {
            return Button.builder(Component.literal(current()), pressed -> {
                List<?> constants = value instanceof ConfigValue.EnumValue<?> typed ? typed.constants() : List.of();
                if (!constants.isEmpty()) {
                    int next = (constants.indexOf(screen.edits.value(value)) + 1) % constants.size();
                    screen.edits.set(value, constants.get(next));
                    pressed.setMessage(Component.literal(current()));
                    refreshReset();
                }
            }).bounds(widgetX(), y + 2, widgetWidth(), 20).build();
        }

        private String current() {
            return String.valueOf(screen.edits.value(value));
        }
    }

    /** Numbers, text and comma-separated lists: a text box, checked while typing. */
    private static final class TextRow extends Row {
        private static final int NUMBER_LENGTH = 64;
        private static final int LIST_LENGTH = 32767;

        TextRow(MycelConfigScreen screen, ConfigValue<?> value, int y) {
            super(screen, value, y);
            EditBox box = (EditBox) editor;
            show(box, screen.edits.error(value));
            // Only typing records an edit: filling the box above must not.
            box.setResponder(text -> show(box, screen.edits.type(value, text)));
        }

        @Override
        AbstractWidget createEditor(int y) {
            EditBox created = new EditBox(screen.font, widgetX(), y + 2, widgetWidth(), 20,
                    Component.literal(value.key()));
            String text = screen.edits.text(value);
            created.setMaxLength(Math.max(text.length(), maxLength()));
            created.setValue(text);
            return created;
        }

        private int maxLength() {
            if (value instanceof ConfigValue.StringValue typed) {
                return Math.min(typed.maxLength(), LIST_LENGTH);
            }
            return value instanceof ConfigValue.StringListValue ? LIST_LENGTH : NUMBER_LENGTH;
        }

        private void show(EditBox box, String problem) {
            box.setTextColor(0xFF000000 | (problem == null ? TextUtil.BODY : TextUtil.ERROR));
            mark(problem);
        }
    }

    /** Fallback for unknown future kinds: visible but inert. */
    private static final class ReadOnlyRow extends Row {
        ReadOnlyRow(MycelConfigScreen screen, ConfigValue<?> value, int y) {
            super(screen, value, y);
        }

        @Override
        AbstractWidget createEditor(int y) {
            Button button = Button.builder(Component.literal(String.valueOf(value.get())), pressed -> {
            }).bounds(widgetX(), y + 2, widgetWidth(), 20).build();
            button.active = false;
            return button;
        }
    }
}
