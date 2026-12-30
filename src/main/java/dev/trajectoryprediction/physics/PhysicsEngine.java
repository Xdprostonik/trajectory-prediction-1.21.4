package dev.trajectoryprediction.physics;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BubbleColumnBlock;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Tick-by-tick ballistic simulation for the local player's own in-hand
 * throw/shot preview. There is deliberately <b>no</b> entity scanning in
 * here: the flight is tested only against block collision shapes (and the
 * water surface for the fishing bobber), which is all a legitimate throw
 * preview needs.
 *
 * <p>The loop mirrors the vanilla {@code ThrownEntity.tick()} order in
 * 1.21.4 exactly - this ordering is what keeps the predicted landing point
 * on the real impact point at medium/long range:</p>
 * <ol>
 *   <li>raycast the swept segment {@code pos -> pos + vel} against blocks,</li>
 *   <li>advance the position: {@code pos = pos + vel},</li>
 *   <li>apply drag: {@code vel *= drag} (0.99 in air, 0.8 in water),</li>
 *   <li>only then subtract gravity: {@code vel.y -= gravity}.</li>
 * </ol>
 *
 * <p>Applying gravity <em>before</em> the move instead would steal an extra
 * {@code gravity} from every tick's displacement and bend the preview below
 * the real flight (the pearl would appear to land short while the real
 * projectile flies on into the wall behind the target).</p>
 */
public final class PhysicsEngine {
	private PhysicsEngine() {
	}

	/** How many initial points get the purely cosmetic sideways start blend. */
	private static final int VISUAL_BLEND_TICKS = 4;
	/** Sideways offset of the first drawn point, in blocks (shoulder/hand side). */
	private static final double VISUAL_START_OFFSET = 0.16;

	/** What the simulated flight ended on. */
	public enum HitKind {
		BLOCK,
		FLUID_SURFACE,
		MAX_TICKS
	}

	/**
	 * @param kind     what was hit
	 * @param pos      world-space impact point (last point of the trajectory)
	 * @param normal   surface normal at the impact (block face direction, up for fluid hits)
	 * @param blockPos hit block position, or {@code null} for non-block hits
	 * @param ticks    simulated flight time in ticks until the hit
	 */
	public record HitInfo(HitKind kind, Vec3d pos, Vec3d normal, BlockPos blockPos, int ticks) {
	}

	/**
	 * @param points world-space trajectory points, starting at the spawn
	 *               position and ending at the impact point. The first few
	 *               points may be blended slightly sideways for visuals only;
	 *               the impact point itself is never moved.
	 * @param hit    how/where the flight ended
	 */
	public record SimulationResult(List<Vec3d> points, HitInfo hit) {
		public double flightSeconds() {
			return this.hit.ticks() / 20.0;
		}
	}

