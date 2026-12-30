package dev.trajectoryprediction.physics;

/**
 * Per-item ballistic constants used by {@link PhysicsEngine}.
 *
 * <p>Values mirror the vanilla 1.21.4 tick logic: gravity is subtracted from
 * the vertical velocity each tick (before the move, like
 * {@code ProjectileEntity} does), then the position is advanced and the
 * velocity is multiplied by {@code drag} (after the move).</p>
 *
 * @param gravity    gravity subtracted from {@code velocity.y} per tick, in blocks/tick^2
 * @param drag       air drag: multiplier applied to the velocity after every tick
 * @param fluidDrag  drag multiplier applied while inside water (vanilla uses ~0.8)
 * @param endOnFluidSurface stop the simulation at the water surface instead of
 *                   sinking through it (used for the fishing bobber cast, which floats)
 */
public record PhysicsParams(double gravity, double drag, double fluidDrag, boolean endOnFluidSurface) {
	/** Convenience factory for the common {@code fluidDrag = 0.8} case. */
	public static PhysicsParams of(double gravity, double drag) {
		return new PhysicsParams(gravity, drag, 0.8, false);
	}
}
