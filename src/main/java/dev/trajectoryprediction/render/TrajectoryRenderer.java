package dev.trajectoryprediction.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.lang.reflect.Field;

import org.joml.Matrix4f;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import dev.trajectoryprediction.config.TrajectoryConfig;
import dev.trajectoryprediction.physics.HandPreview;
import dev.trajectoryprediction.physics.PhysicsEngine;
import dev.trajectoryprediction.physics.TrackedType;
import dev.trajectoryprediction.util.ColorUtil;

/**
 * Collects everything that should be drawn this frame (in-hand previews and
 * already-flying entities) and renders it in the {@code WorldRenderEvents.LAST}
 * pass:
 *
 * <ul>
 *   <li>trajectory polylines (thick lines, config width),</li>
 *   <li>a 1x1 block target on the impact face: filled disc + ring + crosshair,
 *       optionally rotating/pulsing, oriented flush with the hit plane,</li>
 *   <li>a hit-colored recolor of line + target and an outlined hitbox when the
 *       flight would hit a player/mob,</li>
 *   <li>a billboarded "1.2s" flight-time label next to the target.</li>
 * </ul>
 *
 * <p>All vertices are emitted camera-relative, as required by the world
 * renderer's matrix stack in {@code LAST}; the camera position is subtracted
 * manually. The "through walls" state is not a RenderSystem toggle (removed
 * in 1.21.4) - it selects between the two layer variants built by
 * {@link TrajectoryLayers}.</p>
 */
public final class TrajectoryRenderer {
	private TrajectoryRenderer() {
	}

	/** One fully simulated trajectory ready for drawing. */
	public record Prepared(List<Vec3d> points, PhysicsEngine.HitInfo hit, int baseColor, Box hitBox) {
		public boolean hasTarget() {
			return hit.kind() != PhysicsEngine.HitKind.MAX_TICKS;
		}
	}

	private static final int TARGET_SEGMENTS = 40;
	private static final int FULL_BRIGHT = 0x00F000F0;

	// ------------------------------------------------------------------
	// Collection
	// ------------------------------------------------------------------

	public static List<Prepared> collect(ClientWorld world, PlayerEntity localPlayer, TrajectoryConfig config) {
		List<Prepared> out = new ArrayList<>();
		if (world == null || localPlayer == null) {
			return out;
		}

		// --- In-hand previews ---
		if (config.handPreview) {
			if (config.showOwnTrajectories) {
				HandPreview.forPlayer(localPlayer).ifPresent(preview -> {
					if (config.isTypeEnabled(preview.type())) {
						out.add(simulatePreview(world, preview, config.ownColor, localPlayer, config));
					}
				});
			}
			if (config.showOtherTrajectories) {
				for (Entity entity : world.getEntities()) {
					if (!(entity instanceof PlayerEntity other) || other == localPlayer) {
						continue;
					}
					HandPreview.forPlayer(other).ifPresent(preview -> {
						if (config.isTypeEnabled(preview.type())) {
							out.add(simulatePreview(world, preview, config.otherColor, other, config));
						}
					});
				}
			}
		}

		// --- Entities already flying in the world ---
		if (config.flyingEntities) {
			for (Entity entity : world.getEntities()) {
				if (entity == null || entity == localPlayer || entity.isRemoved() || !entity.isAlive()) {
					continue;
				}
				Optional<TrackedType> type = TrackedType.fromEntity(entity);
				if (type.isEmpty() || !config.isTypeEnabled(type.get())) {
					continue;
				}
				// Anything resting on the ground is not "flying" (this also filters out
				// arrows stuck in a block, whose velocity is zero).
				if (entity.isOnGround()) {
					continue;
				}
				Vec3d velocity = entity.getVelocity();
				if (velocity.lengthSquared() < 1.0E-6) {
					continue;
				}

				boolean own = projectileOwner(entity, world) == localPlayer;
				if (own && !config.showOwnTrajectories) {
					continue;
				}
				if (!own && !config.showOtherTrajectories) {
					continue;
				}
				int color = own ? config.ownColor : config.otherColor;
				out.add(simulateFlying(world, entity, type.get(), color, localPlayer, config));
			}
		}

		return out;
	}

