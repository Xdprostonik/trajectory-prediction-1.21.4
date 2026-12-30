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
 * <p>The loop mirrors the vanilla projectile tick order:</p>
 * <ol>
 *   <li>apply gravity (or reduced gravity + bubble-column push in water),</li>
 *   <li>advance the position and raycast the swept segment against blocks,</li>
 *   <li>apply air drag or water drag (0.8) to the velocity.</li>
 * </ol>
 */
public final class PhysicsEngine {
	private PhysicsEngine() {
	}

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
	 *               position and ending at the impact point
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
	 * @param start           spawn position (the shooter's eye, pushed slightly forward)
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
			BlockPos blockPos = BlockPos.ofFloored(pos);
			FluidState fluid = world.getFluidState(blockPos);
			boolean inWater = fluid.isIn(FluidTags.WATER);

			if (inWater) {
				// Buoyancy: gravity is almost cancelled, projectiles sink very slowly.
				if (params.gravity() > 0.0) {
					velocity = velocity.add(0.0, -params.gravity() * 0.1, 0.0);
				}
				BlockState state = world.getBlockState(blockPos);
				if (state.isOf(Blocks.BUBBLE_COLUMN)) {
					boolean dragDown = state.get(BubbleColumnBlock.DRAG);
					velocity = velocity.add(0.0, dragDown ? -0.03 : 0.04, 0.0);
				}
			} else {
				velocity = velocity.add(0.0, -params.gravity(), 0.0);
			}

			Vec3d next = pos.add(velocity);

			// Fishing bobber cast: stop at the water surface instead of sinking through it.
			if (params.endOnFluidSurface() && !inWater && velocity.y < 0.0) {
				BlockPos nextPos = BlockPos.ofFloored(next);
				FluidState nextFluid = world.getFluidState(nextPos);
				if (nextFluid.isIn(FluidTags.WATER)) {
					double surfaceY = nextPos.getY() + nextFluid.getHeight(world, nextPos);
					double t = velocity.y == 0.0 ? 1.0 : (surfaceY - pos.y) / velocity.y;
					t = Math.max(0.0, Math.min(1.0, t));
					Vec3d surfacePoint = pos.add(velocity.multiply(t));
					points.add(surfacePoint);
					hit = new HitInfo(HitKind.FLUID_SURFACE, surfacePoint, new Vec3d(0.0, 1.0, 0.0), nextPos, tick);
					break;
				}
			}

			// Block collision: vanilla raycast against block collision shapes.
			// Standard depth behaviour is handled at render time; here we only
			// compute where the flight would end.
			HitResult raycast = world.raycast(new RaycastContext(pos, next,
					RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, shooter));
			if (raycast != null && raycast.getType() == HitResult.Type.BLOCK) {
				BlockHitResult blockHit = (BlockHitResult) raycast;
				Direction side = blockHit.getSide();
				Vec3d normal = new Vec3d(side.getVector().getX(), side.getVector().getY(), side.getVector().getZ());
				Vec3d hitPos = blockHit.getPos();
				points.add(hitPos);
				hit = new HitInfo(HitKind.BLOCK, hitPos, normal, blockHit.getBlockPos(), tick);
				break;
			}

			pos = next;
			points.add(pos);

			// Drag after the move (vanilla order).
			boolean nowInWater = world.getFluidState(BlockPos.ofFloored(pos)).isIn(FluidTags.WATER);
			velocity = velocity.multiply(nowInWater ? params.fluidDrag() : params.drag());

			if (velocity.lengthSquared() < 1.0E-9 && params.gravity() == 0.0) {
				break;
			}
		}

		if (hit == null) {
			hit = new HitInfo(HitKind.MAX_TICKS, pos, new Vec3d(0.0, 1.0, 0.0), null, maxTicks);
		}
		return new SimulationResult(points, hit);
	}
}
