package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.CombatConsumablePolicy;
import games.brennan.playermob.entity.CombatConsumablePolicy.Space;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.HeldConsumable;
import games.brennan.playermob.entity.MeleeSpacing;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Use something from the backpack in, or just before, a fight: hesitate for the mob's reaction time, back
 * off if it is clever enough to, hold the item for as long as it takes, apply it, put the hand back as it
 * was, and rejoin the fight. When to do so is {@link CombatConsumablePolicy}, by reaction speed.
 *
 * <p>A subclass says what the item is. It must supply {@link #chooseSlot} (which backpack slot, if any,
 * against a foe of this strength), {@link #useTicks} and {@link #applyEffect}, and may change
 * {@link #enabled}, {@link #hand}, {@link #reactionChannel}, {@link #makesSpace}, {@link #opensWith},
 * {@link #neededMidFight}, and the {@link #onUseStart}, {@link #onUseTick} and {@link #onUsed} moments
 * (sound, particles, follow-up). {@link GoldenAppleGoal} is the smallest example.</p>
 *
 * <p>Register at priority 1: a running attack goal (2) only gives way to a strictly higher priority. Up to
 * the use itself the goal lets go when the fight does, and nothing is spent; from then on neither a hit
 * nor losing the target stops it.</p>
 */
public abstract class CombatConsumableGoal extends Goal implements DescribableGoal {

    /** With no target seen for this long (10 s) the fight is over, and the same foe is sized up afresh. */
    private static final int FIGHT_OVER_TICKS = 200;
    private static final float LOOK_SPEED = 30.0F;

    private enum Phase { IDLE, PAUSE, MAKE_SPACE, USE }

    protected final PlayerMobEntity mob;
    private final SpaceMaker spaceMaker;

    /** Foes already sized up in this fight; each is only sized up once. */
    private final Set<UUID> sizedUp = new HashSet<>();
    private int lastTargetTick;

    private Phase phase = Phase.IDLE;
    private LivingEntity foe;
    private double foeStrength;
    private int phaseTicks;

    protected CombatConsumableGoal(PlayerMobEntity mob) {
        this.mob = mob;
        this.spaceMaker = new SpaceMaker(mob);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    // ---- What a subclass supplies ------------------------------------------

    /**
     * Backpack slot of the item to use now, or -1 for none (nothing carried, or it would be wasted).
     *
     * @param foeStrength the foe's strength against the mob's, above 1 when the foe is stronger
     */
    protected abstract int chooseSlot(double foeStrength);

    /** How long the item is held before it takes effect. */
    protected abstract int useTicks();

    /** The item takes effect; it is still in hand. */
    protected abstract void applyEffect(ItemStack item);

    protected boolean enabled() {
        return true;
    }

    protected EquipmentSlot hand() {
        return EquipmentSlot.OFFHAND;
    }

    protected ReactionChannel reactionChannel() {
        return ReactionChannel.ITEMS;
    }

    protected boolean makesSpace(Tier tier) {
        return CombatConsumablePolicy.makesSpace(tier);
    }

    /** Whether to use one as the fight with a foe of this strength opens. */
    protected boolean opensWith(Tier tier, double foeStrength) {
        return CombatConsumablePolicy.preparesFor(tier, foeStrength);
    }

    /** Whether to stop mid-fight and use one. */
    protected boolean neededMidFight(Tier tier, LivingEntity foe) {
        return CombatConsumablePolicy.topsUpMidFight(tier, mob.getHealth(), mob.getMaxHealth(), foe.getHealth());
    }

    /** The item has just been raised. */
    protected void onUseStart(ItemStack item) {
    }

    /** Every tick of the use; {@code tick} counts from 1. */
    protected void onUseTick(ItemStack item, int tick) {
    }

    /** The item is used up and the hand is restored. */
    protected void onUsed(ItemStack used) {
    }

    // ---- The shared flow ---------------------------------------------------

    @Override
    public String subObjective() {
        return switch (phase) {
            case PAUSE -> "hesitating";
            case MAKE_SPACE -> "backing off";
            case IDLE, USE -> null;
        };
    }

    @Override
    public boolean canUse() {
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || !enabled()) return false;
        if (mob.tickCount - lastTargetTick > FIGHT_OVER_TICKS) sizedUp.clear();
        lastTargetTick = mob.tickCount;
        Tier tier = tier();
        if (tier == Tier.NEVER || isPrey(target) || held().isActive()) return false;

        double strength = mob.foeStrength(target);
        boolean opening = CombatConsumablePolicy.sizesUpNow(tier,
                CombatConsumablePolicy.inMeleeRange(MeleeSpacing.reach(mob, target)))
            && sizedUp.add(target.getUUID())
            && opensWith(tier, strength);
        if (!opening && !neededMidFight(tier, target)) return false;
        if (chooseSlot(strength) < 0) return false;
        foe = target;
        foeStrength = strength;
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return switch (phase) {
            case IDLE -> false;
            case PAUSE, MAKE_SPACE -> {
                LivingEntity target = mob.getTarget();
                yield target != null && target.isAlive();
            }
            case USE -> mob.isAlive();
        };
    }

    /** Once the item is raised it gets used, whatever else comes up. */
    @Override
    public boolean isInterruptable() {
        return phase != Phase.USE;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        mob.getNavigation().stop();
        phase = Phase.PAUSE;
        phaseTicks = 0;
    }

    @Override
    public void tick() {
        // Before the use, a foe that takes over the fight is the one to watch and back away from.
        if (phase != Phase.USE && mob.getTarget() != null) foe = mob.getTarget();
        if (foe.isAlive()) mob.getLookControl().setLookAt(foe, LOOK_SPEED, LOOK_SPEED);
        switch (phase) {
            case PAUSE -> tickPause();
            case MAKE_SPACE -> tickMakeSpace();
            case USE -> tickUse();
            case IDLE -> { }
        }
    }

    private void tickPause() {
        if (phaseTicks++ < CombatConsumablePolicy.pauseTicks(mob.reactionSpeed(reactionChannel()))) return;
        if (makesSpace(tier())) {
            phase = Phase.MAKE_SPACE;
            spaceMaker.begin(foe);
            tickMakeSpace();
        } else {
            beginUse();
        }
    }

    private void tickMakeSpace() {
        if (spaceMaker.tick(foe) == Space.KEEP_GOING) return;
        spaceMaker.end();
        beginUse();
    }

    private void beginUse() {
        phaseTicks = 0;
        if (!held().begin(mob, chooseSlot(foeStrength), hand())) {
            phase = Phase.IDLE; // the item went, or something else already gave its effects
            return;
        }
        phase = Phase.USE;
        onUseStart(held().item());
    }

    private void tickUse() {
        if (!held().stillHeld(mob)) {
            phase = Phase.IDLE;
            return;
        }
        ItemStack item = held().item();
        onUseTick(item, ++phaseTicks);
        if (phaseTicks < useTicks()) return;
        applyEffect(item);
        ItemStack used = held().finish(mob);
        phase = Phase.IDLE;
        if (!used.isEmpty()) onUsed(used);
    }

    @Override
    public void stop() {
        if (phase == Phase.MAKE_SPACE) spaceMaker.end();
        if (phase == Phase.USE || phase == Phase.IDLE) held().settle(mob); // no-op once finished
        phase = Phase.IDLE;
        foe = null;
    }

    private Tier tier() {
        return CombatConsumablePolicy.tierFor(mob.reactionSpeed(reactionChannel()));
    }

    private HeldConsumable held() {
        return mob.heldConsumable();
    }

    /** An animal hunted for food, that isn't fighting back: no foe to prepare for. */
    private boolean isPrey(LivingEntity target) {
        return target instanceof Animal && ((Mob) target).getTarget() != mob;
    }
}
