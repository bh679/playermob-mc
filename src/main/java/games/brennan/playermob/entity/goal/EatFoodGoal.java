package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.HeldConsumable;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;

import java.util.EnumSet;

/**
 * Eat food from the mob's inventory when HP drops below
 * {@link #HUNGER_THRESHOLD}. Holds the food in offhand for the eating
 * duration so the player-shaped renderer shows it raised to the mob's face,
 * then heals the mob by the food's nutrition value and applies any food
 * effects (Regeneration on golden apple, etc.).
 *
 * <p><b>Slot priority:</b> combat (priority 2) preempts eating; eating
 * (priority 3, registered before the raid goals) preempts raiding. If a hostile
 * appears mid-bite the mob drops the food back into its inventory, restores
 * the previous offhand item, and engages. Golden apples eaten on purpose in a fight are
 * {@link GoldenAppleGoal}; the bite itself is shared ({@link FoodBite}).</p>
 *
 * <p><b>No path / movement:</b> the mob eats standing still — only claims
 * the LOOK flag from the selector. It still drifts via the lower-priority
 * stroll goal during the brief eating window.</p>
 */
public final class EatFoodGoal extends Goal implements DescribableGoal {

    /**
     * Eat when HP drops below this fraction of max HP. Also the threshold below
     * which {@link PlayerMobEntity#hasImmediateFoodSource} treats banked food as
     * "should eat this now" — so the hunt goal stands down and lets the mob eat
     * instead of chasing another animal. Public so the entity can share it.
     */
    public static final float HUNGER_THRESHOLD = 0.75f;

    private final PlayerMobEntity mob;

    private int eatTicks = 0;
    private boolean eating = false;

    public EatFoodGoal(PlayerMobEntity mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.LOOK));
    }

    @Override
    public String objective() {
        return "Eating";
    }

    @Override
    public boolean canUse() {
        if (mob.getTarget() != null) return false;
        if (mob.getHealth() >= mob.getMaxHealth() * HUNGER_THRESHOLD) return false;
        return mob.findBestFoodSlot() >= 0;
    }

    @Override
    public boolean canContinueToUse() {
        // Combat preempts; otherwise keep going until finishEating sets eating=false.
        return eating && mob.getTarget() == null;
    }

    @Override
    public void start() {
        eatTicks = 0;
        // begin() is false on a race: the food went between canUse and start.
        eating = mob.heldConsumable().begin(mob, mob.findBestFoodSlot(), FoodBite.HAND);
        if (eating) FoodBite.playSound(mob, mob.heldConsumable().item());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        if (!eating) return;
        HeldConsumable held = mob.heldConsumable();
        if (!held.stillHeld(mob)) {
            // Something took the food out of its hand mid-bite; abort cleanly.
            stop();
            return;
        }
        ItemStack food = held.item();
        FoodBite.tickParticles(mob, food, ++eatTicks);
        if (eatTicks < FoodBite.EAT_TICKS) return;
        FoodBite.apply(mob, food);
        eating = false;
        FoodBite.ate(mob, held.finish(mob));
    }

    /** Interrupted mid-bite (combat preempt, etc.): the food goes back and the offhand is restored. */
    @Override
    public void stop() {
        if (eating) mob.heldConsumable().settle(mob);
        eating = false;
        eatTicks = 0;
    }
}