	// --- Projectile owner lookup ---
	// ProjectileEntity.isOwner(...) is protected and there is no public owner getter in
	// 1.21.4, so the owner is read from the private fields, trying both the Yarn name
	// (dev runtime) and the intermediary name (production). Falls back to null, which
	// the caller treats as "not owned by the local player".
	private static Field projectileOwnerField;
	private static Field projectileOwnerUuidField;
	private static boolean projectileFieldsSearched;

	private static Entity projectileOwner(Entity entity, ClientWorld world) {
		if (!(entity instanceof ProjectileEntity projectile)) {
			return null;
		}
		try {
			if (!projectileFieldsSearched) {
				projectileFieldsSearched = true;
				projectileOwnerField = findField(ProjectileEntity.class, "owner", "field_33399");
				projectileOwnerUuidField = findField(ProjectileEntity.class, "ownerUuid", "field_22478");
			}
			if (projectileOwnerField != null) {
				Object owner = projectileOwnerField.get(projectile);
				if (owner instanceof Entity ownerEntity) {
					return ownerEntity;
				}
			}
			if (projectileOwnerUuidField != null) {
				Object uuid = projectileOwnerUuidField.get(projectile);
				if (uuid instanceof UUID ownerUuid) {
					for (Entity candidate : world.getEntities()) {
						if (ownerUuid.equals(candidate.getUuid())) {
							return candidate;
						}
					}
				}
			}
		} catch (Exception ignored) {
			// Reflection unavailable - caller treats the projectile as not owned.
		}
		return null;
	}

	private static Field findField(Class<?> type, String... names) {
		for (String name : names) {
			try {
				Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				return field;
			} catch (NoSuchFieldException ignored) {
				// try the next name
			}
		}
		return null;
	}

	private static Prepared simulatePreview(ClientWorld world, HandPreview.Preview preview, int color, Entity owner,
			TrajectoryConfig config) {
		PhysicsEngine.SimulationResult result = PhysicsEngine.simulate(world, preview.start(), preview.velocity(),
				preview.type().params(), config.maxFlightTicks, owner, owner);
		return toPrepared(result, color);
	}

	private static Prepared simulateFlying(ClientWorld world, Entity entity, TrackedType type, int color,
			Entity localPlayer, TrajectoryConfig config) {
		Entity owner = projectileOwner(entity, world);
		PhysicsEngine.SimulationResult result = PhysicsEngine.simulate(world, entity.getPos(), entity.getVelocity(),
				type.params(), config.maxFlightTicks, entity, owner);
		return toPrepared(result, color);
	}

	private static Prepared toPrepared(PhysicsEngine.SimulationResult result, int color) {
		Box hitBox = null;
		if (result.hit().kind() == PhysicsEngine.HitKind.ENTITY && result.hit().entity() != null) {
			hitBox = PhysicsEngine.boundingBoxOf(result.hit().entity());
		}
		return new Prepared(result.points(), result.hit(), color, hitBox);
	}


	// ------------------------------------------------------------------
	// Rendering
	// ------------------------------------------------------------------

	public static void render(WorldRenderContext context, TrajectoryConfig config, boolean quickDisabled) {
		if (!config.enabled || quickDisabled) {
			return;
		}
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.player == null || context.world() == null || context.matrixStack() == null) {
			return;
		}

		List<Prepared> prepared = collect(context.world(), client.player, config);
		if (prepared.isEmpty()) {
			return;
		}

		MatrixStack matrices = context.matrixStack();
		Matrix4f matrix = matrices.peek().getPositionMatrix();
		Vec3d cameraPos = context.camera().getPos();
		boolean throughWalls = config.throughWalls;
		double timeSeconds = System.currentTimeMillis() / 1000.0;

