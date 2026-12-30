package games.brennan.playermob.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;

/**
 * Vanilla movement with two fixes for a mob that strafes the way a player does, and one addition.
 *
 * <ul>
 *   <li><b>No forward flip.</b> When a strafe would step somewhere vanilla doesn't think is walkable,
 *       {@link MoveControl#tick} turns it into a full-speed walk <em>forward</em>, straight at whatever
 *       the mob is facing: a back-step from a fight becomes a charge through the target and out the
 *       far side (off a ledge, or off a train). A PlayerMob stops instead.</li>
 *   <li><b>No sideways drift.</b> Vanilla clears only forward input when it isn't strafing, so the
 *       sideways part of a strafe keeps sliding the mob (decaying slowly) after the strafe ends, past any
 *       floor check its goal made. A PlayerMob drops it as soon as it stops strafing.</li>
 *   <li><b>Eyes on.</b> While a goal keeps asking ({@link #keepFacing}), the mob walks wherever it was
 *       going with its body turned to face an entity: backwards or sideways as needed, the way a player
 *       backs off from something it must not look away from. Vanilla always turns a walking mob to face
 *       where it is going, and its head only turns 75 degrees from that.</li>
 * </ul>
 */
public final class PlayerMobMoveControl extends MoveControl {

    /** A facing request lasts this many ticks unless the goal repeats it. */
    private static final int FACING_TICKS = 2;
    /** Most the body turns toward the faced entity in a tick (degrees). */
    private static final float FACING_TURN = 45.0F;

    private Entity facing;
    private int facingUntil;

    public PlayerMobMoveControl(Mob mob) {
        super(mob);
    }

    /** Keep the body turned to {@code entity} while walking. Call every tick it should hold. */
    public void keepFacing(Entity entity) {
        this.facing = entity;
        this.facingUntil = this.mob.tickCount + FACING_TICKS;
    }

    /** The entity the mob is keeping its body turned to, or {@code null}. */
    public Entity facing() {
        if (facing != null && (mob.tickCount > facingUntil || !facing.isAlive())) facing = null;
        return facing;
    }

    @Override
    public void tick() {
        Entity faced = facing();
        if (faced != null && this.operation != Operation.STRAFE) {
            tickFacing(faced);
            return;
        }
        boolean strafing = this.operation == Operation.STRAFE;
        boolean wantedForward = strafing && this.strafeForwards > 0.0F;
        super.tick();
        if (!strafing) {
            this.mob.setXxa(0.0F);
        } else if (!wantedForward && this.strafeForwards == 1.0F && this.strafeRight == 0.0F) {
            // Vanilla found the strafe unwalkable and swapped in "walk forward": stand still instead.
            this.mob.setZza(0.0F);
            this.mob.setXxa(0.0F);
        }
    }

    /** Walk to the wanted position (if any) with the body turned to {@code faced}. */
    private void tickFacing(Entity faced) {
        float faceYaw = CreakingFearPolicy.yawOf(faced.getX() - mob.getX(), faced.getZ() - mob.getZ());
        mob.setYRot(rotlerp(mob.getYRot(), faceYaw, FACING_TURN));
        mob.setYBodyRot(mob.getYRot());
        // The head too, and last: anything that set another look target this tick loses to this.
        mob.getLookControl().setLookAt(faced, 30.0F, 30.0F);
        if (this.operation != Operation.MOVE_TO) {
            if (this.operation != Operation.JUMPING || mob.onGround()) this.operation = Operation.WAIT;
            mob.setZza(0.0F);
            mob.setXxa(0.0F);
            return;
        }
        this.operation = Operation.WAIT;   // navigation asks again next tick while it has somewhere to go
        double dx = this.wantedX - mob.getX();
        double dz = this.wantedZ - mob.getZ();
        double dy = this.wantedY - mob.getY();
        double horizontal = dx * dx + dz * dz;
        if (horizontal + dy * dy < 2.5E-7) {
            mob.setZza(0.0F);
            mob.setXxa(0.0F);
            return;
        }
        float speed = (float) (this.speedModifier * mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
        float moveYaw = CreakingFearPolicy.yawOf(dx, dz);
        mob.setSpeed(speed);
        mob.setZza(speed * CreakingFearPolicy.forward(moveYaw, mob.getYRot()));
        mob.setXxa(speed * CreakingFearPolicy.strafe(moveYaw, mob.getYRot()));
        // A step up it can't just walk: jump it, as vanilla's walk does.
        if (dy > mob.maxUpStep() && horizontal < Math.max(1.0F, mob.getBbWidth())) {
            mob.getJumpControl().jump();
        }
    }
}
