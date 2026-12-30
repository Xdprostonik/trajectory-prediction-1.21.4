package dev.trajectoryprediction.render;

import java.util.OptionalDouble;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;

/**
 * Render layers for trajectory drawing. Every layer uses the standard
 * {@link RenderPhase#LEQUAL_DEPTH_TEST} depth test - trajectories and the
 * target are always occluded by blocks in front of them. There is
 * intentionally no depth-test-disabling variant anywhere in this mod.
 *
 * <p>The custom lines layer exists so the GUI line-width slider is honoured
 * in 1.21.4 (the width is baked into the layer via
 * {@link RenderPhase.LineWidth} instead of a global render-system setting);
 * the layer is rebuilt only when the quantized width changes.</p>
 */
public final class TrajectoryLayers {
	private TrajectoryLayers() {
	}

	private static RenderLayer linesLayer;
	private static float linesWidth = Float.NaN;

	private static RenderLayer triangleFanLayer;
	private static RenderLayer quadsLayer;

	/** Line layer for the trajectory polyline and the target ring. */
	public static synchronized RenderLayer getLines(float lineWidth) {
		float quantized = Math.max(0.25F, Math.round(lineWidth * 4.0F) / 4.0F);
		if (linesLayer == null || Float.compare(linesWidth, quantized) != 0) {
			linesWidth = quantized;
			linesLayer = create("trajectory_prediction/lines",
					VertexFormats.LINES, VertexFormat.DrawMode.LINES,
					RenderPhase.LINES_PROGRAM, quantized);
		}
		return linesLayer;
	}

	/** Filled triangle-fan layer for the target disc (POSITION_COLOR). */
	public static synchronized RenderLayer getTriangleFan() {
		if (triangleFanLayer == null) {
			triangleFanLayer = create("trajectory_prediction/triangle_fan",
					VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.TRIANGLE_FAN,
					RenderPhase.POSITION_COLOR_PROGRAM, 1.0F);
		}
		return triangleFanLayer;
	}

	/** Quad layer for the target crosshair bars (POSITION_COLOR). */
	public static synchronized RenderLayer getQuads() {
		if (quadsLayer == null) {
			quadsLayer = create("trajectory_prediction/quads",
					VertexFormats.POSITION_COLOR, VertexFormat.DrawMode.QUADS,
					RenderPhase.POSITION_COLOR_PROGRAM, 1.0F);
		}
		return quadsLayer;
	}

	private static RenderLayer create(String name, VertexFormat format, VertexFormat.DrawMode mode,
			RenderPhase.ShaderProgram program, float lineWidth) {
		RenderLayer.MultiPhaseParameters.Builder builder = RenderLayer.MultiPhaseParameters.builder()
				.program(program)
				.transparency(RenderPhase.TRANSLUCENT_TRANSPARENCY)
				// Standard depth test: the preview is hidden behind blocks, always.
				.depthTest(RenderPhase.LEQUAL_DEPTH_TEST)
				.cull(RenderPhase.DISABLE_CULLING);
		if (mode == VertexFormat.DrawMode.LINES) {
			builder.lineWidth(new RenderPhase.LineWidth(OptionalDouble.of(lineWidth)));
		}
		return RenderLayer.of(name, format, mode, 8192, builder.build(false));
	}
}
