package dev.trajectoryprediction.client;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;

import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

import dev.trajectoryprediction.TrajectoryPrediction;
import dev.trajectoryprediction.config.TrajectoryConfig;
import dev.trajectoryprediction.gui.TrajectoryScreen;
import dev.trajectoryprediction.render.TrajectoryRenderer;

/**
 * Client entry point: loads the config, registers the two keybinds
 * ({@code \} opens the settings GUI, {@code ]} is the quick in-combat
 * on/off toggle) and hooks trajectory rendering into
 * {@code WorldRenderEvents.LAST}.
 *
 * <p>The quick toggle is a <em>session-only</em> switch: it suspends
 * rendering without touching the persisted config, so a player can flick
 * trajectories off mid-fight and have them back next launch. The GUI master
 * toggle, on the other hand, is persisted in the JSON config.</p>
 */
public class TrajectoryClient implements ClientModInitializer {
	public static TrajectoryConfig config;

	private static boolean quickDisabled = false;

	private static KeyBinding openGuiKey;
	private static KeyBinding toggleKey;

	@Override
	public void onInitializeClient() {
		config = TrajectoryConfig.load();

		openGuiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.trajectory-prediction.open_gui",
				InputUtil.Type.KEYSYM,
				GLFW.GLFW_KEY_BACKSLASH,
				"key.categories.trajectory-prediction"));

		toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.trajectory-prediction.toggle",
				InputUtil.Type.KEYSYM,
				GLFW.GLFW_KEY_RIGHT_BRACKET,
				"key.categories.trajectory-prediction"));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player == null) {
				return;
			}
			while (openGuiKey.wasPressed()) {
				if (client.currentScreen == null) {
					client.setScreen(new TrajectoryScreen(TrajectoryClient.config));
				}
			}
			while (toggleKey.wasPressed()) {
				if (client.currentScreen != null) {
					continue;
				}
				quickDisabled = !quickDisabled;
				client.player.sendMessage(Text.literal(quickDisabled
						? "§cТраектории отключены (быстрый тумблер)"
						: "§aТраектории включены (быстрый тумблер)"), true);
			}
		});

		WorldRenderEvents.LAST.register(context ->
				TrajectoryRenderer.render(context, config, quickDisabled));

		TrajectoryPrediction.LOGGER.info("Trajectory Prediction client initialized ({} entity types tracked).",
				config.entityEnabled.size());
	}

	/** Session-only fast toggle state used by the renderer and the GUI. */
	public static boolean isQuickDisabled() {
		return quickDisabled;
	}

	public static void setQuickDisabled(boolean value) {
		quickDisabled = value;
	}
}
