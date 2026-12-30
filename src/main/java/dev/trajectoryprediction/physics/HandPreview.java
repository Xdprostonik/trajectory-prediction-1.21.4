package dev.trajectoryprediction.physics;

import java.util.Optional;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.EggItem;
import net.minecraft.item.EnderPearlItem;
import net.minecraft.item.ExperienceBottleItem;
import net.minecraft.item.FishingRodItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.SnowballItem;
import net.minecraft.item.TridentItem;
import net.minecraft.item.WindChargeItem;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/**
 * Builds the "in-hand" preview: the trajectory of the item a player is
 * currently holding / drawing / charging, computed <em>before</em> anything
 * is thrown, exactly like the server will spawn it.
 *
 * <p>Spawn rules mirror vanilla 1.21.4:</p>
 * <ul>
 *   <li>spawn point = eye position pushed 0.16 blocks along the look vector
 *       (projectile entities spawn at the eye; the small offset avoids
 *       immediately intersecting the shooter's own hitbox),</li>
 *   <li>bow: speed = pullProgress * 3.0, pullProgress follows
 *       {@code BowItem.getPullProgress} and must be &gt;= 0.1 or vanilla
 *       refuses to fire,</li>
 *   <li>crossbow: only when charged, arrow speed 3.15 (a firework-loaded
 *       crossbow is approximated with the arrow constants),</li>
 *   <li>trident: only while drawing for at least 10 ticks (vanilla
 *       requirement), speed 2.5,</li>
 *   <li>thrown items (pearl, snowball, egg, splash/lingering potion, XP
 *       bottle, wind charge): speed 1.5 along the look vector <b>plus the
 *       thrower's current velocity</b>, so sprinting/jumping throws carry
 *       the player's momentum just like in vanilla,</li>
 *   <li>fishing rod: local player only (only the local player tracks
 *       {@code fishHook} on the client), speed 0.5 plus player velocity.</li>
 * </ul>
 *
 * <p>Bow/crossbow/trident shots intentionally do <b>not</b> inherit the
 * shooter's velocity - vanilla projectiles spawned by those weapons don't
 * either. The random spread vanilla adds (1.0 divergence) is ignored so the
 * preview stays a clean center-line prediction.</p>
 */
public final class HandPreview {
	private HandPreview() {
	}

	/** A ready-to-simulate spawn state for an in-hand preview. */
	public record Preview(TrackedType type, Vec3d start, Vec3d velocity) {
	}

	/**
	 * Finds a previewable item in the player's main hand first, then offhand.
	 * Works for the local player as well as for other players (their held item,
	 * pitch/yaw and bow draw state are all synced by the server).
	 */
	public static Optional<Preview> forPlayer(PlayerEntity player) {
		if (player == null || player.isSpectator() || !player.isAlive()) {
			return Optional.empty();
		}
		for (Hand hand : new Hand[]{Hand.MAIN_HAND, Hand.OFF_HAND}) {
			ItemStack stack = player.getStackInHand(hand);
			if (stack.isEmpty()) {
				continue;
			}
			Optional<Preview> preview = forStack(player, stack);
			if (preview.isPresent()) {
				return preview;
			}
		}
		return Optional.empty();
	}

	private static Optional<Preview> forStack(PlayerEntity player, ItemStack stack) {
		Item item = stack.getItem();
		Vec3d look = player.getRotationVec(1.0F);
		Vec3d start = player.getEyePos().add(look.multiply(0.16));

		// --- Bow: only while drawing, with vanilla pull progress/speed ---
		if (item instanceof BowItem) {
			if (!player.isUsingItem() || player.getActiveItem() != stack) {
				return Optional.empty();
			}
			float progress = BowItem.getPullProgress(player.getItemUseTime());
			if (progress < 0.1F) {
				return Optional.empty();
			}
			return Optional.of(new Preview(TrackedType.ARROW, start, look.multiply(progress * 3.0F)));
		}

		// --- Crossbow: only when loaded ---
		if (item instanceof CrossbowItem) {
			if (!CrossbowItem.isCharged(stack)) {
				return Optional.empty();
			}
			return Optional.of(new Preview(TrackedType.ARROW, start, look.multiply(3.15F)));
		}

		// --- Trident: vanilla requires a 10-tick draw ---
		if (item instanceof TridentItem) {
			if (!player.isUsingItem() || player.getActiveItem() != stack || player.getItemUseTime() < 10) {
				return Optional.empty();
			}
			return Optional.of(new Preview(TrackedType.TRIDENT, start, look.multiply(2.5F)));
		}

		// --- Fishing rod: local player without an active bobber ---
		if (item instanceof FishingRodItem) {
			if (!(player instanceof ClientPlayerEntity local) || local.fishHook != null) {
				return Optional.empty();
			}
			Vec3d velocity = look.multiply(0.5).add(player.getVelocity());
			return Optional.of(new Preview(TrackedType.FISHING_BOBBER, start, velocity));
		}

		// --- Instantly thrown items: inherit the thrower's momentum ---
		TrackedType thrownType = thrownTypeOf(item);
		if (thrownType != null) {
			Vec3d velocity = look.multiply(1.5).add(player.getVelocity());
			return Optional.of(new Preview(thrownType, start, velocity));
		}

		return Optional.empty();
	}

	private static TrackedType thrownTypeOf(Item item) {
		if (item instanceof EnderPearlItem) {
			return TrackedType.ENDER_PEARL;
		}
		if (item instanceof SnowballItem) {
			return TrackedType.SNOWBALL;
		}
		if (item instanceof EggItem) {
			return TrackedType.EGG;
		}
		if (item instanceof ExperienceBottleItem) {
			return TrackedType.EXPERIENCE_BOTTLE;
		}
		if (item instanceof WindChargeItem) {
			return TrackedType.WIND_CHARGE;
		}
		if (item == Items.SPLASH_POTION || item == Items.LINGERING_POTION) {
			return TrackedType.POTION;
		}
		return null;
	}
}
