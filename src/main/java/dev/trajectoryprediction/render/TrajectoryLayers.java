package dev.trajectoryprediction.render;

import java.util.OptionalDouble;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;

/**
 * Custom render layers for trajectory drawing.
 *
 * <p>Why custom layers instead of {@code RenderSystem.disableDepthTest()}?
 * In Minecraft 1.21.4 the blaze3d {@code RenderSystem} no longer exposes
 * depth-test toggles - depth behavior is part of each render pipeline /
 * {@link RenderPhase}. So the "Through Walls" mode is implemented the
 * 1.21.4 way: a dedicated layer whose depth-test pass uses
 * {@link RenderPhase#ALWAYS_DEPTH_TEST} (GL_ALWAYS, i.e. depth never rejects
 * a fragment), while the normal layers use LEQUAL depth testing.</p>
 *
 * <p>The same mechanism gives us reliable line widths:
 * {@link RenderPhase.LineWidth} with an explicit {@link OptionalDouble}
 * width is baked into the lines layer (rebuilt when the GUI slider changes
 * the width by more than a quarter pixel, which keeps layer churn at zero
 * during normal use).</p>
 */
public final class TrajectoryLayers {
	private TrajectoryLayers() {
	}

	private static RenderLayer linesLayer;
	private static boolean linesThroughWalls;
	private static float linesWidth = Float.NaN;

	private static RenderLayer triangleFanLayer;
	private static boolean triangleFanThroughWalls;

	private static RenderLayer quadsLayer;
	private static boolean quadsThroughWalls;

	/** Line layer for trajectory polylines, target rings and hitbox outlines. */
	public static synchronized RenderLayer getLines(boolean throughWalls, float lineWidth) {
		float quantized = Math.max(0.25F, Math.round(lineWidth * 4.0F) / 4.0F);
		if (linesLayer == null || linesThroughWalls != throughWalls || Float.compare(linesWidth, quantized) != 0) {
			linesThroughWalls = throughWalls;
			linesWidth = quantized;
			linesLayer = create("trajectory_prediction/lines",
					VertexFormats.LINES, VertexFormat.DrawMode.LINES,
					RenderPhase.LINES_PROGRAM, throughWalls, quantized);
		}
		return linesLayer;
	}

	/** Filled triangle-fan layer for the target disc (POSITION_COLOR). */
	public static synchronized RenderLayer getTriangleFan(boolean throughWalls) {
		if (triangleFanLayer == null || triangleFanThroughWalls != throughWalls) {
			triangleFanThroughWalls = throughWalls;
			triangleFanLayer = create("trajectory_prediction/triangle_fan",
					VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.TRIANGLE_FAN,
					RenderPhase.POSITION_COLOR_PROGRAM, throughWalls, 1.0F);
		}
		return triangleFanLayer;
	}

	/** Quad layer for the target crosshair bars (POSITION_COLOR). */
	public static synchronized RenderLayer getQuads(boolean throughWalls) {
		if (quadsLayer == null || quadsThroughWalls != throughWalls) {
			quadsThroughWalls = throughWalls;
			quadsLayer = create("trajectory_prediction/quads",
					VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.QUADS,
					RenderPhase.POSITION_COLOR_PROGRAM, throughWalls, 1.0F);
		}
		return quadsLayer;
	}

	private static RenderLayer create(String name, VertexFormat format, VertexFormat.DrawMode mode,
			RenderPhase.ShaderProgram program, boolean throughWalls, float lineWidth) {
		RenderLayer.MultiPhaseParameters.Builder builder = RenderLayer.MultiPhaseParameters.builder()
				.program(program)
				.transparency(RenderPhase.TRANSLUCENT_TRANSPARENCY)
				.depthTest(throughWalls ? RenderPhase.ALWAYS_DEPTH_TEST : RenderPhase.LEQUAL_DEPTH_TEST)
				.cull(RenderPhase.DISABLE_CULLING);
		if (mode == VertexFormat.DrawMode.LINES) {
			builder.lineWidth(new RenderPhase.LineWidth(OptionalDouble.of(lineWidth)));
		}
		return RenderLayer.of(name, format, mode, 8192, builder.build(false));
	}
}
