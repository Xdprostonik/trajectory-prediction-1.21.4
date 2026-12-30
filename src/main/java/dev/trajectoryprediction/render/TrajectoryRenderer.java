package dev.trajectoryprediction.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Vec3d;

import dev.trajectoryprediction.config.TrajectoryConfig;
import dev.trajectoryprediction.physics.HandPreview;
import dev.trajectoryprediction.physics.PhysicsEngine;
import dev.trajectoryprediction.util.ColorUtil;

/**
 * Renders the local player's own in-hand throw preview in the
 * {@code WorldRenderEvents.LAST} pass:
 *
 * <ul>
 *   <li>the predicted trajectory polyline,</li>
 *   <li>a 1x1 block target (filled disc + ring + crosshair, optionally
 *       rotating/pulsing) flush with the predicted impact face,</li>
 *   <li>an optional billboarded flight-time label ("1.2s") next to the target.</li>
 * </ul>
 *
 * <p>Deliberately <b>absent</b> (removed in the legitimate-only rework):
 * no through-walls rendering (standard depth test everywhere, labels use the
 * normal text layer), no tracking of other players' held items, no scanning
 * of entities flying in the world, and no highlighting of other entities.
 * The only input is the local player's own held item - see
 * {@link HandPreview}.</p>
 *
 * <p>All vertices are emitted camera-relative, as required by the world
 * renderer's matrix stack in {@code LAST}.</p>
 */
public final class TrajectoryRenderer {
	private TrajectoryRenderer() {
	}

	/** One fully simulated own-throw trajectory ready for drawing. */
	public record Prepared(List<Vec3d> points, PhysicsEngine.HitInfo hit) {
		public boolean hasTarget() {
			return hit.kind() != PhysicsEngine.HitKind.MAX_TICKS;
		}
	}

	private static final int TARGET_SEGMENTS = 40;
	private static final int FULL_BRIGHT = 0x00F000F0;

	// ------------------------------------------------------------------
	// Collection: only the local player's own held item
	// ------------------------------------------------------------------

	public static List<Prepared> collect(ClientWorld world, PlayerEntity localPlayer, TrajectoryConfig config) {
		List<Prepared> out = new ArrayList<>();
		if (world == null || localPlayer == null || !config.handPreview) {
			return out;
		}
		HandPreview.forPlayer(localPlayer).ifPresent(preview -> {
			if (!config.isTypeEnabled(preview.type())) {
				return;
			}
			PhysicsEngine.SimulationResult result = PhysicsEngine.simulate(world, preview.start(), preview.velocity(),
					preview.type().params(), config.maxFlightTicks, localPlayer);
			out.add(new Prepared(result.points(), result.hit()));
		});
		return out;
	}

	// ------------------------------------------------------------------
	// Rendering (standard depth test via TrajectoryLayers, always)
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
		double timeSeconds = System.currentTimeMillis() / 1000.0;
		int color = config.color;

		// --- Lines: trajectory + target ring ---
		boolean anyLineWork = false;
		for (Prepared p : prepared) {
			if (p.points().size() >= 2 || (config.showTarget && p.hasTarget())) {
				anyLineWork = true;
				break;
			}
		}
		if (anyLineWork) {
			Tessellator tessellator = Tessellator.getInstance();
			BufferBuilder lines = tessellator.begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES);
			for (Prepared p : prepared) {
				drawPolyline(lines, matrix, p.points(), cameraPos, color);
				if (config.showTarget && p.hasTarget()) {
					drawTargetRing(lines, matrix, p, config, cameraPos, timeSeconds, color);
				}
			}
			TrajectoryLayers.getLines(config.lineWidth).draw(lines.end());
		}

		// --- Filled target disc + crosshair bars ---
		if (config.showTarget) {
			boolean anyTarget = prepared.stream().anyMatch(Prepared::hasTarget);
			Tessellator tessellator = Tessellator.getInstance();
			if (anyTarget) {
				BufferBuilder fan = tessellator.begin(VertexFormat.DrawMode.TRIANGLE_FAN, VertexFormats.POSITION_COLOR);
				for (Prepared p : prepared) {
					if (p.hasTarget()) {
						drawTargetFan(fan, matrix, p, config, cameraPos, timeSeconds, color);
					}
				}
				TrajectoryLayers.getTriangleFan().draw(fan.end());
			}
			if (anyTarget) {
				BufferBuilder quads = tessellator.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
				for (Prepared p : prepared) {
					if (p.hasTarget()) {
						drawTargetCross(quads, matrix, p, config, cameraPos, timeSeconds, color);
					}
				}
				TrajectoryLayers.getQuads().draw(quads.end());
			}
		}

		// --- Flight-time labels (normal depth-tested text layer) ---
		if (config.showTimer) {
			drawTimerLabels(context, client, prepared, cameraPos);
		}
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

	// --- Timer labels --------------------------------------------------------

	private static void drawTimerLabels(WorldRenderContext context, MinecraftClient client, List<Prepared> prepared,
			Vec3d cameraPos) {
		TextRenderer textRenderer = client.textRenderer;
		VertexConsumerProvider.Immediate consumers = client.getBufferBuilders().getEntityVertexConsumers();
		MatrixStack matrices = context.matrixStack();

		for (Prepared p : prepared) {
			if (!p.hasTarget()) {
				continue;
			}
			PhysicsEngine.HitInfo hit = p.hit();
			double seconds = hit.ticks() * 0.05;
			String label = String.format(Locale.US, "%.1fs", seconds);

			// Float the label off the surface so the glyphs never sink into the
			// block texture: 0.15 along the face normal plus 0.25 along the
			// surface's up direction (world-up projected onto the face plane;
			// for floor/ceiling faces that degenerates, so lift along the
			// normal instead - ceiling labels must hang below the face).
			Vec3d normal = hit.normal();
			Vec3d textPos = hit.pos().add(normal.multiply(0.15));
			Vec3d surfaceUp = new Vec3d(0.0, 1.0, 0.0).subtract(normal.multiply(normal.y));
			if (surfaceUp.lengthSquared() > 1.0E-4) {
				textPos = textPos.add(surfaceUp.normalize().multiply(0.25));
			} else {
				textPos = textPos.add(normal.multiply(0.25));
			}
			Vec3d relative = textPos.subtract(cameraPos);

			matrices.push();
			matrices.translate(relative.x, relative.y, relative.z);
			// Billboard facing the camera (vanilla nameplate pattern): rotate by
			// the camera orientation, then mirror-scale so the text reads correctly.
			matrices.multiply(context.camera().getRotation());
			matrices.scale(-0.025F, -0.025F, 0.025F);
			// NORMAL layer obeys the standard depth test. The text colour must be
			// fully opaque ARGB (0xFFFFFFFF) - 0xFFFFFF has alpha 0 and is invisible.
			// RenderSystem state is left untouched: line/target passes above have
			// already been flushed through their RenderLayers.
			textRenderer.draw(label, -textRenderer.getWidth(label) / 2.0F, 0.0F, 0xFFFFFFFF,
					true, matrices.peek().getPositionMatrix(), consumers,
					TextRenderer.TextLayerType.NORMAL,
					0x80000000, FULL_BRIGHT);
			matrices.pop();
		}
		consumers.draw();
	}
}
