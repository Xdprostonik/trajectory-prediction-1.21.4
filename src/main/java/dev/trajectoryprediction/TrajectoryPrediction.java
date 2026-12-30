package dev.trajectoryprediction;

import net.fabricmc.api.ModInitializer;

import net.minecraft.util.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common (both sides) entry point. All the actual work lives in the client
 * entry point ({@code dev.trajectoryprediction.client.TrajectoryClient});
 * this class only holds shared constants so that no client-only code is ever
 * loaded on a dedicated server.
 *
 * <p>The project deliberately uses a single source set
 * ({@code src/main/java}) without a client/common split, separated only by
 * the {@code main} / {@code client} entrypoints in {@code fabric.mod.json}.
 */
public class TrajectoryPrediction implements ModInitializer {
	public static final String MOD_ID = "trajectory-prediction";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Trajectory Prediction loaded (client rendering is registered on the client entrypoint).");
	}

	public static Identifier id(String path) {
		return Identifier.of(MOD_ID, path);
	}
}
