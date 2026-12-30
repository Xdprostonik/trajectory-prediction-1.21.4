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
 * All user settings of the mod, persisted as JSON in
 * {@code config/trajectory-prediction.json} (Gson, pretty printed).
 *
 * <p>Colors are stored as a single ARGB int ({@code 0xAARRGGBB}); the alpha
 * channel doubles as the transparency slider value in the GUI color picker,
 * so the three configured colors fully describe "own", "others" and "hit"
 * highlighting including their opacity.
 *
 * <p>Every field has a sane default and unknown/missing JSON keys are simply
 * ignored by Gson, so hand-edited or outdated config files keep working:
 * after loading, any missing entity toggle is filled in with {@code true}.
 */
public class TrajectoryConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE_NAME = "trajectory-prediction.json";

	// --- Master switches ---------------------------------------------------
	/** Master toggle of the mod (the big switch in the GUI header). */
	public boolean enabled = true;
	/** Show trajectories belonging to the local player. */
	public boolean showOwnTrajectories = true;
	/** Show trajectories belonging to other players / hostile mobs. */
	public boolean showOtherTrajectories = true;
	/** Predict the throw/shot while an item is held (or drawn) in hand. */
	public boolean handPreview = true;
	/** Draw the remaining flight path of entities already flying in the world. */
	public boolean flyingEntities = true;
	/** Disable the depth test so trajectories render through walls. */
	public boolean throughWalls = false;
	/** Draw the "1.2s" flight-time label next to the target. */
	public boolean showTimer = true;
	/** Draw the outlined hitbox around an entity the trajectory would hit. */
	public boolean showHitboxHighlight = true;
	/** Draw the 1x1 block target marker at the predicted impact point. */
	public boolean showTarget = true;

	// --- Rendering parameters ----------------------------------------------
	/** Trajectory line width in pixels (only meaningful for the line layers). */
	public float lineWidth = 2.0F;
	/** How many ticks (20 ticks = 1 second) to simulate at most. */
	public int maxFlightTicks = 200;
	/** Target marker size in blocks; 1.0 = exactly one block face. */
	public float targetSize = 1.0F;
	/** Target animation mode name, see {@link TargetAnimation}. */
	public String targetAnimation = TargetAnimation.ROTATE_PULSE.name();

	// --- Colors (ARGB) -------------------------------------------------------
	public int ownColor = 0xFF33CCFF;
	public int otherColor = 0xFFFF9933;
	public int hitColor = 0xFFFF4060;

	// --- Per-entity toggles --------------------------------------------------
	/** Keyed by {@link TrackedType#name()}; missing keys default to enabled. */
	public Map<String, Boolean> entityEnabled = new HashMap<>();

	public TrajectoryConfig() {
		for (TrackedType type : TrackedType.values()) {
			this.entityEnabled.put(type.name(), Boolean.TRUE);
		}
	}

	// --- Persistence ---------------------------------------------------------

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

	/** Fills in toggles for entity types that are missing in an older config file. */
	public void ensureAllTypesPresent() {
		if (this.entityEnabled == null) {
			this.entityEnabled = new HashMap<>();
		}
		for (TrackedType type : TrackedType.values()) {
			this.entityEnabled.putIfAbsent(type.name(), Boolean.TRUE);
		}
	}

	// --- Typed accessors -----------------------------------------------------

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

	// --- Presets -------------------------------------------------------------

	/** "PvP" preset: ender pearls, arrows, trident, potions and wind charges only. */
	public void applyPresetPvp() {
		for (TrackedType type : TrackedType.values()) {
			setTypeEnabled(type, type.inPvpPreset());
		}
	}

	/** "Всё" preset: every tracked entity type enabled. */
	public void applyPresetAll() {
		for (TrackedType type : TrackedType.values()) {
			setTypeEnabled(type, true);
		}
	}

	/** "Минимум" preset: every tracked entity type disabled. */
	public void applyPresetNone() {
		for (TrackedType type : TrackedType.values()) {
			setTypeEnabled(type, false);
		}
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
