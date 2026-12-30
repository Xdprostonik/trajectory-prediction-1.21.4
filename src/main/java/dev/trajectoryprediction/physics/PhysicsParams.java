package dev.trajectoryprediction.physics;

/**
 * Per-entity-class ballistic constants used by {@link PhysicsEngine}.
 *
 * <p>Values mirror the vanilla 1.21.4 tick logic: gravity is subtracted from
 * the vertical velocity each tick (before the move, like
 * {@code ProjectileEntity} does), then the position is advanced and the
 * velocity is multiplied by {@code drag} (after the move). Types with
 * {@code gravity == 0} are the vanilla "no gravity" projectiles (fireballs,
 * skulls, wind charges, ...).
 *
 * @param gravity    gravity subtracted from {@code velocity.y} per tick, in blocks/tick^2
 * @param drag       air drag: multiplier applied to the velocity after every tick
 * @param fluidDrag  drag multiplier applied while inside water (vanilla uses ~0.8)
 * @param endOnFluidSurface stop the simulation at the water surface instead of
 *                   sinking through it (used for the fishing bobber, which floats)
 * @param hitRadius  extra margin (in blocks) added around entity hitboxes during
 *                   the segment-vs-box intersection test; vanilla tests the exact
 *                   projectile point, a tiny margin makes the preview feel right
 *                   at high speeds
 */
public record PhysicsParams(double gravity, double drag, double fluidDrag, boolean endOnFluidSurface, double hitRadius) {
	/** Convenience factory for the common {@code fluidDrag = 0.8} case. */
	public static PhysicsParams of(double gravity, double drag) {
		return new PhysicsParams(gravity, drag, 0.8, false, 0.1);
	}

	public static PhysicsParams of(double gravity, double drag, double hitRadius) {
		return new PhysicsParams(gravity, drag, 0.8, false, hitRadius);
	}
}