	/**
	 * Simulates a projectile starting at {@code start} with {@code initialVelocity}.
	 *
	 * @param world           client world used for block raycasts and fluid lookups
	 * @param start           spawn position (the shooter's eye, lowered by the
	 *                        vanilla {@code 0.10000000149011612} spawn offset)
	 * @param initialVelocity velocity in blocks per tick
	 * @param params          per-item ballistic constants
	 * @param maxTicks        simulation budget in ticks (20 ticks = 1 second)
	 * @param shooter         the throwing player, passed to the block raycast context
	 *                        so the preview never collides with the thrower themselves;
	 *                        may be {@code null}
	 */
	public static SimulationResult simulate(ClientWorld world, Vec3d start, Vec3d initialVelocity,
			PhysicsParams params, int maxTicks, Entity shooter) {
		List<Vec3d> points = new ArrayList<>();
		points.add(start);

		Vec3d pos = start;
		Vec3d velocity = initialVelocity;
		HitInfo hit = null;

		for (int tick = 1; tick <= maxTicks; tick++) {
			// (1) Collision first: raycast the segment this tick would travel,
			//     using the velocity carried over from the previous tick.
			Vec3d next = pos.add(velocity);
			HitResult raycast = world.raycast(new RaycastContext(pos, next,
					RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, shooter));
			BlockHitResult blockHit = null;
			if (raycast != null && raycast.getType() == HitResult.Type.BLOCK) {
				blockHit = (BlockHitResult) raycast;
			}

			// Fishing bobber cast: stop at the water surface instead of sinking
			// through it. The surface wins only if it is reached before any
			// block face on the same segment.
			Vec3d surfacePoint = null;
			BlockPos surfacePos = null;
			if (params.endOnFluidSurface() && velocity.y < 0.0
					&& !world.getFluidState(BlockPos.ofFloored(pos)).isIn(FluidTags.WATER)) {
				BlockPos nextPos = BlockPos.ofFloored(next);
				FluidState nextFluid = world.getFluidState(nextPos);
				if (nextFluid.isIn(FluidTags.WATER)) {
					double surfaceY = nextPos.getY() + nextFluid.getHeight(world, nextPos);
					double t = velocity.y == 0.0 ? 1.0 : (surfaceY - pos.y) / velocity.y;
					t = Math.max(0.0, Math.min(1.0, t));
					surfacePoint = pos.add(velocity.multiply(t));
					surfacePos = nextPos;
				}
			}
			if (surfacePoint != null
					&& (blockHit == null || surfacePoint.squaredDistanceTo(pos) <= blockHit.getPos().squaredDistanceTo(pos))) {
				points.add(surfacePoint);
				hit = new HitInfo(HitKind.FLUID_SURFACE, surfacePoint, new Vec3d(0.0, 1.0, 0.0), surfacePos, tick);
				break;
			}
			if (blockHit != null) {
				Direction side = blockHit.getSide();
				Vec3d normal = new Vec3d(side.getVector().getX(), side.getVector().getY(), side.getVector().getZ());
				Vec3d hitPos = blockHit.getPos();
				points.add(hitPos);
				hit = new HitInfo(HitKind.BLOCK, hitPos, normal, blockHit.getBlockPos(), tick);
				break;
			}

			// (2) Advance the position by the full (pre-drag/pre-gravity) velocity.
			pos = next;
			points.add(pos);

			// Fluid context for drag/gravity below is sampled at the new position.
			BlockPos landedPos = BlockPos.ofFloored(pos);
			boolean inWater = world.getFluidState(landedPos).isIn(FluidTags.WATER);

			// (3) Drag: 0.99 in air, 0.8 in water - applied after the move.
			velocity = velocity.multiply(inWater ? params.fluidDrag() : params.drag());

			// (4) Gravity last (buoyancy-cancelled while submerged, plus an
			//     optional bubble-column push), exactly like vanilla.
			if (inWater) {
				if (params.gravity() > 0.0) {
					velocity = velocity.add(0.0, -params.gravity() * 0.1, 0.0);
				}
				BlockState state = world.getBlockState(landedPos);
				if (state.isOf(Blocks.BUBBLE_COLUMN)) {
					boolean dragDown = state.get(BubbleColumnBlock.DRAG);
					velocity = velocity.add(0.0, dragDown ? -0.03 : 0.04, 0.0);
				}
			} else {
				velocity = velocity.add(0.0, -params.gravity(), 0.0);
			}

			if (velocity.lengthSquared() < 1.0E-9 && params.gravity() == 0.0) {
				break;
			}
		}

		if (hit == null) {
			hit = new HitInfo(HitKind.MAX_TICKS, pos, new Vec3d(0.0, 1.0, 0.0), null, maxTicks);
		}

		applyVisualStartBlend(points, initialVelocity);
		return new SimulationResult(points, hit);
	}

	/**
	 * Cosmetic only: shifts the first drawn points up to
	 * {@link #VISUAL_START_OFFSET} blocks to the thrower's right-hand side
	 * (where the item visually leaves the hand) and blends that offset out
	 * over the first {@link #VISUAL_BLEND_TICKS} ticks (0.16 → 0.12 → 0.08 →
	 * 0.04 → 0). The simulated path and the reported impact point are
	 * untouched, so the far landing point stays parallax-free.
	 */
	private static void applyVisualStartBlend(List<Vec3d> points, Vec3d initialVelocity) {
		if (points.size() < 2) {
			return;
		}
		Vec3d horizontal = new Vec3d(initialVelocity.x, 0.0, initialVelocity.z);
		if (horizontal.lengthSquared() < 1.0E-8) {
			return; // (Near-)vertical throw: no meaningful right vector, draw as-is.
		}
		// Screen-right for a viewer facing along the throw direction:
		// right = forward × up (e.g. facing south +Z gives west -X, the right hand side).
		Vec3d side = horizontal.normalize().crossProduct(new Vec3d(0.0, 1.0, 0.0));
		// Never move the final point: it is the impact point on the block face.
		int blendCount = Math.min(VISUAL_BLEND_TICKS, points.size() - 1);
		for (int i = 0; i < blendCount; i++) {
			double factor = (double) (VISUAL_BLEND_TICKS - i) / VISUAL_BLEND_TICKS;
			points.set(i, points.get(i).add(side.multiply(VISUAL_START_OFFSET * factor)));
		}
	}
}
