package games.brennan.playermob.entity;

import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.PotionPolicy.Effect;
import games.brennan.playermob.entity.PotionPolicy.Kind;
import games.brennan.playermob.entity.PotionPolicy.Nature;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link PotionPolicy}. */
class PotionPolicyTest {

    private static final float MAX = 20F;

    private static final Effect HEALTH = good(PotionPolicy.INSTANT_HEALTH);
    private static final Effect REGEN = good(PotionPolicy.REGENERATION);
    private static final Effect FIRE = good(PotionPolicy.FIRE_RESISTANCE);
    private static final Effect WATER = good(PotionPolicy.WATER_BREATHING);
    private static final Effect STRENGTH = good("effect.minecraft.strength");
    private static final Effect MODDED = good("effect.somemod.stoneskin");
    private static final Effect HARMING = bad(PotionPolicy.INSTANT_DAMAGE);
    private static final Effect POISON = bad("effect.minecraft.poison");
    private static final Effect SLOWNESS = bad("effect.minecraft.slowness");

    private static Effect good(String id) {
        return new Effect(id, Nature.HELPFUL, true);
    }

    private static Effect bad(String id) {
        return new Effect(id, Nature.HARMFUL, true);
    }

    private static Effect wasted(Effect effect) {
        return new Effect(effect.id(), effect.nature(), false);
    }

    private static Tier tier(int reaction) {
        return CombatConsumablePolicy.tierFor(reaction);
    }