		// --- Lines: trajectories, target rings, hitbox outlines ---
		Tessellator tessellator = Tessellator.getInstance();
		boolean anyLineWork = false;
		for (Prepared p : prepared) {
			if (p.points().size() >= 2 || (config.showTarget && p.hasTarget())
					|| (config.showHitboxHighlight && p.hitBox() != null)) {
				anyLineWork = true;
				break;
			}
		}
		if (anyLineWork) {
			BufferBuilder lines = tessellator.begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
			for (Prepared p : prepared) {
			int color = effectiveColor(p, config);
			drawPolyline(lines, matrix, p.points(), cameraPos, color);
			if (config.showTarget && p.hasTarget()) {
				drawTargetRing(lines, matrix, p, config, cameraPos, timeSeconds, color);
			}
			if (config.showHitboxHighlight && p.hitBox() != null) {
				drawBoxEdges(lines, matrix, p.hitBox(), cameraPos, config.hitColor);
			}
		}
			TrajectoryLayers.getLines(throughWalls, config.lineWidth).draw(lines.end());
		}

		// --- Filled target disc + crosshair bars ---
		if (config.showTarget) {
			boolean anyTarget = prepared.stream().anyMatch(Prepared::hasTarget);
			if (anyTarget) {
			BufferBuilder fan = tessellator.begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
			for (Prepared p : prepared) {
				if (p.hasTarget()) {
					drawTargetFan(fan, matrix, p, config, cameraPos, timeSeconds, effectiveColor(p, config));
				}
			}
			TrajectoryLayers.getTriangleFan(throughWalls).draw(fan.end());
			}

			if (anyTarget) {
			BufferBuilder quads = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
			for (Prepared p : prepared) {
				if (p.hasTarget()) {
					drawTargetCross(quads, matrix, p, config, cameraPos, timeSeconds, effectiveColor(p, config));
				}
			}
			TrajectoryLayers.getQuads(throughWalls).draw(quads.end());
			}
		}

