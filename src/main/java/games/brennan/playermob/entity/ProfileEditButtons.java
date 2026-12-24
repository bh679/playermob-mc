package games.brennan.playermob.entity;

/**
 * Button ids and synced value slots for the Creative editor's <b>profile</b> controls in
 * {@code PlayerMobScreen}: the reading, writing and shopping traits, the closes-doors toggle, the
 * skin steps, and the per-channel reaction speeds of the "Parts" panel.
 *
 * <p>Like {@link TraitEditButtons}, the ids ride the vanilla container-button channel and are
 * applied server-side by {@code PlayerMobEntity.applyProfileEditButton}; this class only names
 * them, so the wire contract has one source of truth and unit-tests without a world. The block
 * starts after the last {@link LinkEditButtons} id and must stay within the byte-wide 1.20.1
 * button packet ({@link RelationPickerButtons#MAX_BUTTON_ID}).</p>
 *
 * <p>The values those buttons change are not entity-synced, so the menu publishes them to the
 * screen through data slots ({@link #SLOT_COUNT} of them, see the {@code SLOT_*} constants).</p>
 */
public final class ProfileEditButtons {

    /** First profile id: right after the last Mirror toggle. */
    public static final int BASE = LinkEditButtons.LINK_BASE + LinkEditButtons.MAX_ROWS;

    public static final int READING_DOWN = BASE;
    public static final int READING_UP = BASE + 1;
    public static final int WRITING_DOWN = BASE + 2;
    public static final int WRITING_UP = BASE + 3;
    public static final int SHOPPING_DOWN = BASE + 4;
    public static final int SHOPPING_UP = BASE + 5;
    /** Flip whether the mob closes doors behind itself. */
    public static final int CLOSES_DOORS = BASE + 6;
    /** Step to the previous / next bundled skin, dropping any player or custom skin. */
    public static final int SKIN_PREV = BASE + 7;
    public static final int SKIN_NEXT = BASE + 8;
    /** Flip the slim-arms model. */
    public static final int SKIN_SLIM = BASE + 9;
    /** Copy the skin of the player the mob is named after. */
    public static final int SKIN_FROM_NAME = BASE + 10;
    /** Every reaction channel follows the overall trait again. */
    public static final int CHANNELS_CLEAR = BASE + 11;
    /** First channel arrow; channel {@code c} of {@link ReactionChannel#SPECIFIC} takes two ids. */
    public static final int CHANNEL_BASE = BASE + 12;
    /** One past the last profile id. */
    public static final int END = CHANNEL_BASE + ReactionChannel.SPECIFIC.length * 2;

    // ---- Synced value slots (menu data) -----------------------------------

    public static final int SLOT_READING = 0;
    public static final int SLOT_WRITING = 1;
    /** {@link #UNSET} until the mob has a shopping score. */
    public static final int SLOT_SHOPPING = 2;
    /** 1 = closes doors, 0 = leaves them. */
    public static final int SLOT_CLOSES_DOORS = 3;
    /** First channel slot; {@link #UNSET} while the channel follows the overall trait. */
    public static final int SLOT_CHANNEL_BASE = 4;
    public static final int SLOT_COUNT = SLOT_CHANNEL_BASE + ReactionChannel.SPECIFIC.length;
    /** A slot with no value of its own. */
    public static final int UNSET = -1;

    private ProfileEditButtons() {
    }

    public static boolean isProfileButton(int id) {
        return id >= BASE && id < END;
    }

    /** The arrow id that moves channel {@code index} of {@link ReactionChannel#SPECIFIC}. */
    public static int idForChannel(int index, boolean up) {
        return CHANNEL_BASE + index * 2 + (up ? 1 : 0);
    }

    public static boolean isChannelButton(int id) {
        return id >= CHANNEL_BASE && id < END;
    }

    /** The channel a channel arrow {@code id} moves. Only valid when {@link #isChannelButton}. */
    public static ReactionChannel channelOf(int id) {
        return ReactionChannel.SPECIFIC[(id - CHANNEL_BASE) / 2];
    }

    /** +1 for an up arrow, -1 for a down arrow. Only valid when {@link #isChannelButton}. */
    public static int channelDelta(int id) {
        return ((id - CHANNEL_BASE) & 1) == 1 ? 1 : -1;
    }

    /** The data slot that carries channel {@code index}'s own value. */
    public static int slotForChannel(int index) {
        return SLOT_CHANNEL_BASE + index;
    }
}