    @Test
    void theNamedEffectsExist() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Set<String> ids = BuiltInRegistries.MOB_EFFECT.stream().map(e -> e.getDescriptionId()).collect(Collectors.toSet());
        for (String id : List.of(PotionPolicy.INSTANT_HEALTH, PotionPolicy.INSTANT_DAMAGE, PotionPolicy.REGENERATION,
                PotionPolicy.FIRE_RESISTANCE, PotionPolicy.WATER_BREATHING, STRENGTH.id(),
                "effect.minecraft.slow_falling", "effect.minecraft.night_vision", "effect.minecraft.jump_boost")) {
            assertTrue(ids.contains(id), id);
        }
    }

    @Test
    void sortsByEffects() {
        assertEquals(Kind.HEALING, PotionPolicy.classify(List.of(HEALTH)));
        assertEquals(Kind.HEALING, PotionPolicy.classify(List.of(STRENGTH, REGEN)));
        assertEquals(Kind.BUFF, PotionPolicy.classify(List.of(STRENGTH)));
        assertEquals(Kind.BUFF, PotionPolicy.classify(List.of(MODDED)));
        assertEquals(Kind.BUFF, PotionPolicy.classify(List.of(STRENGTH, FIRE)));
        assertEquals(Kind.FIRE_RESISTANCE, PotionPolicy.classify(List.of(FIRE)));
        assertEquals(Kind.WATER_BREATHING, PotionPolicy.classify(List.of(WATER)));
        assertEquals(Kind.HARMFUL, PotionPolicy.classify(List.of(POISON, SLOWNESS)));
    }

    @Test
    void leavesTheRestAlone() {
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of()), "water");
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of(SLOWNESS, good("effect.minecraft.resistance"))), "turtle master");
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of(good("effect.minecraft.night_vision"))));
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of(good("effect.minecraft.slow_falling"))));
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of(bad("effect.minecraft.oozing"))));
        assertEquals(Kind.NONE, PotionPolicy.classify(List.of(
            STRENGTH, new Effect("effect.somemod.odd", Nature.NEUTRAL, true))), "partly unknown");
    }

    @Test
    void neverWastesOne() {
        assertTrue(PotionPolicy.worthUsing(List.of(STRENGTH)));
        assertFalse(PotionPolicy.worthUsing(List.of(wasted(STRENGTH))));
        assertTrue(PotionPolicy.worthUsing(List.of(wasted(STRENGTH), REGEN)), "one of the two is new");
        assertFalse(PotionPolicy.hurtsFoe(List.of(wasted(POISON)), false));
    }

    @Test
    void throwsHarmAtTheLivingAndHealingAtTheUndead() {
        assertTrue(PotionPolicy.hurtsFoe(List.of(HARMING), false));
        assertFalse(PotionPolicy.hurtsFoe(List.of(HEALTH), false));
        assertFalse(PotionPolicy.hurtsFoe(List.of(STRENGTH), false));

        assertFalse(PotionPolicy.hurtsFoe(List.of(HARMING), true));
        assertTrue(PotionPolicy.hurtsFoe(List.of(HEALTH), true));
        assertFalse(PotionPolicy.hurtsFoe(List.of(wasted(REGEN)), true));
        assertTrue(PotionPolicy.hurtsFoe(List.of(SLOWNESS), true));
        assertFalse(PotionPolicy.hurtsFoe(List.of(wasted(POISON)), true), "the undead are immune");
    }

    @Test
    void throwsFromSix() {
        assertFalse(PotionPolicy.throwsPotions(tier(3)));
        assertFalse(PotionPolicy.throwsPotions(tier(5)));
        assertTrue(PotionPolicy.throwsPotions(tier(6)));
        assertTrue(PotionPolicy.throwsPotions(tier(8)));
    }

    @Test
    void throwsWithCareFromEight() {
        assertFalse(PotionPolicy.throwsWithCare(tier(7)));
        assertTrue(PotionPolicy.throwsWithCare(tier(8)));
        assertTrue(PotionPolicy.wouldCatchSelf(5.9));
        assertFalse(PotionPolicy.wouldCatchSelf(6.0));
    }

    @Test
    void aimSteadiesWithReactionSpeed() {
        assertEquals(8F, PotionPolicy.aimError(6));
        assertEquals(4F, PotionPolicy.aimError(8));
        assertEquals(0F, PotionPolicy.aimError(10));
    }

    @Test
    void aThrowLandsAtTheFoesFeet() {
        for (double distance = 2; distance <= PotionPolicy.THROW_RANGE; distance += 1) {
            assertEquals(distance, landing(new Vec3(distance, -1.5, 0), Vec3.ZERO), 0.8, "at " + distance);
        }
    }

    @Test
    void aThrowLeadsAMovingFoe() {
        double landing = landing(new Vec3(8, -1.5, 0), new Vec3(-0.1, 0, 0));
        assertTrue(landing < 7.3 && landing > 5.5, "landed at " + landing);
        assertTrue(landing(new Vec3(8, -1.5, 0), new Vec3(-5, 0, 0)) > 4, "a lurch doesn't throw the aim far off");
    }

    @Test
    void aCarefulThrowNeverLandsOnTheThrower() {
        Vec3 charging = new Vec3(-0.4, 0, 0);
        assertTrue(landing(new Vec3(6, -1.5, 0), charging, false) < 4, "a careless throw does");
        for (double distance = 4; distance <= 10; distance += 0.5) {
            double landing = landing(new Vec3(distance, -1.5, 0), charging, true);
            assertTrue(landing > 4, distance + " blocks: landed at " + landing);
        }
    }

    @Test
    void aHarderThrowFliesUnderADoorFrame() {
        Vec3 toFoe = new Vec3(10, -1.5, 0);
        double overDoor = peak(toFoe, PotionPolicy.THROW_SPEED);
        assertTrue(overDoor > 0.5, "the gentle one hits the frame, rising " + overDoor);
        assertTrue(peak(toFoe, 1.0) < 0.4, "the harder one doesn't, rising " + peak(toFoe, 1.0));
    }

    private static double peak(Vec3 toFoe, double speed) {
        Vec3 velocity = PotionPolicy.throwVelocity(toFoe, Vec3.ZERO, Vec3.ZERO, true, speed);
        double at = 0;
        for (; velocity.y > 0; velocity = PotionPolicy.slowed(velocity)) at += velocity.y;
        return at;
    }

    @Test
    void aTrainCarryingBothChangesNothingBetweenThem() {
        Vec3 train = new Vec3(0.1, 0, 0);
        Vec3 toFoe = new Vec3(7, -1.5, 0);
        Vec3 still = PotionPolicy.throwVelocity(toFoe, Vec3.ZERO, Vec3.ZERO, true, 1.0);
        Vec3 moving = PotionPolicy.throwVelocity(toFoe, train, train, true, 1.0);
        assertEquals(still.x, moving.x, 1.0E-9);
        assertTrue(moving.y > still.y, "it has farther to fly over the ground");
    }

    @Test
    void aFoeCloseByOrChargingMeetsThePotionTooNear() {
        assertFalse(PotionPolicy.burstsTooNear(9, 0.25, 0.75));
        assertTrue(PotionPolicy.burstsTooNear(6, 0.25, 0.75));
        assertFalse(PotionPolicy.burstsTooNear(6, 0.25, 1.3), "a harder throw gets there first");
        assertTrue(PotionPolicy.burstsTooNear(4, -0.25, 1.3), "backing away, but still too near");
    }

    @Test
    void aCarefulMobWaitsForThePotionToLand() {
        assertTrue(PotionPolicy.landsWithin(9, PotionPolicy.THROW_SPEED) >= 13 && PotionPolicy.landsWithin(9, PotionPolicy.THROW_SPEED) <= 15);
        assertTrue(PotionPolicy.landsWithin(4, PotionPolicy.THROW_SPEED) < PotionPolicy.landsWithin(9, PotionPolicy.THROW_SPEED));
    }

    /** Fly the potion as the game does, and say how far out it comes down to the target's height. */
    private static double landing(Vec3 toFoe, Vec3 step) {
        return landing(toFoe, step, false);
    }

    private static double landing(Vec3 toFoe, Vec3 step, boolean careful) {
        Vec3 velocity = PotionPolicy.throwVelocity(toFoe, step, Vec3.ZERO, careful, PotionPolicy.THROW_SPEED);
        Vec3 at = Vec3.ZERO;
        for (int tick = 0; tick < 100 && (at.y > toFoe.y || velocity.y > 0); tick++) {
            at = at.add(velocity);
            velocity = PotionPolicy.slowed(velocity);
        }
        return at.x;
    }

    @Test
    void healsMidFightByTier() {
        assertFalse(PotionPolicy.healsMidFight(tier(3), 1F, MAX, 20F, 5.0));

        assertTrue(PotionPolicy.healsMidFight(tier(4), 10F, MAX, 20F, 1.1));
        assertFalse(PotionPolicy.healsMidFight(tier(5), 10.5F, MAX, 20F, 1.1));
        assertFalse(PotionPolicy.healsMidFight(tier(5), 10F, MAX, 20F, 1.0), "not outmatched");

        assertTrue(PotionPolicy.healsMidFight(tier(6), 10F, MAX, 11F, 0.5));
        assertFalse(PotionPolicy.healsMidFight(tier(7), 12F, MAX, 13F, 2.0));
        assertTrue(PotionPolicy.healsMidFight(tier(8), 12F, MAX, 13F, 0.5));
        assertFalse(PotionPolicy.healsMidFight(tier(8), 12F, MAX, 12F, 2.0));
    }

    @Test
    void lowOnAirBelowHalf() {
        assertTrue(PotionPolicy.lowOnAir(149, 300));
        assertFalse(PotionPolicy.lowOnAir(150, 300));
    }
}
