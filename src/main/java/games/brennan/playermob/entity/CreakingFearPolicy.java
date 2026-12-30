package games.brennan.playermob.entity;

/**
 * A PlayerMob's fear of a Creaking — pure decisions, no world, so they unit-test.
 *
 * <p>A Creaking that is awake and after someone can't be hurt and only stops while it is watched. So
 * every PlayerMob is scared of one ({@link #fears}), whatever its Fight/Flight, and keeps its eyes on
 * it while it gets away or gets past: it turns its whole body to face the Creaking and walks backwards
 * or sideways ({@link #forward}, {@link #strafe}). The mobs that go for the heart instead
 * ({@code CreakingHuntGoal}) are the exception, and are decided there.</p>
 */
public final class CreakingFearPolicy {

    /** How far (blocks) an awake Creaking scares a PlayerMob from. */
    public static final double FEAR_RANGE = CreakingHuntPolicy.ENGAGE_RANGE;
    /** How long (ticks) a hit from a Creaking keeps a PlayerMob scared of it (10 s). */
    public static final int HIT_MEMORY_TICKS = 200;

    private CreakingFearPolicy() {
    }

    /**
     * Whether a PlayerMob is scared of a Creaking right now.
     *
     * @param huntingSomeone the Creaking is awake and has a living target near the mob
     * @param ticksSinceHit  ticks since this Creaking last hit the mob ({@code Integer.MAX_VALUE} if never)
     * @param distance       blocks between them
     */
    public static boolean fears(boolean huntingSomeone, int ticksSinceHit, double distance) {
        if (distance > FEAR_RANGE) return false;
        return huntingSomeone || (ticksSinceHit >= 0 && ticksSinceHit <= HIT_MEMORY_TICKS);
    }

    /**
     * Forward input for a mob facing {@code faceYaw} that wants to travel toward {@code moveYaw}
     * (degrees, Minecraft yaw): 1 straight ahead, -1 straight back, 0 square to the side.
     */
    public static float forward(float moveYaw, float faceYaw) {
        return (float) Math.cos(Math.toRadians(moveYaw - faceYaw));
    }

    /** Sideways input for the same step (Minecraft's sign: positive is to the mob's left). */
    public static float strafe(float moveYaw, float faceYaw) {
        return (float) -Math.sin(Math.toRadians(moveYaw - faceYaw));
    }

    /** The Minecraft yaw (degrees) of a horizontal step {@code (dx, dz)}. */
    public static float yawOf(double dx, double dz) {
        return (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
    }
}
