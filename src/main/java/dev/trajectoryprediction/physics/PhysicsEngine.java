package dev.trajectoryprediction.physics;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BubbleColumnBlock;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Tick-by-tick ballistic simulation used both for the in-hand preview and for
 * entities already flying in the world.
 *
 * <p>The loop mirrors the vanilla projectile tick order as closely as a
 * client-side re-simulation can:</p>
 * <ol>
 *   <li>apply gravity (or reduced gravity + buoyancy push inside water and
 *       bubble columns) to the velocity,</li>
 *   <li>advance the position by the velocity and test the swept segment
 *       against blocks (real collision raycast) and living-entity hitboxes
 *       (segment vs. expanded AABB, earliest intersection wins),</li>
 *   <li>apply air drag (0.99 / 0.95 / ...) or water drag (0.8) to the velocity.</li>
 * </ol>
 *
 * <p>Known simplifications (also listed in the README): shulker bullets home
 * on the server, so only their current straight-line flight is extrapolated;
 * arrows already stuck in a block are filtered out by the caller; entity
 * hitboxes are tested against their current pose only.</p>
 */
public final class PhysicsEngine {
	private PhysicsEngine() {
	}

	/** What the simulated flight ended on. */
	public enum HitKind {
		BLOCK,
		ENTITY,
		FLUID_SURFACE,
		MAX_TICKS
	}

	/**
	 * @param kind      what was hit
	 * @param pos       world-space impact point (last point of the trajectory)
	 * @param normal    surface normal at the impact (block face direction,
	 *                  {@code -velocity} for entity hits, up for fluid hits)
	 * @param blockPos  hit block position, or {@code null} for non-block hits
	 * @param entity    hit entity, or {@code null} for non-entity hits
	 * @param ticks     simulated flight time in ticks until the hit
	 */
	public record HitInfo(HitKind kind, Vec3d pos, Vec3d normal, BlockPos blockPos, Entity entity, int ticks) {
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
	 * The entity's current bounding box. {@code Entity.getBoundingBox()} does
	 * not exist in Yarn 1.21.4, so the box is rebuilt from the entity
	 * dimensions for its current pose (exactly what vanilla does internally).
	 */
	public static Box boundingBoxOf(Entity entity) {
		try {
			return entity.getDimensions(entity.getPose()).getBoxAt(entity.getPos());
		} catch (Exception e) {
			double half = entity.getWidth() * 0.5;
			return new Box(entity.getX() - half, entity.getY(), entity.getZ() - half,
					entity.getX() + half, entity.getY() + entity.getHeight(), entity.getZ() + half);
		}
	}

