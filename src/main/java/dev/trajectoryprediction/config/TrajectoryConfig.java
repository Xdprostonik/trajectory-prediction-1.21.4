package dev.trajectoryprediction.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

import dev.trajectoryprediction.TrajectoryPrediction;
import dev.trajectoryprediction.physics.TrackedType;

/**
 * All user settings, persisted as JSON in {@code config/trajectory-prediction.json}.
 *
 * <p>Scope note (legitimate-only rework): this config intentionally contains
 * <b>no</b> wall-penetrating rendering flag, no per-owner trajectory
 * separation, no options affecting other players or entities in the
 * world, and no presets. The mod only ever previews the local player's own
 * in-hand throw/shot, rendered with the standard depth test.</p>
 *
 * <p>The single {@link #color} (ARGB int, {@code 0xAARRGGBB}) styles both the
 * trajectory line and the 1x1 target; its alpha byte doubles as the
 * transparency slider value in the GUI color picker. Every field has a sane
 * default and unknown/missing JSON keys are ignored by Gson, so configs from
 * older versions keep loading (removed fields are simply dropped, missing
 * entity toggles are filled in with {@code true}).</p>
 */
public class TrajectoryConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "trajectory-prediction.json";

	// --- Master switches ---
	/** Master toggle of the mod (header switch in the GUI). */
	public boolean enabled = true;
	/** Master toggle for the in-hand throw preview itself. */
	public boolean handPreview = true;
	/** Draw the "1.2s" flight-time label next to the target. */
	public boolean showTimer = true;
	/** Draw the 1x1 block target marker at the predicted impact point. */
	public boolean showTarget = true;

	// --- Rendering parameters ---
	/** Trajectory line width in pixels. */
	public float lineWidth = 2.0F;
	/** How many ticks (20 ticks = 1 second) to simulate at most. */
	public int maxFlightTicks = 200;
	/** Target marker size in blocks; 1.0 = exactly one block face. */
	public float targetSize = 1.0F;
	/** Target animation mode name, see {@link TargetAnimation}. */
	public String targetAnimation = TargetAnimation.ROTATE_PULSE.name();

	// --- Color (ARGB, shared by line and target) ---
	public int color = 0xFF33CCFF;

	// --- Per-item toggles ---
	/** Keyed by {@link TrackedType#name()}; missing keys default to enabled. */
	public Map<String, Boolean> entityEnabled = new HashMap<>();

	public TrajectoryConfig() {
		for (TrackedType type : TrackedType.values()) {
			this.entityEnabled.put(type.name(), Boolean.TRUE);
		}
	}

	// --- Persistence ---

	public static Path filePath() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	public static TrajectoryConfig load() {
		Path file = filePath();
		TrajectoryConfig config = new TrajectoryConfig();
		if (Files.exists(file)) {
			try {
				String json = Files.readString(file);
				TrajectoryConfig parsed = GSON.fromJson(json, TrajectoryConfig.class);
				if (parsed != null) {
					config = parsed;
				}
			} catch (Exception e) {
				TrajectoryPrediction.LOGGER.warn("Failed to load {}, using defaults: {}", file, e.getMessage());
			}
		} else {
			config.save();
		}
		config.ensureAllTypesPresent();
		return config;
	}

	public void save() {
		try {
			Path file = filePath();
			if (file.getParent() != null) {
				Files.createDirectories(file.getParent());
			}
			Files.writeString(file, GSON.toJson(this));
		} catch (IOException e) {
			TrajectoryPrediction.LOGGER.error("Failed to save trajectory config", e);
		}
	}

	/** Fills in toggles for item types that are missing in an older config file. */
	public void ensureAllTypesPresent() {
		if (this.entityEnabled == null) {
			this.entityEnabled = new HashMap<>();
		}
		for (TrackedType type : TrackedType.values()) {
			this.entityEnabled.putIfAbsent(type.name(), Boolean.TRUE);
		}
	}

	// --- Typed accessors ---

	public boolean isTypeEnabled(TrackedType type) {
		return this.entityEnabled == null || this.entityEnabled.getOrDefault(type.name(), Boolean.TRUE);
	}

	public void setTypeEnabled(TrackedType type, boolean enabled) {
		ensureAllTypesPresent();
		this.entityEnabled.put(type.name(), enabled);
	}

	public TargetAnimation getTargetAnimation() {
		try {
			return TargetAnimation.valueOf(this.targetAnimation);
		} catch (Exception e) {
			return TargetAnimation.ROTATE_PULSE;
		}
	}

	public void setTargetAnimation(TargetAnimation animation) {
		this.targetAnimation = animation.name();
	}

	/** How the 1x1 target marker is animated while it is on screen. */
	public enum TargetAnimation {
		NONE("Нет"),
		ROTATE("Вращение"),
		PULSE("Пульсация"),
		ROTATE_PULSE("Вращение + пульсация");

		private final String displayName;

		TargetAnimation(String displayName) {
			this.displayName = displayName;
		}

		public String displayName() {
			return this.displayName;
		}

		public TargetAnimation next() {
			TargetAnimation[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}
}
