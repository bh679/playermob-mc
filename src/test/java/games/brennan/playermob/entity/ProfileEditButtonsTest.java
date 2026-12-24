package games.brennan.playermob.entity;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for {@link ProfileEditButtons}: id layout, channel arrows and value slots. */
class ProfileEditButtonsTest {

    @Test
    void sitsAfterLinkIdsAndFitsAByte() {
        int lastLink = LinkEditButtons.idFor(LinkEditButtons.MAX_ROWS - 1);
        assertEquals(lastLink + 1, ProfileEditButtons.BASE);
        assertFalse(LinkEditButtons.isLinkButton(ProfileEditButtons.BASE));
        assertTrue(ProfileEditButtons.END - 1 <= RelationPickerButtons.MAX_BUTTON_ID,
            "id " + (ProfileEditButtons.END - 1) + " exceeds the 1.20.1 byte-wide button id");
    }

    @Test
    void everyIdIsDistinctAndInRange() {
        Set<Integer> ids = new HashSet<>();
        int[] named = {
            ProfileEditButtons.READING_DOWN, ProfileEditButtons.READING_UP,
            ProfileEditButtons.WRITING_DOWN, ProfileEditButtons.WRITING_UP,
            ProfileEditButtons.SHOPPING_DOWN, ProfileEditButtons.SHOPPING_UP,
            ProfileEditButtons.CLOSES_DOORS, ProfileEditButtons.SKIN_PREV, ProfileEditButtons.SKIN_NEXT,
            ProfileEditButtons.SKIN_SLIM, ProfileEditButtons.SKIN_FROM_NAME, ProfileEditButtons.CHANNELS_CLEAR};
        for (int id : named) {
            assertTrue(ProfileEditButtons.isProfileButton(id));
            assertFalse(ProfileEditButtons.isChannelButton(id));
            assertTrue(ids.add(id), "duplicate id " + id);
        }
        for (int c = 0; c < ReactionChannel.SPECIFIC.length; c++) {
            assertTrue(ids.add(ProfileEditButtons.idForChannel(c, false)));
            assertTrue(ids.add(ProfileEditButtons.idForChannel(c, true)));
        }
        assertEquals(ProfileEditButtons.END - ProfileEditButtons.BASE, ids.size());
        assertFalse(ProfileEditButtons.isProfileButton(ProfileEditButtons.BASE - 1));
        assertFalse(ProfileEditButtons.isProfileButton(ProfileEditButtons.END));
    }

    @Test
    void channelArrowsRoundTrip() {
        for (int c = 0; c < ReactionChannel.SPECIFIC.length; c++) {
            int down = ProfileEditButtons.idForChannel(c, false);
            int up = ProfileEditButtons.idForChannel(c, true);
            assertTrue(ProfileEditButtons.isChannelButton(down));
            assertTrue(ProfileEditButtons.isChannelButton(up));
            assertEquals(ReactionChannel.SPECIFIC[c], ProfileEditButtons.channelOf(down));
            assertEquals(ReactionChannel.SPECIFIC[c], ProfileEditButtons.channelOf(up));
            assertEquals(-1, ProfileEditButtons.channelDelta(down));
            assertEquals(1, ProfileEditButtons.channelDelta(up));
        }
    }

    @Test
    void everyChannelHasItsOwnSlot() {
        Set<Integer> slots = new HashSet<>(Set.of(
            ProfileEditButtons.SLOT_READING, ProfileEditButtons.SLOT_WRITING,
            ProfileEditButtons.SLOT_SHOPPING, ProfileEditButtons.SLOT_CLOSES_DOORS));
        for (int c = 0; c < ReactionChannel.SPECIFIC.length; c++) {
            assertTrue(slots.add(ProfileEditButtons.slotForChannel(c)));
        }
        assertEquals(ProfileEditButtons.SLOT_COUNT, slots.size());
    }

    @Test
    void clearingChannelsMakesThemFollowTheOverallTrait() {
        DispositionTraits traits = new DispositionTraits();
        traits.setReactionSpeed(4);
        traits.setReactionSpeed(ReactionChannel.MELEE, 9);
        assertTrue(traits.hasOwnReactionSpeed(ReactionChannel.MELEE));
        traits.clearChannelSpeeds();
        assertFalse(traits.hasOwnReactionSpeed(ReactionChannel.MELEE));
        assertEquals(4, traits.reactionSpeed(ReactionChannel.MELEE));
    }
}