	/**
	 * Simulates a projectile starting at {@code start} with {@code initialVelocity}.
	 *
	 * @param world           client world used for block raycasts and fluid lookups
	 * @param start           spawn position (eye position for previews, entity position for flying entities)
	 * @param initialVelocity velocity in blocks per tick
	 * @param params          per-type ballistic constants
	 * @param maxTicks        simulation budget in ticks (20 ticks = 1 second)
	 * @param ignoreEntity    entity that must never be hit (the flying projectile itself) - may be {@code null}
	 * @param ownerEntity     the shooter; excluded from hit tests so a preview does not
	 *                        immediately "hit" the player holding the item - may be {@code null}
	 */
	public static SimulationResult simulate(ClientWorld world, Vec3d start, Vec3d initialVelocity,
			PhysicsParams params, int maxTicks, Entity ignoreEntity, Entity ownerEntity) {
		List<Vec3d> points = new ArrayList<>();
		points.add(start);

		// Pre-collect plausible entity targets once per simulation: living,
		// alive, not spectator, not already containing the spawn point (that
		// last rule prevents false point-blank hits for dropped items etc.).
		List<Entity> candidates = new ArrayList<>();
		for (Entity entity : world.getEntities()) {
			if (entity == null || entity == ignoreEntity || entity == ownerEntity) {
				continue;
			}
			if (!(entity instanceof LivingEntity)) {
				continue;
			}
			if (entity.isRemoved() || !entity.isAlive()) {
				continue;
			}
			if (entity instanceof PlayerEntity player && player.isSpectator()) {
				continue;
			}
			if (entity.getPos().squaredDistanceTo(start) > 128.0 * 128.0) {
				continue;
			}
			Box box = boundingBoxOf(entity).expand(params.hitRadius());
			if (box.contains(start)) {
				continue;
			}
			candidates.add(entity);
		}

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

			// Fishing bobber (and friends): stop at the water surface.
			if (params.endOnFluidSurface() && !inWater && velocity.y < 0.0) {
				BlockPos nextPos = BlockPos.ofFloored(next);
				FluidState nextFluid = world.getFluidState(nextPos);
				if (nextFluid.isIn(FluidTags.WATER)) {
					double surfaceY = nextPos.getY() + nextFluid.getHeight(world, nextPos);
					double t = velocity.y == 0.0 ? 1.0 : (surfaceY - pos.y) / velocity.y;
					t = Math.max(0.0, Math.min(1.0, t));
					Vec3d surfacePoint = pos.add(velocity.multiply(t));
					points.add(surfacePoint);
					hit = new HitInfo(HitKind.FLUID_SURFACE, surfacePoint, new Vec3d(0.0, 1.0, 0.0), nextPos, null, tick);
					break;
				}
			}

			double bestT = Double.MAX_VALUE;
			HitInfo bestHit = null;
			Vec3d bestPoint = null;

			// --- Block collision: vanilla raycast against block collision shapes ---
			HitResult raycast = world.raycast(new RaycastContext(pos, next,
					RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, ownerEntity));
			if (raycast != null && raycast.getType() == HitResult.Type.BLOCK) {
				BlockHitResult blockHit = (BlockHitResult) raycast;
				Vec3d hitPos = blockHit.getPos();
				double segmentLength = velocity.length();
				double t = segmentLength == 0.0 ? 1.0 : pos.distanceTo(hitPos) / segmentLength;
				Direction side = blockHit.getSide();
				Vec3d normal = new Vec3d(side.getVector().getX(), side.getVector().getY(), side.getVector().getZ());
				bestT = t;
				bestPoint = hitPos;
				bestHit = new HitInfo(HitKind.BLOCK, hitPos, normal, blockHit.getBlockPos(), null, tick);
			}

			// --- Entity collision: earliest segment vs. hitbox intersection ---
			for (Entity candidate : candidates) {
				Box box = boundingBoxOf(candidate).expand(params.hitRadius());
				double t = segmentBoxT(pos, next, box);
				if (t >= 0.0 && t < bestT) {
					bestT = t;
					bestPoint = pos.add(velocity.multiply(t));
					Vec3d normal = velocity.lengthSquared() == 0.0
							? new Vec3d(0.0, 1.0, 0.0)
							: velocity.normalize().multiply(-1.0);
					bestHit = new HitInfo(HitKind.ENTITY, bestPoint, normal, null, candidate, tick);
				}
			}

			if (bestHit != null) {
				points.add(bestPoint);
				hit = bestHit;
				break;
			}

			pos = next;
			points.add(pos);

			// --- Drag after the move (vanilla order) ---
			boolean nowInWater = world.getFluidState(BlockPos.ofFloored(pos)).isIn(FluidTags.WATER);
			velocity = velocity.multiply(nowInWater ? params.fluidDrag() : params.drag());

			if (velocity.lengthSquared() < 1.0E-9 && params.gravity() == 0.0) {
				break;
			}
		}

		if (hit == null) {
			hit = new HitInfo(HitKind.MAX_TICKS, pos, new Vec3d(0.0, 1.0, 0.0), null, null, maxTicks);
		}
		return new SimulationResult(points, hit);
	}

	/**
	 * Slab-method segment/AABB intersection.
	 *
	 * @return the earliest parametric {@code t} in {@code [0,1]} along
	 * {@code a -> b} inside the box, or {@code -1} when the segment misses
	 */
	static double segmentBoxT(Vec3d a, Vec3d b, Box box) {
		double tMin = 0.0;
		double tMax = 1.0;
		double[] start = {a.x, a.y, a.z};
		double[] delta = {b.x - a.x, b.y - a.y, b.z - a.z};
		double[] min = {box.minX, box.minY, box.minZ};
		double[] max = {box.maxX, box.maxY, box.maxZ};

		for (int axis = 0; axis < 3; axis++) {
			if (Math.abs(delta[axis]) < 1.0E-9) {
				if (start[axis] < min[axis] || start[axis] > max[axis]) {
					return -1.0;
				}
			} else {
				double t1 = (min[axis] - start[axis]) / delta[axis];
				double t2 = (max[axis] - start[axis]) / delta[axis];
				if (t1 > t2) {
					double tmp = t1;
					t1 = t2;
					t2 = tmp;
				}
				tMin = Math.max(tMin, t1);
				tMax = Math.min(tMax, t2);
				if (tMin > tMax) {
					return -1.0;
				}
			}
		}
		return tMin;
	}
}
