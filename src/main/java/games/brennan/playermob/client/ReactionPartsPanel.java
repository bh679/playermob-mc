package games.brennan.playermob.client;

import games.brennan.playermob.entity.ProfileEditButtons;
import games.brennan.playermob.entity.ReactionChannel;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * State + widgets for the Creative editor's <b>reaction parts</b> panel, which takes over
 * {@link PlayerMobScreen}'s objectives column while open (as {@link RelationPicker} does): one
 * {@code [-] [+]} pair per {@link ReactionChannel#SPECIFIC} channel, <b>Back</b>, and
 * <b>All follow Reaction</b>. Every click sends a {@link ProfileEditButtons} id over the
 * container-button channel; the server applies it and the menu's data slots bring the new value
 * back.
 *
 * <p>Owns only the widgets; the labels and values are drawn by the screen (they need its
 * version-split graphics code). {@code open} survives a screen re-init (resize) because the
 * screen keeps this object and calls {@link #init} again.</p>
 */
@Environment(EnvType.CLIENT)
public final class ReactionPartsPanel {

    /** Column-local layout (y from the window top, x from the column's left edge). */
    public static final int HEADER_Y = 6;
    public static final int ROWS_Y = 22;
    public static final int ROW_H = 14;
    public static final int PAD = RelationPicker.PAD;
    public static final int WIDTH = RelationPicker.WIDTH;
    private static final int BUTTON = 12;
    private static final int GAP = 2;
    private static final int VALUE_W = 14;
    private static final int CLUSTER_W = BUTTON * 2 + GAP * 2 + VALUE_W;
    private static final int BACK_W = 30;
    private static final int CLEAR_H = 14;

    private final IntConsumer sendButton;
    private final Consumer<AbstractWidget> addWidget;

    private boolean open = false;
    private final List<Button> widgets = new ArrayList<>();

    public ReactionPartsPanel(IntConsumer sendButton, Consumer<AbstractWidget> addWidget) {
        this.sendButton = sendButton;
        this.addWidget = addWidget;
    }

    /** (Re)create the widgets at the column's absolute origin. Called from the screen's {@code init()}. */
    public void init(int columnX, int windowTop) {
        widgets.clear();
        int left = columnX + PAD;
        add(Button.builder(Component.literal("Back"), b -> close())
            .bounds(left + WIDTH - BACK_W, windowTop + HEADER_Y - 2, BACK_W, BUTTON).build());
        for (int i = 0; i < ReactionChannel.SPECIFIC.length; i++) {
            final int row = i;
            int y = windowTop + rowY(row) - 2;
            add(Button.builder(Component.literal("-"),
                    b -> sendButton.accept(ProfileEditButtons.idForChannel(row, false)))
                .bounds(left + WIDTH - CLUSTER_W, y, BUTTON, BUTTON).build());
            add(Button.builder(Component.literal("+"),
                    b -> sendButton.accept(ProfileEditButtons.idForChannel(row, true)))
                .bounds(left + WIDTH - BUTTON, y, BUTTON, BUTTON).build());
        }
        add(Button.builder(Component.literal("All follow Reaction"),
                b -> sendButton.accept(ProfileEditButtons.CHANNELS_CLEAR))
            .bounds(left, windowTop + clearY(), WIDTH, CLEAR_H).build());
        applyVisibility();
    }

    private void add(Button button) {
        widgets.add(button);
        addWidget.accept(button);
    }

    public boolean isOpen() {
        return open;
    }

    public void open() {
        open = true;
        applyVisibility();
    }

    public void close() {
        open = false;
        applyVisibility();
    }

    /** Column-local y of row {@code row}'s label. */
    public static int rowY(int row) {
        return ROWS_Y + row * ROW_H;
    }

    /** Column-local x of the centre of the value drawn between a row's arrows. */
    public static int valueCenterX() {
        return PAD + WIDTH - CLUSTER_W + BUTTON + GAP + VALUE_W / 2;
    }

    /** Column-local y of the clear button; the legend line sits just under it. */
    public static int clearY() {
        return rowY(ReactionChannel.SPECIFIC.length) + 4;
    }

    public static int legendY() {
        return clearY() + CLEAR_H + 4;
    }

    private void applyVisibility() {
        for (Button b : widgets) {
            b.visible = open;
        }
    }
}
