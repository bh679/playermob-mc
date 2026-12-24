package games.brennan.playermob.client;

import games.brennan.playermob.entity.FeelingEditButtons;
import games.brennan.playermob.entity.LinkEditButtons;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ProfileEditButtons;
import games.brennan.playermob.entity.ReactionChannel;
import games.brennan.playermob.player.PlayerMobEditCommand;
import games.brennan.playermob.entity.TraitEditButtons;
import games.brennan.playermob.menu.PlayerMobMenu;
import games.brennan.playermob.menu.RelationCandidates;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
//? if >=26 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
*///?} else {
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
//?}
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Client screen for {@link PlayerMobMenu}. Draws a vanilla-styled window
 * <b>programmatically</b> (no texture asset shipped): a raised grey panel plus
 * a recessed cell behind every slot — including the player inventory — so the
 * whole thing reads like a normal Minecraft container. Armor/off-hand empty
 * icons are supplied by the menu's slot backgrounds.
 *
 * <p>A middle <b>disposition panel</b> shows the mob's two personal traits
 * (Fight/Flight, Friendliness) and a <b>Relationships</b> list — one row per
 * individual the mob has met, each with that target's face, name, and feeling
 * (0–10, hate→love) plus, for a PlayerMob target, that mob's feeling <em>back</em> toward
 * this one ({@code ←7.0}, read from the other mob's own synced ledger). All read live from the entity's synced disposition fields,
 * so values update while the menu is open. An <b>Edit</b> toggle in the panel
 * header reveals the per-trait and per-relationship {@code [-]}/{@code [+]}
 * buttons (hidden by default) that edit values in Creative over the vanilla
 * container-button channel (see {@link PlayerMobMenu#clickMenuButton}); the
 * server clamps and re-syncs, so the panel reflects the edit next frame. Each PlayerMob row
 * also has an {@code [M]} <b>Mirror</b> toggle ({@link LinkEditButtons}) that links the two
 * mobs' feelings for editor edits (green underline = linked).
 * Relationship rows are ordered by UUID (stable) so a row stays put while you
 * adjust it. In edit mode the Relationships header also gains a {@code [+]} that opens the
 * <b>add-relation picker</b> ({@link RelationPicker}) — a list of nearby PlayerMobs the
 * server snapshotted, shown in place of the objectives column, with a Mirror toggle. A
 * right-hand <b>objectives column</b> shows the mob's live goal stack.</p>
 *
 * <p>{@link Environment} {@code CLIENT}-only — stripped from dedicated server
 * jars at load time, same pattern as {@code PlayerMobRenderer}. Registered per
 * loader via {@code MenuScreens.register} / {@code RegisterMenuScreensEvent}.</p>
 */
@Environment(EnvType.CLIENT)
public class PlayerMobScreen extends AbstractContainerScreen<PlayerMobMenu> {

    // Vanilla GUI palette.
    private static final int PANEL = 0xFFC6C6C6;
    private static final int PANEL_HILIGHT = 0xFFFFFFFF;
    private static final int PANEL_SHADOW = 0xFF555555;
    private static final int SLOT_BG = 0xFF8B8B8B;
    private static final int SLOT_SHADOW = 0xFF373737; // top/left inner edge
    private static final int SLOT_HILIGHT = 0xFFFFFFFF; // bottom/right inner edge

    // ---- Disposition (feelings) panel — immediately right of the slots ----
    private static final int INVENTORY_WIDTH = 176;   // the original window's content width
    private static final int PANEL_X = INVENTORY_WIDTH + 4;
    private static final int PANEL_TOP = 8;
    private static final int BAR_WIDTH = 124;
    private static final int FACE_SIZE = 8;
    private static final int ROW_HEIGHT = 13;
    // Editable relationship rows shown; shared with FeelingEditButtons so the row
    // index ↔ button id mapping covers exactly the rows that have buttons.
    private static final int MAX_RELATIONSHIP_ROWS = FeelingEditButtons.MAX_ROWS;
    private static final int LABEL_COLOR = 0xFF404040;
    private static final int VALUE_COLOR = 0xFF202020;
    private static final int MUTED_COLOR = 0xFF808080;
    // Wide enough for the bars + the right-aligned edit buttons before the objectives divider.
    private static final int DISPOSITION_WIDTH = 136;

    /**
     * Trait rows sit {@value #TRAIT_ROW_PITCH}px apart, so each trait added below costs the
     * window that much height (see {@link #WINDOW_HEIGHT}). Kept as one constant so the row
     * offsets and the window height can't drift apart.
     */
    private static final int TRAIT_ROW_PITCH = 23;

    /**
     * The profile rows under the three trait bars (Reading, Writing, Shopping) have no bar, so
     * they sit closer: {@value #PROFILE_ROW_PITCH}px each.
     */
    private static final int PROFILE_ROWS = 3;
    private static final int PROFILE_ROW_PITCH = 13;

    /**
     * Window height. The disposition panel was tuned to fill a 186px window exactly with two
     * trait rows and {@link #MAX_RELATIONSHIP_ROWS} relationships, so the third trait row costs
     * one {@link #TRAIT_ROW_PITCH}. Growing the window rather than compressing the rows keeps
     * every existing row at its tuned spacing.
     *
     * <p>The profile rows and the edit strip under the hotbar take it to {@value}px, which is
     * the ceiling: the game never lays a GUI out less than 240px tall, and a taller window
     * would lose its top and bottom edges at that size.</p>
     */
    private static final int WINDOW_HEIGHT = 238;
    /** The "Inventory" label's y in the original 186px window — pinned, see the constructor. */
    private static final int INVENTORY_LABEL_Y = 186 - 94;

    // Vertical offsets of each panel element from the panel top (topPos + PANEL_TOP).
    // Shared by the renderer (labels/bars) and init() (edit buttons) so they stay aligned.
    private static final int TRAITS_HEADER_DY = 0;
    private static final int FF_LABEL_DY = 12;
    private static final int FF_BAR_DY = 26;
    private static final int FRIEND_LABEL_DY = 35;
    private static final int FRIEND_BAR_DY = 49;
    private static final int REACT_LABEL_DY = 58;
    private static final int REACT_BAR_DY = 72;
    private static final int READING_DY = 81;
    private static final int WRITING_DY = READING_DY + PROFILE_ROW_PITCH;
    private static final int SHOPPING_DY = WRITING_DY + PROFILE_ROW_PITCH;
    private static final int REL_HEADER_DY = 81 + PROFILE_ROWS * PROFILE_ROW_PITCH;
    private static final int REL_ROWS_DY = REL_HEADER_DY + 11;

    // ---- Edit strip: below the hotbar, shown in edit mode. Name and skin. ----
    private static final int STRIP_X = 8;
    private static final int STRIP_FIELD_X = 34;
    private static final int STRIP_RIGHT = 168;
    private static final int STRIP_ROW_H = 12;
    private static final int STRIP_PITCH = 13;
    private static final int NAME_Y = 183;
    private static final int SKIN_Y = NAME_Y + STRIP_PITCH;
    private static final int SKIN_TYPED_Y = SKIN_Y + STRIP_PITCH;
    private static final int SKIN_ARROW_W = 12;
    private static final int SLIM_W = 50;
    private static final int USE_SKIN_W = 26;
    private static final int FROM_NAME_W = 60;

    // ---- The two inventories: the mob's on top, the viewer's below, each in its own tinted band ----
    private static final int BAND_LEFT = 4;
    private static final int BAND_RIGHT = INVENTORY_WIDTH - 4;
    private static final int MOB_BAND_TOP = 3;
    private static final int MOB_BAND_BOTTOM = 89;
    private static final int OWN_BAND_TOP = 90;
    private static final int OWN_BAND_BOTTOM = 181;
    private static final int MOB_BAND_COLOR = 0x38C8862A;
    private static final int OWN_BAND_COLOR = 0x382A6AC8;
    private static final int MOB_HEADER_COLOR = 0xFF7A4A10;
    private static final int OWN_HEADER_COLOR = 0xFF1F4688;
    private static final int MOB_HEADER_Y = 6;
    /** Far above the window: where the two vanilla labels go so this screen can draw its own. */
    private static final int OFF_SCREEN = -1000;
    /** Longest player name Mojang allows; the typed-skin box takes no more. */
    private static final int MAX_SKIN_NAME = 16;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_NUMPAD_ENTER = 335;

    // Trait edit cluster: [-] value [+], right-aligned to the bar's right edge.
    private static final int BUTTON_SIZE = 12;
    private static final int BUTTON_GAP = 2;
    private static final int VALUE_FIELD_W = 14; // room for the value drawn between the buttons
    private static final int CLUSTER_W = BUTTON_SIZE * 2 + BUTTON_GAP * 2 + VALUE_FIELD_W;

    // "Edit"/"Done" toggle (top-right of the panel header) that reveals/hides every edit arrow.
    private static final int EDIT_TOGGLE_W = 30;
    private static final int EDIT_TOGGLE_H = 12;

    // Per-relationship edit buttons: [M] [-] [+] at the right of each row.
    private static final int REL_BTN_SIZE = 10;
    private static final int REL_BTN_GAP = 1;
    private static final int LINKED_COLOR = 0xFF30B030;
    /** The feeling-back column is drawn at this fraction of the font size (a secondary value). */
    private static final float BACK_TEXT_SCALE = 0.7F;

    // ---- Creative objectives column — right of the disposition panel ----
    private static final int OBJECTIVES_X = INVENTORY_WIDTH + DISPOSITION_WIDTH;
    private static final int OBJECTIVES_GUTTER = 124; // width reserved for the objectives column
    private static final int OBJECTIVES_HEADER_COLOR = 0xFF404040;
    private static final int OBJECTIVES_TEXT_COLOR = 0xFF404040;
    private static final int OBJECTIVES_SUB_COLOR = 0xFF707070;

    /** Name / face / feeling-back lookups for the relationship rows (names cached per session). */
    private final RelationIdentity identity = new RelationIdentity();

    /** Per-relationship feeling edit buttons, rebuilt when the relationship set changes. */
    private final List<Button> relationshipButtons = new ArrayList<>();
    /** Per-relationship {@code [M]} Mirror toggles (row-indexed); hidden on player rows. */
    private final List<Button> linkButtons = new ArrayList<>();
    /** Stable UUID order the relationship buttons were last built for (change ⇒ rebuild). */
    private List<UUID> relationshipOrder = List.of();

    /**
     * When {@code false} (default) the per-trait and per-relationship {@code [-]}/{@code [+]} edit
     * arrows are hidden behind {@link #editToggle}; the disposition display (labels, values, bars,
     * relationship rows, objectives) stays visible regardless.
     */
    private boolean editMode = false;
    /** Persistent header toggle that flips {@link #editMode}; relabels "Edit" ⇄ "Done". */
    private Button editToggle;
    /** The six trait {@code [-]}/{@code [+]} arrows (two per trait), hidden unless {@link #editMode}. */
    private final List<Button> traitButtons = new ArrayList<>();
    /** {@code [+]} on the Relationships header that opens {@link #picker}; hidden unless {@link #editMode}. */
    private Button addRelationButton;
    /** The add-relation picker's state + widgets; survives re-init so a resize keeps it open. */
    private final RelationPicker picker = new RelationPicker(
        this::sendButton, this::addRenderableWidget, this::removeWidget);
    /** The reaction parts panel; shares the objectives column with {@link #picker}, one at a time. */
    private final ReactionPartsPanel parts = new ReactionPartsPanel(
        this::sendButton, this::addRenderableWidget);
    /** Opens {@link #parts}; on the Reaction line, hidden unless {@link #editMode}. */
    private Button partsButton;
    private Button slimToggle;
    /** Every widget of the edit strip, shown only in {@link #editMode}. */
    private final List<net.minecraft.client.gui.components.AbstractWidget> stripWidgets = new ArrayList<>();
    /** Whether {@link #editMode} has had its starting value picked (once, not per re-init). */
    private boolean editModeSeeded;
    private EditBox nameBox;
    private EditBox skinNameBox;
    /** Text of the two boxes, kept across a re-init (resize). {@code null} = seed from the mob. */
    private String nameDraft;
    private String skinNameDraft = "";
    /** The name the server was last told; a different box value is sent when the box is left. */
    private String sentName;

    public PlayerMobScreen(PlayerMobMenu menu, Inventory playerInv, Component title) {
        //? if >=26 {
        /*// 26.x made imageWidth/imageHeight final — they're passed through the 5-arg super ctor.
        // (176 inventory + disposition panel + objectives column.)
        super(menu, playerInv, title,
            INVENTORY_WIDTH + DISPOSITION_WIDTH + OBJECTIVES_GUTTER, WINDOW_HEIGHT);
        *///?} else {
        super(menu, playerInv, title);
        // 176 inventory + disposition panel + objectives column.
        this.imageWidth = INVENTORY_WIDTH + DISPOSITION_WIDTH + OBJECTIVES_GUTTER;
        this.imageHeight = WINDOW_HEIGHT;
        //?}
        // Pinned to the slot grid, NOT derived from imageHeight: the menu's slot coordinates are
        // absolute, so growing the window for a third trait row must not drag the "Inventory"
        // label away from the slots it labels. The extra height shows as a strip below the hotbar.
        // Both vanilla labels ("Inventory" and the menu title) are replaced by the headers this
        // screen draws itself, which say whose slots they sit over (see drawInventoryHeaders).
        this.inventoryLabelY = OFF_SCREEN;
        this.titleLabelY = OFF_SCREEN;
    }

    /**
     * Add the Creative disposition-edit buttons: the persistent {@code Edit} toggle plus
     * the (initially hidden) three trait pairs and one pair per relationship row. Runs after
     * {@code super.init()} has set {@code leftPos}/{@code topPos}, so button bounds resolve to
     * absolute screen coordinates. Skipped on the client fallback (no resolved mob — the panel
     * renders "(no data)" instead).
     */
    @Override
    protected void init() {
        super.init();
        if (this.menu.getMob() == null) {
            return;
        }
        if (!editModeSeeded) {
            // A posed mob (no AI) is one being authored, not met in the wild: open ready to edit.
            editModeSeeded = true;
            editMode = this.menu.getMob().isNoAi();
        }
        int top = this.topPos + PANEL_TOP;
        addEditToggle(top);
        traitButtons.clear();
        addTraitButtons(top + FF_LABEL_DY, TraitEditButtons.FIGHT_FLIGHT_DOWN, TraitEditButtons.FIGHT_FLIGHT_UP);
        addTraitButtons(top + FRIEND_LABEL_DY, TraitEditButtons.FRIENDLINESS_DOWN, TraitEditButtons.FRIENDLINESS_UP);
        addTraitButtons(top + REACT_LABEL_DY, TraitEditButtons.REACTION_SPEED_DOWN, TraitEditButtons.REACTION_SPEED_UP);
        addTraitButtons(top + READING_DY, ProfileEditButtons.READING_DOWN, ProfileEditButtons.READING_UP);
        addTraitButtons(top + WRITING_DY, ProfileEditButtons.WRITING_DOWN, ProfileEditButtons.WRITING_UP);
        addTraitButtons(top + SHOPPING_DY, ProfileEditButtons.SHOPPING_DOWN, ProfileEditButtons.SHOPPING_UP);
        addProfileToggles(top);
        rebuildRelationshipButtons();
        addAddRelationButton(top);
        picker.init(this.leftPos + OBJECTIVES_X, this.topPos);
        parts.init(this.leftPos + OBJECTIVES_X, this.topPos);
        addNameAndSkinStrip();
    }

    /** The Parts button on the Reaction line. */
    private void addProfileToggles(int top) {
        int x = this.leftPos + PANEL_X;
        partsButton = Button.builder(Component.literal("Parts"), b -> openParts())
            .bounds(x + this.font.width("Reaction") + 4, top + REACT_LABEL_DY - 2, 30, BUTTON_SIZE)
            .tooltip(Tooltip.create(Component.literal("Set reaction speed per kind of action")))
            .build();
        partsButton.visible = editMode;
        addRenderableWidget(partsButton);
    }

    private void openParts() {
        picker.close();
        parts.open();
    }

    /**
     * The edit strip below the hotbar: the name box, the skin controls (step through the bundled
     * skins, slim arms, copy the skin of a typed player or of the player the mob is named after).
     * Shown in edit mode only, like the trait arrows.
     */
    private void addNameAndSkinStrip() {
        PlayerMobEntity mob = this.menu.getMob();
        int left = this.leftPos;
        int top = this.topPos;
        stripWidgets.clear();
        if (nameDraft == null) {
            nameDraft = mob.hasCustomName() ? mob.getCustomName().getString() : "";
            sentName = nameDraft;
        }
        nameBox = new EditBox(this.font, left + STRIP_FIELD_X, top + NAME_Y,
            STRIP_RIGHT - STRIP_FIELD_X, STRIP_ROW_H, Component.literal("Name"));
        nameBox.setMaxLength(PlayerMobEditCommand.MAX_NAME_LENGTH);
        nameBox.setValue(nameDraft);
        nameBox.setResponder(text -> nameDraft = text);
        strip(nameBox);

        strip(Button.builder(Component.literal("<"), b -> sendButton(ProfileEditButtons.SKIN_PREV))
            .bounds(left + STRIP_FIELD_X, top + SKIN_Y, SKIN_ARROW_W, STRIP_ROW_H).build());
        int nextX = STRIP_RIGHT - SLIM_W - 2 - SKIN_ARROW_W;
        strip(Button.builder(Component.literal(">"), b -> sendButton(ProfileEditButtons.SKIN_NEXT))
            .bounds(left + nextX, top + SKIN_Y, SKIN_ARROW_W, STRIP_ROW_H).build());
        slimToggle = Button.builder(slimLabel(), b -> sendButton(ProfileEditButtons.SKIN_SLIM))
            .bounds(left + STRIP_RIGHT - SLIM_W, top + SKIN_Y, SLIM_W, STRIP_ROW_H)
            .tooltip(Tooltip.create(Component.literal("Slim arms"))).build();
        strip(slimToggle);

        int useX = STRIP_RIGHT - FROM_NAME_W - 2 - USE_SKIN_W;
        skinNameBox = new EditBox(this.font, left + STRIP_X, top + SKIN_TYPED_Y,
            useX - 2 - STRIP_X, STRIP_ROW_H, Component.literal("Player name"));
        skinNameBox.setMaxLength(MAX_SKIN_NAME);
        skinNameBox.setValue(skinNameDraft);
        skinNameBox.setResponder(text -> skinNameDraft = text);
        skinNameBox.setHint(Component.literal("Player"));
        skinNameBox.setTooltip(Tooltip.create(Component.literal("A player's name: Use copies their skin")));
        strip(skinNameBox);
        strip(Button.builder(Component.literal("Use"), b -> useTypedSkin())
            .bounds(left + useX, top + SKIN_TYPED_Y, USE_SKIN_W, STRIP_ROW_H)
            .tooltip(Tooltip.create(Component.literal("Copy the skin of the player typed in the box")))
            .build());
        strip(Button.builder(Component.literal("From name"), b -> skinFromName())
            .bounds(left + STRIP_RIGHT - FROM_NAME_W, top + SKIN_TYPED_Y, FROM_NAME_W, STRIP_ROW_H)
            .tooltip(Tooltip.create(Component.literal("Copy the skin of the player this mob is named after")))
            .build());
    }

    private void strip(net.minecraft.client.gui.components.AbstractWidget widget) {
        widget.visible = editMode;
        stripWidgets.add(widget);
        addRenderableWidget(widget);
    }

    private Component slimLabel() {
        PlayerMobEntity mob = this.menu.getMob();
        return Component.literal(mob != null && mob.isSkinSlim() ? "Slim: on" : "Slim: off");
    }

    /** Tell the server the name in the box, if it changed since the last time. */
    private void commitName() {
        if (nameDraft == null || nameDraft.trim().equals(sentName == null ? "" : sentName.trim())) {
            return;
        }
        sentName = nameDraft;
        String text = nameDraft.trim();
        sendCommand(text.isEmpty() ? "playermob edit name" : "playermob edit name " + text);
    }

    private void skinFromName() {
        commitName(); // the server reads the mob's name, so it must have the box's text first
        sendButton(ProfileEditButtons.SKIN_FROM_NAME);
    }

    private void useTypedSkin() {
        String player = skinNameDraft == null ? "" : skinNameDraft.trim();
        if (!player.isEmpty() && player.indexOf(' ') < 0) {
            sendCommand("playermob edit skin " + player);
        }
    }

    /** The two text edits go as commands: the button channel only carries a number. */
    private void sendCommand(String command) {
        if (this.minecraft != null && this.minecraft.player != null) {
            this.minecraft.player.connection.sendCommand(command);
        }
    }

    private boolean typing() {
        return (nameBox != null && nameBox.isFocused()) || (skinNameBox != null && skinNameBox.isFocused());
    }

    /** Enter in a box applies it. */
    private void applyFocusedBox() {
        if (skinNameBox != null && skinNameBox.isFocused()) {
            useTypedSkin();
        } else {
            commitName();
        }
    }

    // While a box has focus every key but Escape belongs to it: without this the inventory key
    // typed into a name would close the screen.
    //? if >=1.21.11 {
    /*@Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        if (typing() && event.key() != KEY_ESCAPE) {
            if (event.key() == KEY_ENTER || event.key() == KEY_NUMPAD_ENTER) {
                applyFocusedBox();
            } else if (getFocused() != null) {
                getFocused().keyPressed(event);
            }
            return true;
        }
        return super.keyPressed(event);
    }
    *///?} else {
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (typing() && keyCode != KEY_ESCAPE) {
            if (keyCode == KEY_ENTER || keyCode == KEY_NUMPAD_ENTER) {
                applyFocusedBox();
            } else if (getFocused() != null) {
                getFocused().keyPressed(keyCode, scanCode, modifiers);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
    //?}

    /** Closing keeps a name still sitting in the box. */
    @Override
    public void onClose() {
        commitName();
        super.onClose();
    }

    /** The {@code [+]} on the Relationships header line, right-aligned like the row arrows. */
    private void addAddRelationButton(int top) {
        addRelationButton = Button.builder(Component.literal("+"), b -> openPicker())
            .bounds(relPlusX(), top + REL_HEADER_DY - 1, REL_BTN_SIZE, REL_BTN_SIZE).build();
        addRelationButton.visible = editMode;
        addRenderableWidget(addRelationButton);
    }

    /**
     * Add the persistent header {@link #editToggle}, right-aligned to the bar's right edge on the
     * "Traits" line. Always visible (the menu only opens in Creative); pressing it flips
     * {@link #editMode}. Re-created on every {@link #init()} (incl. resize), so its label is seeded
     * from the current {@code editMode} to survive a re-init.
     */
    private void addEditToggle(int top) {
        int x = this.leftPos + PANEL_X + BAR_WIDTH - EDIT_TOGGLE_W;
        int y = top + TRAITS_HEADER_DY - 2; // centre the 12px button on the header text
        editToggle = Button.builder(editLabel(), b -> toggleEditMode())
            .bounds(x, y, EDIT_TOGGLE_W, EDIT_TOGGLE_H).build();
        addRenderableWidget(editToggle);
    }

    private void openPicker() {
        parts.close();
        picker.open();
    }

    private Component editLabel() {
        return Component.literal(editMode ? "Done" : "Edit");
    }

    /** Flip edit mode: relabel the toggle and show/hide every trait + relationship edit arrow. */
    private void toggleEditMode() {
        editMode = !editMode;
        if (editToggle != null) {
            editToggle.setMessage(editLabel());
        }
        applyEditVisibility();
    }

    /** Apply {@link #editMode} to the visibility of every edit arrow (trait + relationship). */
    private void applyEditVisibility() {
        for (Button b : traitButtons) {
            b.visible = editMode;
        }
        for (Button b : relationshipButtons) {
            b.visible = editMode;
        }
        for (int row = 0; row < linkButtons.size(); row++) {
            linkButtons.get(row).visible = editMode && !RelationIdentity.isPlayer(relationshipOrder.get(row));
        }
        if (addRelationButton != null) {
            addRelationButton.visible = editMode;
        }
        if (partsButton != null) {
            partsButton.visible = editMode;
        }
        for (net.minecraft.client.gui.components.AbstractWidget widget : stripWidgets) {
            widget.visible = editMode;
        }
        if (!editMode) {
            commitName();
            setFocused(null); // a hidden box must not keep the keyboard
            picker.close(); // "Done" also dismisses an open picker
            parts.close();
        }
    }

    /**
     * Rebuild the per-relationship feeling buttons from the mob's current synced
     * feelings, in the same stable UUID order the panel renders and the server maps.
     * Called from {@link #init()} and from {@link #containerTick()} when the
     * relationship set changes (a new individual met while the menu is open). Mere
     * value edits leave the UUID order unchanged, so they don't trigger a rebuild.
     */
    private void rebuildRelationshipButtons() {
        for (Button b : relationshipButtons) {
            this.removeWidget(b);
        }
        for (Button b : linkButtons) {
            this.removeWidget(b);
        }
        relationshipButtons.clear();
        linkButtons.clear();
        PlayerMobEntity mob = this.menu.getMob();
        if (mob == null) {
            relationshipOrder = List.of();
            return;
        }
        relationshipOrder = stableFeelingOrder(mob);
        int rowsTop = this.topPos + PANEL_TOP + REL_ROWS_DY;
        int shown = Math.min(MAX_RELATIONSHIP_ROWS, relationshipOrder.size());
        for (int i = 0; i < shown; i++) {
            int by = rowsTop + i * ROW_HEIGHT; // align button top with the row's face/text
            final int row = i;
            addRelationshipButton(relMinusX(), by, FeelingEditButtons.idFor(row, false), "-");
            addRelationshipButton(relPlusX(), by, FeelingEditButtons.idFor(row, true), "+");
            addLinkButton(relLinkX(), by, LinkEditButtons.idFor(row), relationshipOrder.get(row));
        }
    }

    /** The {@code [M]} Mirror toggle for one row — only meaningful for a PlayerMob target. */
    private void addLinkButton(int x, int y, int id, UUID target) {
        Button b = Button.builder(Component.literal("M"), btn -> sendButton(id))
            .bounds(x, y, REL_BTN_SIZE, REL_BTN_SIZE)
            .tooltip(Tooltip.create(Component.literal("Mirror: keep this feeling and the other mob's feeling back in sync")))
            .build();
        b.visible = editMode && !RelationIdentity.isPlayer(target);
        linkButtons.add(b);
        this.addRenderableWidget(b);
    }

    private void addRelationshipButton(int x, int y, int id, String glyph) {
        Button b = Button.builder(Component.literal(glyph), btn -> sendButton(id))
            .bounds(x, y, REL_BTN_SIZE, REL_BTN_SIZE).build();
        b.visible = editMode; // hidden until the Edit toggle is on (also covers the containerTick rebuild)
        relationshipButtons.add(b);
        this.addRenderableWidget(b);
    }

    /**
     * Keep the relationship buttons aligned with the live list. Cheap: only rebuilds
     * when the stable UUID order actually changes (a new individual met), which
     * editing a feeling value does not.
     */
    @Override
    protected void containerTick() {
        super.containerTick();
        PlayerMobEntity mob = this.menu.getMob();
        if (mob != null && !stableFeelingOrder(mob).equals(relationshipOrder)) {
            rebuildRelationshipButtons();
        }
        picker.tick(this.menu.candidateEntityIds());
        if (slimToggle != null) {
            slimToggle.setMessage(slimLabel());
        }
        if (nameBox != null && !nameBox.isFocused()) {
            commitName(); // the box was left: clicking elsewhere applies the name
        }
    }

    /**
     * The mob's relationships in the stable order shared with the server's
     * {@code FeelingLedger.uuidsSorted()} — the synced (all met) set, sorted by
     * UUID. So row index ↔ button id resolves to the same individual on both sides.
     */
    private static List<UUID> stableFeelingOrder(PlayerMobEntity mob) {
        List<UUID> ids = new ArrayList<>(mob.getSyncedFeelings().keySet());
        ids.sort(null); // UUID is Comparable — ascending, matches the server
        return ids;
    }

    private int relMinusX() {
        return this.leftPos + PANEL_X + BAR_WIDTH - 2 * REL_BTN_SIZE - REL_BTN_GAP;
    }

    private int relPlusX() {
        return this.leftPos + PANEL_X + BAR_WIDTH - REL_BTN_SIZE;
    }

    private int relLinkX() {
        return relMinusX() - REL_BTN_SIZE - REL_BTN_GAP;
    }

    /** A {@code [-] [+]} button pair for one trait, on its label line. Hidden unless {@link #editMode}. */
    private void addTraitButtons(int labelY, int downId, int upId) {
        int y = labelY - 2; // centre the 12px button on the ~8px label text
        addTraitArrow(minusX(), y, downId, "-");
        addTraitArrow(plusX(), y, upId, "+");
    }

    private void addTraitArrow(int x, int y, int id, String glyph) {
        Button b = Button.builder(Component.literal(glyph), btn -> sendButton(id))
            .bounds(x, y, BUTTON_SIZE, BUTTON_SIZE).build();
        b.visible = editMode;
        traitButtons.add(b);
        addRenderableWidget(b);
    }

    /** Send a disposition edit over the vanilla container-button channel; the server clamps + re-syncs. */
    private void sendButton(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    // Trait edit-cluster geometry (right-aligned to the bar). Depends on leftPos, set by init().
    private int clusterLeft() {
        return this.leftPos + PANEL_X + BAR_WIDTH - CLUSTER_W;
    }

    private int minusX() {
        return clusterLeft();
    }

    private int plusX() {
        return clusterLeft() + BUTTON_SIZE + BUTTON_GAP + VALUE_FIELD_W + BUTTON_GAP;
    }

    private int valueCenterX() {
        return clusterLeft() + BUTTON_SIZE + BUTTON_GAP + VALUE_FIELD_W / 2;
    }

    //? if >=26 {
    /*// 26.x renders screens via extractRenderState → extractContents → extractLabels. extractContents
    // runs Screen.extractRenderState (which extracts the renderable WIDGETS) FIRST, then translates
    // the pose to (leftPos, topPos) and calls extractLabels (before extractSlots). So we split it:
    //  - the panel + slot recesses go in extractContents BEFORE super, in absolute coords, so they
    //    sit behind BOTH the edit-button widgets and the slot items;
    //  - the disposition panel + objectives column go in extractLabels (window-local), on top.
    // Tooltips are handled by the base automatically (no renderTooltip).
    @Override
    public void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY); // absolute coords, BEFORE widgets + slots
        super.extractContents(g, mouseX, mouseY, partialTick);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        super.extractLabels(g, mouseX, mouseY);
        // extractLabels runs pose-translated to (leftPos, topPos). drawDispositionPanel and the coord
        // helpers all ADD leftPos/topPos for absolute space, so zero them for the duration: every
        // coordinate resolves window-local, the base translate puts it back, and value text still
        // lines up with the absolute edit-button widgets. (No g.pose() manipulation — the extractor
        // batches draws, so a mid-extract translate corrupts the slot rendering.)
        int lp = this.leftPos;
        int tp = this.topPos;
        this.leftPos = 0;
        this.topPos = 0;
        try {
            drawDispositionPanel(g);
            drawNameAndSkinStrip(g);
            drawObjectivesColumn(g, mouseX, mouseY);
        } finally {
            this.leftPos = lp;
            this.topPos = tp;
        }
    }
    *///?} else {
    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.render(guiGraphics, mouseX, mouseY, partialTick);
        drawDispositionPanel(guiGraphics);
        drawNameAndSkinStrip(guiGraphics);
        this.renderTooltip(guiGraphics, mouseX, mouseY);
    }
    //?}

    // pre-26: the base window-local label hook. On 26.x there is no renderLabels override —
    // extractLabels (above) calls drawObjectivesColumn directly in the same window-local space.
    //? if <26 {
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        super.renderLabels(guiGraphics, mouseX, mouseY);
        drawObjectivesColumn(guiGraphics, mouseX, mouseY);
    }
    //?}

    /**
     * Draws the Creative objectives column to the right of the inventory: the
     * mob's live goal stack ("Objective" then an indented phase), read from the
     * synced {@link PlayerMobEntity#getObjectivesReadout()}. Refreshes each frame
     * as the mob's goals change. Drawn in window-local coordinate space (origin at
     * the top-left of the panel) — pre-26 from renderLabels, on 26.x from extractLabels.
     */
    //? if >=26 {
    /*private void drawObjectivesColumn(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY) {
    *///?} else {
    private void drawObjectivesColumn(GuiGraphics guiGraphics, int mouseX, int mouseY) {
    //?}

        PlayerMobEntity mob = this.menu.getMob();
        if (mob == null) {
            return; // client fallback before the entity resolved — no live state
        }
        if (picker.isOpen()) {
            drawPickerColumn(guiGraphics);
            return;
        }
        if (parts.isOpen()) {
            drawPartsColumn(guiGraphics);
            return;
        }

        int gx = OBJECTIVES_X + 7;
        //? if >=26 {
        /*guiGraphics.text(this.font, "Objectives", gx, 6, OBJECTIVES_HEADER_COLOR, false);
        *///?} else {
        guiGraphics.drawString(this.font, "Objectives", gx, 6, OBJECTIVES_HEADER_COLOR, false);
        //?}

        String readout = mob.getObjectivesReadout();
        if (readout == null || readout.isEmpty()) {
            readout = "Idle";
        }

        int y = 20;
        for (String entry : readout.split("\n")) {
            int sep = entry.indexOf(" — ");
            if (sep >= 0) {
                //? if >=26 {
                /*guiGraphics.text(this.font, entry.substring(0, sep),
                    gx, y, OBJECTIVES_TEXT_COLOR, false);
                *///?} else {
                guiGraphics.drawString(this.font, entry.substring(0, sep),
                    gx, y, OBJECTIVES_TEXT_COLOR, false);
                //?}
                y += this.font.lineHeight + 1;
                //? if >=26 {
                /*guiGraphics.text(this.font, "  " + entry.substring(sep + 3),
                    gx, y, OBJECTIVES_SUB_COLOR, false);
                *///?} else {
                guiGraphics.drawString(this.font, "  " + entry.substring(sep + 3),
                    gx, y, OBJECTIVES_SUB_COLOR, false);
                //?}
                y += this.font.lineHeight + 3;
            } else {
                //? if >=26 {
                /*guiGraphics.text(this.font, entry, gx, y, OBJECTIVES_TEXT_COLOR, false);
                *///?} else {
                guiGraphics.drawString(this.font, entry, gx, y, OBJECTIVES_TEXT_COLOR, false);
                //?}
                y += this.font.lineHeight + 3;
            }
        }
    }

    //? if >=26 {
    /*// Called from extractRenderState on 26 (renderBg is no longer a base override — no @Override).
    protected void renderBg(GuiGraphicsExtractor guiGraphics, float partialTick, int mouseX, int mouseY) {
    *///?} else {
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
    //?}
        int x = this.leftPos;
        int y = this.topPos;

        // Raised panel: fill + bevel (light top-left, dark bottom-right).
        guiGraphics.fill(x, y, x + this.imageWidth, y + this.imageHeight, PANEL);
        guiGraphics.fill(x, y, x + this.imageWidth, y + 1, PANEL_HILIGHT);
        guiGraphics.fill(x, y, x + 1, y + this.imageHeight, PANEL_HILIGHT);
        guiGraphics.fill(x, y + this.imageHeight - 1, x + this.imageWidth, y + this.imageHeight, PANEL_SHADOW);
        guiGraphics.fill(x + this.imageWidth - 1, y, x + this.imageWidth, y + this.imageHeight, PANEL_SHADOW);

        // A tinted band behind each inventory, so the mob's slots and the viewer's read as two things.
        guiGraphics.fill(x + BAND_LEFT, y + MOB_BAND_TOP, x + BAND_RIGHT, y + MOB_BAND_BOTTOM, MOB_BAND_COLOR);
        guiGraphics.fill(x + BAND_LEFT, y + OWN_BAND_TOP, x + BAND_RIGHT, y + OWN_BAND_BOTTOM, OWN_BAND_COLOR);

        // Divider between the inventory area and the disposition panel.
        guiGraphics.fill(x + INVENTORY_WIDTH, y + 4, x + INVENTORY_WIDTH + 1, y + this.imageHeight - 4, PANEL_SHADOW);
        guiGraphics.fill(x + INVENTORY_WIDTH + 1, y + 4, x + INVENTORY_WIDTH + 2, y + this.imageHeight - 4, PANEL_HILIGHT);

        // Recessed cell behind every slot.
        for (Slot slot : this.menu.slots) {
            drawSlotRecess(guiGraphics, x + slot.x, y + slot.y);
        }

        // Bevelled divider between the disposition panel and the objectives column.
        int dividerX = x + OBJECTIVES_X;
        guiGraphics.fill(dividerX - 1, y + 4, dividerX, y + this.imageHeight - 4, PANEL_SHADOW);
        guiGraphics.fill(dividerX, y + 4, dividerX + 1, y + this.imageHeight - 4, PANEL_HILIGHT);
    }

    /** Draws an 18×18 recessed cell whose 16×16 interior sits at ({@code sx},{@code sy}). */
    //? if >=26 {
    /*private void drawSlotRecess(GuiGraphicsExtractor g, int sx, int sy) {
    *///?} else {
    private void drawSlotRecess(GuiGraphics g, int sx, int sy) {
    //?}
        int x0 = sx - 1;
        int y0 = sy - 1;
        g.fill(x0, y0, x0 + 18, y0 + 18, SLOT_BG);
        g.fill(x0, y0, x0 + 18, y0 + 1, SLOT_SHADOW);          // top
        g.fill(x0, y0, x0 + 1, y0 + 18, SLOT_SHADOW);          // left
        g.fill(x0, y0 + 17, x0 + 18, y0 + 18, SLOT_HILIGHT);   // bottom
        g.fill(x0 + 17, y0, x0 + 18, y0 + 18, SLOT_HILIGHT);   // right
    }

    // ---- Disposition panel ------------------------------------------------

    //? if >=26 {
    /*private void drawDispositionPanel(GuiGraphicsExtractor g) {
    *///?} else {
    private void drawDispositionPanel(GuiGraphics g) {
    //?}
        int x = this.leftPos + PANEL_X;
        int top = this.topPos + PANEL_TOP;
        PlayerMobEntity mob = this.menu.getMob();
        if (mob == null) {
            //? if >=26 {
            /*g.text(this.font, Component.literal("(no data)"), x, top, MUTED_COLOR, false);
            *///?} else {
            g.drawString(this.font, Component.literal("(no data)"), x, top, MUTED_COLOR, false);
            //?}
            return;
        }

        //? if >=26 {
        /*g.text(this.font, Component.literal("Traits"), x, top + TRAITS_HEADER_DY, LABEL_COLOR, false);
        *///?} else {
        g.drawString(this.font, Component.literal("Traits"), x, top + TRAITS_HEADER_DY, LABEL_COLOR, false);
        //?}
        drawTrait(g, x, top + FF_LABEL_DY, top + FF_BAR_DY, "Fight/Flight", mob.getSyncedFightFlight());
        drawTrait(g, x, top + FRIEND_LABEL_DY, top + FRIEND_BAR_DY, "Friendliness", mob.getSyncedFriendliness());
        drawTrait(g, x, top + REACT_LABEL_DY, top + REACT_BAR_DY, "Reaction", mob.getSyncedReactionSpeed());
        drawProfileRow(g, x, top + READING_DY, "Reading",
            String.valueOf(this.menu.profileValue(ProfileEditButtons.SLOT_READING)), VALUE_COLOR);
        drawProfileRow(g, x, top + WRITING_DY, "Writing",
            String.valueOf(this.menu.profileValue(ProfileEditButtons.SLOT_WRITING)), VALUE_COLOR);
        int shopping = this.menu.profileValue(ProfileEditButtons.SLOT_SHOPPING);
        drawProfileRow(g, x, top + SHOPPING_DY, "Shopping",
            shopping == ProfileEditButtons.UNSET ? "?" : String.valueOf(shopping),
            shopping == ProfileEditButtons.UNSET ? MUTED_COLOR : VALUE_COLOR);

        //? if >=26 {
        /*g.text(this.font, Component.literal("Relationships"), x, top + REL_HEADER_DY, LABEL_COLOR, false);
        *///?} else {
        g.drawString(this.font, Component.literal("Relationships"), x, top + REL_HEADER_DY, LABEL_COLOR, false);
        //?}
        int y = top + REL_ROWS_DY;

        Map<UUID, Float> feelings = mob.getSyncedFeelings();
        if (feelings.isEmpty()) {
            //? if >=26 {
            /*g.text(this.font, Component.literal("none yet"), x, y, MUTED_COLOR, false);
            *///?} else {
            g.drawString(this.font, Component.literal("none yet"), x, y, MUTED_COLOR, false);
            //?}
            return;
        }
        // Same stable UUID order as the edit buttons and the server mapping, so each
        // row's [-]/[+] edits the individual shown on that row.
        List<UUID> order = stableFeelingOrder(mob);
        Set<UUID> linked = mob.getSyncedLinked();
        int shown = Math.min(MAX_RELATIONSHIP_ROWS, order.size());
        for (int i = 0; i < shown; i++) {
            UUID id = order.get(i);
            drawRelationshipRow(g, x, y, id, feelings.get(id), RelationIdentity.backFeeling(mob, id), linked.contains(id));
            y += ROW_HEIGHT;
        }
        if (order.size() > shown) {
            //? if >=26 {
            /*g.text(this.font, Component.literal("+" + (order.size() - shown) + " more"),
                x, y, MUTED_COLOR, false);
            *///?} else {
            g.drawString(this.font, Component.literal("+" + (order.size() - shown) + " more"),
                x, y, MUTED_COLOR, false);
            //?}
        }
    }

    /**
     * One trait row: the label on the left, the live value centred between its
     * {@code [-]}/{@code [+]} edit buttons (those are widgets added in
     * {@link #init()}), and a 0–10 fill bar below.
     */
    //? if >=26 {
    /*private void drawTrait(GuiGraphicsExtractor g, int x, int labelY, int barY, String label, int value) {
    *///?} else {
    private void drawTrait(GuiGraphics g, int x, int labelY, int barY, String label, int value) {
    //?}
        //? if >=26 {
        /*g.text(this.font, Component.literal(label), x, labelY, VALUE_COLOR, false);
        *///?} else {
        g.drawString(this.font, Component.literal(label), x, labelY, VALUE_COLOR, false);
        //?}
        String text = String.valueOf(value);
        //? if >=26 {
        /*g.text(this.font, Component.literal(text),
            valueCenterX() - this.font.width(text) / 2, labelY, VALUE_COLOR, false);
        *///?} else {
        g.drawString(this.font, Component.literal(text),
            valueCenterX() - this.font.width(text) / 2, labelY, VALUE_COLOR, false);
        //?}
        g.fill(x, barY, x + BAR_WIDTH, barY + 3, 0xFF555555);
        int filled = Math.round(BAR_WIDTH * clamp01(value / 10f));
        g.fill(x, barY, x + filled, barY + 3, 0xFF4060C0);
    }

    //? if >=26 {
    /*private void drawText(GuiGraphicsExtractor g, String text, int x, int y, int color) {
        g.text(this.font, text, x, y, color, false);
    }
    *///?} else {
    private void drawText(GuiGraphics g, String text, int x, int y, int color) {
        g.drawString(this.font, text, x, y, color, false);
    }
    //?}

    /** A profile row: label on the left, its value centred where the trait values sit. No bar. */
    //? if >=26 {
    /*private void drawProfileRow(GuiGraphicsExtractor g, int x, int labelY, String label, String value, int color) {
    *///?} else {
    private void drawProfileRow(GuiGraphics g, int x, int labelY, String label, String value, int color) {
    //?}
        drawText(g, label, x, labelY, VALUE_COLOR);
        drawText(g, value, valueCenterX() - this.font.width(value) / 2, labelY, color);
    }

    /** The labels of the name and skin strip, and which skin the mob wears between the arrows. */
    //? if >=26 {
    /*private void drawNameAndSkinStrip(GuiGraphicsExtractor g) {
    *///?} else {
    private void drawNameAndSkinStrip(GuiGraphics g) {
    //?}
        PlayerMobEntity mob = this.menu.getMob();
        if (mob == null) {
            return;
        }
        drawInventoryHeaders(g, mob);
        if (!editMode) {
            return;
        }
        int x = this.leftPos + STRIP_X;
        int textDy = (STRIP_ROW_H - 8) / 2;
        drawText(g, "Name", x, this.topPos + NAME_Y + textDy, LABEL_COLOR);
        drawText(g, "Skin", x, this.topPos + SKIN_Y + textDy, LABEL_COLOR);
        String skin = mob.getSkinTextureUrl().isEmpty()
            ? (mob.getSkinIndex() + 1) + " of " + PlayerMobEntity.SKIN_COUNT : "Custom";
        int from = STRIP_FIELD_X + SKIN_ARROW_W;
        int to = STRIP_RIGHT - SLIM_W - 2 - SKIN_ARROW_W;
        drawText(g, skin, this.leftPos + (from + to) / 2 - this.font.width(skin) / 2,
            this.topPos + SKIN_Y + textDy, VALUE_COLOR);
    }

    /** Whose slots are whose: the mob's name over its gear and backpack, "Your inventory" over the viewer's. */
    //? if >=26 {
    /*private void drawInventoryHeaders(GuiGraphicsExtractor g, PlayerMobEntity mob) {
    *///?} else {
    private void drawInventoryHeaders(GuiGraphics g, PlayerMobEntity mob) {
    //?}
        String name = nameDraft != null && !nameDraft.isBlank() ? nameDraft.trim()
            : mob.hasCustomName() ? mob.getCustomName().getString() : "Player mob";
        String header = RelationIdentity.trimTo(this.font, name, BAND_RIGHT - STRIP_X - this.font.width("'s items") - 4)
            + "'s items";
        drawText(g, header, this.leftPos + STRIP_X, this.topPos + MOB_HEADER_Y, MOB_HEADER_COLOR);
        drawText(g, "Your inventory", this.leftPos + STRIP_X, this.topPos + INVENTORY_LABEL_Y, OWN_HEADER_COLOR);
    }

    /**
     * The reaction parts panel in place of the objectives column: one row per channel, its own
     * value between the arrows, or the overall Reaction value in grey while it follows that.
     * Window-local coordinates, like {@link #drawObjectivesColumn}.
     */
    //? if >=26 {
    /*private void drawPartsColumn(GuiGraphicsExtractor g) {
    *///?} else {
    private void drawPartsColumn(GuiGraphics g) {
    //?}
        PlayerMobEntity mob = this.menu.getMob();
        int gx = OBJECTIVES_X + ReactionPartsPanel.PAD;
        drawText(g, "Reaction parts", gx + 3, ReactionPartsPanel.HEADER_Y, OBJECTIVES_HEADER_COLOR);
        int overall = mob.getSyncedReactionSpeed();
        for (int i = 0; i < ReactionChannel.SPECIFIC.length; i++) {
            int y = ReactionPartsPanel.rowY(i);
            drawText(g, ReactionChannel.SPECIFIC[i].key(), gx + 3, y, OBJECTIVES_TEXT_COLOR);
            int own = this.menu.profileValue(ProfileEditButtons.slotForChannel(i));
            boolean follows = own == ProfileEditButtons.UNSET;
            String value = String.valueOf(follows ? overall : own);
            drawText(g, value, OBJECTIVES_X + ReactionPartsPanel.valueCenterX() - this.font.width(value) / 2,
                y, follows ? MUTED_COLOR : VALUE_COLOR);
        }
        drawText(g, "Grey = follows Reaction", gx + 3, ReactionPartsPanel.legendY(), OBJECTIVES_SUB_COLOR);
    }

    /**
     * One relationship row: face, name, the other mob's feeling back ({@code ←7.0}, muted, or
     * {@code –} for a player / unloaded mob), this mob's feeling, then the {@code [M] [-] [+]}
     * widgets. A linked row gets a green underline beneath its {@code [M]} (edit mode only,
     * where the button is).
     */
    //? if >=26 {
    /*private void drawRelationshipRow(GuiGraphicsExtractor g, int x, int y, UUID id, float feeling,
                                     Float back, boolean linked) {
        // PlayerFaceRenderer became PlayerFaceExtractor in 26.2: it blits the 8x8 base face +
        // hat overlay from the 64x64 skin using normalised (0-1) UVs internally. White, opaque.
        PlayerFaceExtractor.extractRenderState(g, RelationIdentity.faceTexture(id), x, y, FACE_SIZE, true, false, 0xFFFFFFFF);
        String name = identity.name(id);
        g.text(this.font, Component.literal(trim(name)), x + FACE_SIZE + 3, y, VALUE_COLOR, false);
        String value = String.format(Locale.ROOT, "%.1f", feeling);
        int vx = relLinkX() - 2 - this.font.width(value); // just left of the [M] button
        g.text(this.font, Component.literal(value), vx, y, feelingColor(feeling), false);
        drawBackValue(g, backText(back), vx - 3, y, back == null ? MUTED_COLOR : feelingColor(back));
        if (linked && editMode) {
            g.fill(relLinkX(), y + REL_BTN_SIZE, relLinkX() + REL_BTN_SIZE, y + REL_BTN_SIZE + 1, LINKED_COLOR);
        }
    }

    // Small right-aligned text: scale the pose around the draw so the string renders at
    // BACK_TEXT_SCALE, bottom-aligned with the full-size value beside it. The extractor captures
    // the matrix per draw, so a push/scale/pop around one string leaves the rest untouched.
    private void drawBackValue(GuiGraphicsExtractor g, String text, int rightX, int y, int color) {
        float s = BACK_TEXT_SCALE;
        int w = Math.round(this.font.width(text) * s);
        int top = y + Math.round(this.font.lineHeight * (1 - s));
        g.pose().pushMatrix();
        g.pose().scale(s);
        g.text(this.font, text, Math.round((rightX - w) / s), Math.round(top / s), color, false);
        g.pose().popMatrix();
    }
    *///?} else {
    private void drawRelationshipRow(GuiGraphics g, int x, int y, UUID id, float feeling,
                                     Float back, boolean linked) {
        //? if >=1.21.11 {
        /*PlayerFaceRenderer.draw(g, RelationIdentity.faceTexture(id), x, y, FACE_SIZE, true, false, 0xFFFFFFFF);
        *///?} else {
        PlayerFaceRenderer.draw(g, RelationIdentity.faceTexture(id), x, y, FACE_SIZE, true, false);
        //?}
        String name = identity.name(id);
        g.drawString(this.font, Component.literal(trim(name)), x + FACE_SIZE + 3, y, VALUE_COLOR, false);
        String value = String.format(Locale.ROOT, "%.1f", feeling);
        int vx = relLinkX() - 2 - this.font.width(value); // just left of the [M] button
        g.drawString(this.font, Component.literal(value), vx, y, feelingColor(feeling), false);
        drawBackValue(g, backText(back), vx - 3, y, back == null ? MUTED_COLOR : feelingColor(back));
        if (linked && editMode) {
            g.fill(relLinkX(), y + REL_BTN_SIZE, relLinkX() + REL_BTN_SIZE, y + REL_BTN_SIZE + 1, LINKED_COLOR);
        }
    }

    /**
     * Small right-aligned text: scale the pose around the draw so the string renders at
     * {@link #BACK_TEXT_SCALE}, bottom-aligned with the full-size value beside it.
     */
    private void drawBackValue(GuiGraphics g, String text, int rightX, int y, int color) {
        float s = BACK_TEXT_SCALE;
        int w = Math.round(this.font.width(text) * s);
        int top = y + Math.round(this.font.lineHeight * (1 - s));
        // 1.21.6+ GUI pose is a 2D Matrix3x2fStack (pushMatrix/scale(s)/popMatrix).
        //? if >=1.21.11 {
        /*g.pose().pushMatrix();
        g.pose().scale(s);
        g.drawString(this.font, text, Math.round((rightX - w) / s), Math.round(top / s), color, false);
        g.pose().popMatrix();
        *///?} else {
        g.pose().pushPose();
        g.pose().scale(s, s, 1.0F);
        g.drawString(this.font, text, Math.round((rightX - w) / s), Math.round(top / s), color, false);
        g.pose().popPose();
        //?}
    }
    //?}

    /** {@code ←7.0} for a known feeling back, {@code –} when there is none to show. */
    private static String backText(Float back) {
        return back == null ? "–" : "←" + String.format(Locale.ROOT, "%.1f", back);
    }

    /**
     * The add-relation picker in place of the objectives column: header, then each candidate
     * row's face + name drawn over its (empty-labelled) row button. Window-local coordinates,
     * like {@link #drawObjectivesColumn}. A candidate whose entity hasn't been tracked yet
     * (the data-slot sync can beat the entity-track packet by a tick) shows "…" and its row
     * is disabled until it resolves.
     */
    //? if >=26 {
    /*private void drawPickerColumn(GuiGraphicsExtractor g) {
    *///?} else {
    private void drawPickerColumn(GuiGraphics g) {
    //?}
        int gx = OBJECTIVES_X + RelationPicker.PAD;
        //? if >=26 {
        /*g.text(this.font, "Add relation", gx + 3, RelationPicker.HEADER_Y, OBJECTIVES_HEADER_COLOR, false);
        *///?} else {
        g.drawString(this.font, "Add relation", gx + 3, RelationPicker.HEADER_Y, OBJECTIVES_HEADER_COLOR, false);
        //?}
        List<Integer> ids = picker.candidateIds();
        if (ids.isEmpty()) {
            //? if >=26 {
            /*g.text(this.font, "nobody nearby", gx + 3, RelationPicker.ROWS_Y + 2, OBJECTIVES_SUB_COLOR, false);
            *///?} else {
            g.drawString(this.font, "nobody nearby", gx + 3, RelationPicker.ROWS_Y + 2, OBJECTIVES_SUB_COLOR, false);
            //?}
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        for (int row = 0; row < ids.size(); row++) {
            int y = RelationPicker.ROWS_Y + row * RelationPicker.ROW_H + 2; // centre 8px face in the 12px button
            Entity e = mc.level == null ? null : mc.level.getEntity(ids.get(row));
            boolean resolved = e instanceof LivingEntity living && RelationCandidates.isCandidateKind(living);
            picker.setRowActive(row, resolved);
            if (!resolved) {
                //? if >=26 {
                /*g.text(this.font, "…", gx + 3, y, OBJECTIVES_SUB_COLOR, false);
                *///?} else {
                g.drawString(this.font, "…", gx + 3, y, OBJECTIVES_SUB_COLOR, false);
                //?}
                continue;
            }
            UUID id = e.getUUID();
            //? if >=26 {
            /*PlayerFaceExtractor.extractRenderState(g, RelationIdentity.faceTexture(id), gx + 3, y, FACE_SIZE, true, false, 0xFFFFFFFF);
            g.text(this.font, RelationIdentity.trimTo(this.font, identity.name(id), RelationPicker.WIDTH - FACE_SIZE - 10),
                gx + 3 + FACE_SIZE + 3, y, OBJECTIVES_TEXT_COLOR, false);
            *///?} else {
            //? if >=1.21.11 {
            /*PlayerFaceRenderer.draw(g, RelationIdentity.faceTexture(id), gx + 3, y, FACE_SIZE, true, false, 0xFFFFFFFF);
            *///?} else {
            PlayerFaceRenderer.draw(g, RelationIdentity.faceTexture(id), gx + 3, y, FACE_SIZE, true, false);
            //?}
            g.drawString(this.font, RelationIdentity.trimTo(this.font, identity.name(id), RelationPicker.WIDTH - FACE_SIZE - 10),
                gx + 3 + FACE_SIZE + 3, y, OBJECTIVES_TEXT_COLOR, false);
            //?}
        }
    }

    // ---- helpers ----------------------------------------------------------

    /** Truncate a name to fit the relationship row's name column (face … value [-] [+]). */
    private String trim(String name) {
        return RelationIdentity.trimTo(this.font, name, BAR_WIDTH - (FACE_SIZE + 3)
            - (3 * REL_BTN_SIZE + 2 * REL_BTN_GAP) - this.font.width("10.0") - Math.round(this.font.width("←10.0") * BACK_TEXT_SCALE) - 7);
    }

    /** Hate (red) → neutral → love (green) colour for a 0–10 feeling. */
    private static int feelingColor(float feeling) {
        float t = clamp01(feeling / 10f);
        int r = (int) (0xC0 * (1 - t) + 0x30 * t);
        int gch = (int) (0x40 * (1 - t) + 0xB0 * t);
        return 0xFF000000 | (r << 16) | (gch << 8) | 0x30;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}
