package games.brennan.playermob.entity.goal;

import games.brennan.playermob.entity.CombatConsumablePolicy;
import games.brennan.playermob.entity.CombatConsumablePolicy.Moment;
import games.brennan.playermob.entity.CombatConsumablePolicy.Space;
import games.brennan.playermob.entity.CombatConsumablePolicy.Tier;
import games.brennan.playermob.entity.FightConsumables;
import games.brennan.playermob.entity.HeldConsumable;
import games.brennan.playermob.entity.MeleeSpacing;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.entity.ReactionChannel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
 * <p>A subclass says what the item is. It must supply {@link #chooseSlot} (which backpack slot, if any, for
 * this {@link Moment}), {@link #useTicks} and {@link #applyEffect}, and may change {@link #enabled},
 * {@link #hand}, {@link #reactionChannel}, {@link #makesSpace}, {@link #opensWith},
 * {@link #neededMidFight}, {@link #situationArises}, {@link #strengthensSelf}, {@link #waitsForOpening},
 * {@link #clearToUse}, and the {@link #onUseStart}, {@link #onUseTick} and {@link #onUsed} moments
 * (sound, particles, follow-up). {@link GoldenAppleGoal} is the smallest example.</p>
 *
 * <p>Register at priority 1: a running attack goal (2) only gives way to a strictly higher priority. Two of
 * these goals never interrupt each other, so the one registered first gets the first say; what it used is
 * shared through {@link FightConsumables}, so the next one doesn't answer the same need. Up to the use
 * itself the goal lets go when the fight does, and nothing is spent; from then on neither a hit nor losing
 * the target stops it.</p>
 */
public abstract class CombatConsumableGoal extends Goal implements DescribableGoal {

    /** After calling off a use at the last moment, fight on for this long (10 s) before trying again. */
    private static final int CALLED_OFF_TICKS = 200;
    private static final float LOOK_SPEED = 30.0F;

    private enum Phase { IDLE, PAUSE, MAKE_SPACE, USE, STAND_CLEAR }

    protected final PlayerMobEntity mob;
    private final SpaceMaker spaceMaker;

    /** Foes already sized up in this fight; each is only sized up once. */
    private final Set<UUID> sizedUp = new HashSet<>();
    /** Foes worth opening with the item, still waiting for a chance to; see {@link #waitsForOpening}. */
    private final Set<UUID> waitingFor = new HashSet<>();
    private int fight;
    private int notBefore;

    private Phase phase = Phase.IDLE;
    private Moment moment = Moment.OPENING;
    /** The foe being fought, or null when there is none (only in a {@link Moment#SITUATION}). */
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
     * Backpack slot of the item to use now, or -1 for none (nothing carried, or it would be wasted). Asked
     * again just before the item is raised.
     *
     * @param foe         the foe, or null when there is none (only in a {@link Moment#SITUATION})
     * @param foeStrength the foe's strength against the mob's, above 1 when the foe is stronger
     */
    protected abstract int chooseSlot(Moment moment, Tier tier, LivingEntity foe, double foeStrength);

    /** How long {@code item} is held before it takes effect. */
    protected abstract int useTicks(ItemStack item);

    /** The item takes effect; it is still in hand. {@code foe} may be null, or dead by now. */
    protected abstract void applyEffect(ItemStack item, LivingEntity foe);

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

    /** Whether something other than a foe's strength calls for one now. {@code foe} is null when there is none. */
    protected boolean situationArises(Tier tier, LivingEntity foe) {
        return false;
    }

    /** Whether opening with one makes the mob itself stronger, so that one such item per foe is enough. */
    protected boolean strengthensSelf() {
        return true;
    }

    /** Whether an opening with no usable item yet (a foe out of range) is kept for later in the fight. */
    protected boolean waitsForOpening() {
        return false;
    }

    /** The last word before the item in backpack {@code slot} is raised, once any space has been made. */
    protected boolean clearToUse(int slot, Tier tier, LivingEntity foe) {
        return true;
    }

    /** Whether the raised item is still worth using as it is about to take effect; if not, it goes back. */
    protected boolean stillGood(ItemStack item, LivingEntity foe) {
        return true;
    }

    /** The item has just been raised. */
    protected void onUseStart(ItemStack item) {
    }

    /** Every tick of the use; {@code tick} counts from 1. */
    protected void onUseTick(ItemStack item, int tick) {
    }

    /** How long to stay put after the use before rejoining the fight. Asked once the item has taken effect. */
    protected int standClearTicks() {
        return 0;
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
            case STAND_CLEAR -> "standing clear";
            case IDLE, USE -> null;
        };
    }

    @Override
    public boolean canUse() {
        if (!enabled()) return false;
        LivingEntity target = mob.getTarget();
        if (target != null && !target.isAlive()) target = null;
        if (target != null) trackFight();
        Tier tier = tier();
        if (tier == Tier.NEVER || held().isActive() || mob.tickCount < notBefore) return false;

        double strength = target == null ? 0 : mob.foeStrength(target);
        Moment wanted = null;
        if (target != null && !isPrey(target)) {
            boolean usedJustNow = used().usedJustNow(mob.tickCount);
            // Two in a row would leave the mob taking hits for too long, so an attack waits its turn.
            if (opens(tier, target, strength) && (strengthensSelf() || !usedJustNow) && chooseSlot(Moment.OPENING, tier, target, strength) >= 0) {
                wanted = Moment.OPENING;
            } else if (!usedJustNow && neededMidFight(tier, target)
                    && !CombatConsumablePolicy.finishesOff(tier, target.getHealth(), mob.getAttributeValue(Attributes.ATTACK_DAMAGE))
                    && chooseSlot(Moment.LOSING, tier, target, strength) >= 0) {
                wanted = Moment.LOSING;
            }
        }
        if (wanted == null && situationArises(tier, target)
                && chooseSlot(Moment.SITUATION, tier, target, strength) >= 0) {
            wanted = Moment.SITUATION;
        }
        if (wanted == null) return false;
        moment = wanted;
        foe = target;
        foeStrength = strength;
        return true;
    }

    private void trackFight() {
        int current = used().inFight(mob.tickCount);
        if (current == fight) return;
        fight = current;
        sizedUp.clear();
        waitingFor.clear();
    }

    private boolean opens(Tier tier, LivingEntity target, double strength) {
        UUID id = target.getUUID();
        if (strengthensSelf() && used().isPreparedFor(id)) return false;
        boolean now = CombatConsumablePolicy.sizesUpNow(tier,
                CombatConsumablePolicy.inMeleeRange(MeleeSpacing.reach(mob, target)))
            && sizedUp.add(id)
            && opensWith(tier, strength);
        if (now && waitsForOpening()) waitingFor.add(id);
        return now || waitingFor.contains(id);
    }

    @Override
    public boolean canContinueToUse() {
        return switch (phase) {
            case IDLE -> false;
            case PAUSE, MAKE_SPACE -> {
                LivingEntity target = mob.getTarget();
                boolean fighting = target != null && target.isAlive();
                yield moment == Moment.SITUATION
                    ? mob.isAlive() && situationArises(tier(), fighting ? target : null)
                    : fighting;
            }
            case USE -> mob.isAlive();
            case STAND_CLEAR -> mob.isAlive() && phaseTicks > 0;
        };
    }

    /** Once the item is raised nothing else that comes up stops it. */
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
        if (foe != null && foe.isAlive()) mob.getLookControl().setLookAt(foe, LOOK_SPEED, LOOK_SPEED);
        switch (phase) {
            case PAUSE -> tickPause();
            case MAKE_SPACE -> tickMakeSpace();
            case USE -> tickUse();
            case STAND_CLEAR -> phaseTicks--;
            case IDLE -> { }
        }
    }

    private void tickPause() {
        if (phaseTicks++ < CombatConsumablePolicy.pauseTicks(mob.reactionSpeed(reactionChannel()))) return;
        // On fire or drowning there is no time to back off first.
        if (moment != Moment.SITUATION && makesSpace(tier())) {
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
        Tier tier = tier();
        int slot = chooseSlot(moment, tier, foe, foeStrength);
        if (slot < 0 || !clearToUse(slot, tier, foe) || !held().begin(mob, slot, hand())) {
            // The item went, something else already gave its effects, or now is no good after all.
            callOff();
            return;
        }
        phase = Phase.USE;
        onUseStart(held().item());
    }

    /** Fight on, and try again later. An item already raised goes back to the backpack in {@link #stop}. */
    private void callOff() {
        notBefore = mob.tickCount + CALLED_OFF_TICKS;
        phase = Phase.IDLE;
    }

    private void tickUse() {
        if (!held().stillHeld(mob)) {
            phase = Phase.IDLE;
            return;
        }
        ItemStack item = held().item();
        onUseTick(item, ++phaseTicks);
        if (phaseTicks < useTicks(item)) return;
        if (!stillGood(item, foe)) {
            callOff();
            return;
        }
        applyEffect(item, foe);
        ItemStack done = held().finish(mob);
        phaseTicks = standClearTicks();
        phase = phaseTicks > 0 ? Phase.STAND_CLEAR : Phase.IDLE;
        recordUse();
        if (!done.isEmpty()) onUsed(done);
    }

    private void recordUse() {
        if (moment == Moment.SITUATION) return;
        used().used(mob.tickCount);
        if (moment != Moment.OPENING) return;
        waitingFor.remove(foe.getUUID());
        if (strengthensSelf()) used().preparedFor(foe.getUUID());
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

    private FightConsumables used() {
        return mob.fightConsumables();
    }

    /** An animal hunted for food, that isn't fighting back: no foe to prepare for. */
    private boolean isPrey(LivingEntity target) {
        return target instanceof Animal && ((Mob) target).getTarget() != mob;
    }
}