		// --- Flight-time labels ---
		if (config.showTimer) {
			drawTimerLabels(context, client, prepared, config, cameraPos, throughWalls);
		}
	}

	private static int effectiveColor(Prepared prepared, TrajectoryConfig config) {
		return prepared.hit().kind() == PhysicsEngine.HitKind.ENTITY ? config.hitColor : prepared.baseColor();
	}

	private static void drawPolyline(BufferBuilder buffer, Matrix4f matrix, List<Vec3d> points, Vec3d cameraPos, int color) {
		for (int i = 1; i < points.size(); i++) {
			Vec3d a = points.get(i - 1).subtract(cameraPos);
			Vec3d b = points.get(i).subtract(cameraPos);
			Vec3d dir = b.subtract(a);
			float nx = (float) dir.x;
			float ny = (float) dir.y;
			float nz = (float) dir.z;
			float length = (float) dir.length();
			if (length > 1.0E-6F) {
				nx /= length;
				ny /= length;
				nz /= length;
			} else {
				ny = 1.0F;
			}
			buffer.vertex(matrix, (float) a.x, (float) a.y, (float) a.z).color(color).normal(nx, ny, nz);
			buffer.vertex(matrix, (float) b.x, (float) b.y, (float) b.z).color(color).normal(nx, ny, nz);
		}
	}

	// --- Target geometry -------------------------------------------------

	private record TargetFrame(Vec3d center, Vec3d u, Vec3d v, double radius, double crossAngle) {
	}

	private static TargetFrame targetFrame(Prepared prepared, TrajectoryConfig config, double timeSeconds) {
		Vec3d normal = prepared.hit().normal();
		// Lift the marker slightly off the surface to avoid z-fighting with the block face.
		Vec3d center = prepared.hit().pos().add(normal.multiply(0.02));
		Vec3d helper = Math.abs(normal.y) < 0.9 ? new Vec3d(0.0, 1.0, 0.0) : new Vec3d(1.0, 0.0, 0.0);
		Vec3d u = helper.crossProduct(normal).normalize();
		Vec3d v = normal.crossProduct(u).normalize();

		double radius = config.targetSize * 0.5;
		double crossAngle = 0.0;
		TrajectoryConfig.TargetAnimation animation = config.getTargetAnimation();
		if (animation == TrajectoryConfig.TargetAnimation.PULSE
				|| animation == TrajectoryConfig.TargetAnimation.ROTATE_PULSE) {
			radius *= 1.0 + 0.10 * Math.sin(timeSeconds * 5.0);
		}
		if (animation == TrajectoryConfig.TargetAnimation.ROTATE
				|| animation == TrajectoryConfig.TargetAnimation.ROTATE_PULSE) {
			crossAngle = timeSeconds * 1.4;
		}
		return new TargetFrame(center, u, v, radius, crossAngle);
	}

	private static Vec3d circlePoint(TargetFrame frame, double angle) {
		return frame.center()
				.add(frame.u().multiply(Math.cos(angle) * frame.radius()))
				.add(frame.v().multiply(Math.sin(angle) * frame.radius()));
	}

	private static void drawTargetRing(BufferBuilder buffer, Matrix4f matrix, Prepared prepared,
			TrajectoryConfig config, Vec3d cameraPos, double timeSeconds, int color) {
		TargetFrame frame = targetFrame(prepared, config, timeSeconds);
		for (int i = 0; i < TARGET_SEGMENTS; i++) {
			double a1 = (double) i / TARGET_SEGMENTS * Math.PI * 2.0;
			double a2 = (double) (i + 1) / TARGET_SEGMENTS * Math.PI * 2.0;
			Vec3d p1 = circlePoint(frame, a1).subtract(cameraPos);
			Vec3d p2 = circlePoint(frame, a2).subtract(cameraPos);
			Vec3d n = prepared.hit().normal();
			buffer.vertex(matrix, (float) p1.x, (float) p1.y, (float) p1.z)
					.color(color).normal((float) n.x, (float) n.y, (float) n.z);
			buffer.vertex(matrix, (float) p2.x, (float) p2.y, (float) p2.z)
					.color(color).normal((float) n.x, (float) n.y, (float) n.z);
		}
	}

	private static void drawTargetFan(BufferBuilder buffer, Matrix4f matrix, Prepared prepared,
			TrajectoryConfig config, Vec3d cameraPos, double timeSeconds, int color) {
		TargetFrame frame = targetFrame(prepared, config, timeSeconds);
		int fillColor = ColorUtil.withAlpha(color, Math.round(ColorUtil.alpha(color) * 0.30F));
		Vec3d center = frame.center().subtract(cameraPos);
		buffer.vertex(matrix, (float) center.x, (float) center.y, (float) center.z).color(fillColor);
		for (int i = 0; i <= TARGET_SEGMENTS; i++) {
			double angle = (double) i / TARGET_SEGMENTS * Math.PI * 2.0;
			Vec3d p = circlePoint(frame, angle).subtract(cameraPos);
			buffer.vertex(matrix, (float) p.x, (float) p.y, (float) p.z).color(fillColor);
		}
	}

	private static void drawTargetCross(BufferBuilder buffer, Matrix4f matrix, Prepared prepared,
			TrajectoryConfig config, Vec3d cameraPos, double timeSeconds, int color) {
		TargetFrame frame = targetFrame(prepared, config, timeSeconds);
		int crossColor = ColorUtil.withAlpha(color, Math.round(ColorUtil.alpha(color) * 0.90F));

		Vec3d normal = prepared.hit().normal();
		Vec3d d1 = frame.u().multiply(Math.cos(frame.crossAngle())).add(frame.v().multiply(Math.sin(frame.crossAngle())));
		Vec3d d2 = normal.crossProduct(d1).normalize();
		double halfLength = config.targetSize * 0.46;
		double halfWidth = 0.035;

		drawBar(buffer, matrix, frame.center(), d1, d2, halfLength, halfWidth, cameraPos, crossColor);
		drawBar(buffer, matrix, frame.center(), d2, d1, halfLength, halfWidth, cameraPos, crossColor);
	}

	private static void drawBar(BufferBuilder buffer, Matrix4f matrix, Vec3d center, Vec3d along, Vec3d across,
			double halfLength, double halfWidth, Vec3d cameraPos, int color) {
		Vec3d a = center.add(along.multiply(-halfLength)).add(across.multiply(-halfWidth)).subtract(cameraPos);
		Vec3d b = center.add(along.multiply(halfLength)).add(across.multiply(-halfWidth)).subtract(cameraPos);
		Vec3d c = center.add(along.multiply(halfLength)).add(across.multiply(halfWidth)).subtract(cameraPos);
		Vec3d d = center.add(along.multiply(-halfLength)).add(across.multiply(halfWidth)).subtract(cameraPos);
		buffer.vertex(matrix, (float) a.x, (float) a.y, (float) a.z).color(color);
		buffer.vertex(matrix, (float) b.x, (float) b.y, (float) b.z).color(color);
		buffer.vertex(matrix, (float) c.x, (float) c.y, (float) c.z).color(color);
		buffer.vertex(matrix, (float) d.x, (float) d.y, (float) d.z).color(color);
	}

	// --- Hitbox outline ----------------------------------------------------

	private static void drawBoxEdges(BufferBuilder buffer, Matrix4f matrix, Box box, Vec3d cameraPos, int color) {
		Vec3d[] corners = {
				new Vec3d(box.minX, box.minY, box.minZ),
				new Vec3d(box.maxX, box.minY, box.minZ),
				new Vec3d(box.maxX, box.minY, box.maxZ),
				new Vec3d(box.minX, box.minY, box.maxZ),
				new Vec3d(box.minX, box.maxY, box.minZ),
				new Vec3d(box.maxX, box.maxY, box.minZ),
				new Vec3d(box.maxX, box.maxY, box.maxZ),
				new Vec3d(box.minX, box.maxY, box.maxZ)
		};
		int[][] edges = {
				{0, 1}, {1, 2}, {2, 3}, {3, 0},
				{4, 5}, {5, 6}, {6, 7}, {7, 4},
				{0, 4}, {1, 5}, {2, 6}, {3, 7}
		};
		for (int[] edge : edges) {
			Vec3d a = corners[edge[0]].subtract(cameraPos);
			Vec3d b = corners[edge[1]].subtract(cameraPos);
			Vec3d dir = b.subtract(a);
			float length = (float) dir.length();
			float nx = (float) dir.x, ny = (float) dir.y, nz = (float) dir.z;
			if (length > 1.0E-6F) {
				nx /= length;
				ny /= length;
				nz /= length;
			}
			buffer.vertex(matrix, (float) a.x, (float) a.y, (float) a.z).color(color).normal(nx, ny, nz);
			buffer.vertex(matrix, (float) b.x, (float) b.y, (float) b.z).color(color).normal(nx, ny, nz);
		}
	}

	// --- Timer labels --------------------------------------------------------

	private static void drawTimerLabels(WorldRenderContext context, MinecraftClient client, List<Prepared> prepared,
			TrajectoryConfig config, Vec3d cameraPos, boolean throughWalls) {
		TextRenderer textRenderer = client.textRenderer;
		VertexConsumerProvider.Immediate consumers = client.getBufferBuilders().getEntityVertexConsumers();
		MatrixStack matrices = context.matrixStack();

		// Camera up vector, used to float the label above the target on screen.
		Vec3d forward = Vec3d.fromPolar(context.camera().getPitch(), context.camera().getYaw());
		Vec3d right = new Vec3d(0.0, 1.0, 0.0).crossProduct(forward);
		Vec3d up = right.lengthSquared() < 1.0E-6
				? new Vec3d(0.0, 1.0, 0.0)
				: forward.crossProduct(right.normalize()).normalize();

		for (Prepared p : prepared) {
			if (!p.hasTarget()) {
				continue;
			}
			String text = String.format(Locale.ROOT, "%.1fs", p.hit().ticks() / 20.0);
			double rise = config.targetSize * 0.5 + 0.30;
			Vec3d worldPos = p.hit().pos()
					.add(p.hit().normal().multiply(0.06))
					.add(up.multiply(rise))
					.subtract(cameraPos);

			matrices.push();
			matrices.translate(worldPos.x, worldPos.y, worldPos.z);
			// Same billboard pattern vanilla uses for entity nameplates.
			matrices.multiply(context.camera().getRotation());
			float scale = 0.028F;
			matrices.scale(-scale, -scale, scale);
			textRenderer.draw(text, -textRenderer.getWidth(text) / 2.0F, 0.0F, 0xFFFFFF,
					true, matrices.peek().getPositionMatrix(), consumers,
					throughWalls ? TextRenderer.TextLayerType.SEE_THROUGH : TextRenderer.TextLayerType.NORMAL,
					0, FULL_BRIGHT);
			matrices.pop();
		}
		consumers.draw();
	}
}
