package dev.trajectoryprediction.physics;

import java.util.Optional;

import net.minecraft.client.MinecraftClient;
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
 *   <li>spawn point = interpolated eye position
 *       ({@code player.getCameraPosVec(tickDelta)}) lowered by the vanilla
 *       {@code 0.10000000149011612} eye offset. Using the tick-interpolated
 *       eye keeps the line glued to the crosshair while strafing/idling
 *       instead of lagging one tick behind it. No forward parallax offset is
 *       added to the simulated path - the long-range landing point is
 *       calculated strictly from the eye center ({@link PhysicsEngine} only
 *       blends the first drawn points slightly sideways for visual comfort),</li>
 *   <li>bow: speed = pullProgress * 3.0, pullProgress follows
 *       {@code BowItem.getPullProgress} and must be &gt;= 0.1 or vanilla
 *       refuses to fire,</li>
 *   <li>crossbow: only when charged, arrow speed 3.15 (a firework-loaded
 *       crossbow is approximated with the arrow constants),</li>
 *   <li>trident: only while drawing for at least 10 ticks (vanilla
 *       requirement), speed 2.5,</li>
 *   <li>thrown items (pearl, snowball, egg, splash/lingering potion, XP
 *       bottle, wind charge): speed 1.5 along the look vector <b>plus the
 *       filtered thrower velocity</b> (see {@link #shooterVelocity}), so
 *       sprinting/jumping throws carry the player's momentum just like in
 *       vanilla without the standing-on-ground gravity artifact,</li>
 *   <li>fishing rod: local player only (only the local player tracks
 *       {@code fishHook} on the client), speed 0.5 plus the same filtered
 *       thrower velocity.</li>
 * </ul>
 *
 * <p>Bow/crossbow/trident shots intentionally do <b>not</b> inherit the
 * shooter's velocity - vanilla projectiles spawned by those weapons don't
 * either. The random spread vanilla adds (1.0 divergence) is ignored so the
 * preview stays a clean center-line prediction.</p>
 */
public final class HandPreview {
	/** Vanilla spawn height offset: projectiles spawn at {@code eyeY - 0.10000000149011612}. */
	private static final double VANILLA_SPAWN_EYE_OFFSET = 0.10000000149011612;

	private HandPreview() {
	}

	/** A ready-to-simulate spawn state for an in-hand preview. */
	public record Preview(TrackedType type, Vec3d start, Vec3d velocity) {
	}

	/**
	 * Finds a previewable item in the player's main hand first, then offhand.
	 * Only ever called for the local player: previews of other players'
	 * held items were removed in the legitimate-only rework.
	 */
	public static Optional<Preview> forPlayer(PlayerEntity player) {
		if (player == null || player.isSpectator() || !player.isAlive()) {
			return Optional.empty();
		}
		float tickDelta = currentTickDelta();
		for (Hand hand : new Hand[]{Hand.MAIN_HAND, Hand.OFF_HAND}) {
			ItemStack stack = player.getStackInHand(hand);
			if (stack.isEmpty()) {
				continue;
			}
			Optional<Preview> preview = forStack(player, stack, tickDelta);
			if (preview.isPresent()) {
				return preview;
			}
		}
		return Optional.empty();
	}

	private static Optional<Preview> forStack(PlayerEntity player, ItemStack stack, float tickDelta) {
		Item item = stack.getItem();
		Vec3d look = player.getRotationVec(1.0F);
		// Interpolated eye position: matches the rendered camera/crosshair
		// between ticks, so strafing does not shift the line sideways.
		Vec3d eyePos = player.getCameraPosVec(tickDelta);
		Vec3d start = eyePos.add(0.0, -VANILLA_SPAWN_EYE_OFFSET, 0.0);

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
			Vec3d velocity = look.multiply(0.5).add(shooterVelocity(player));
			return Optional.of(new Preview(TrackedType.FISHING_BOBBER, start, velocity));
		}

		// --- Instantly thrown items: inherit the thrower's momentum ---
		TrackedType thrownType = thrownTypeOf(item);
		if (thrownType != null) {
			Vec3d velocity = look.multiply(1.5).add(shooterVelocity(player));
			return Optional.of(new Preview(thrownType, start, velocity));
		}

		return Optional.empty();
	}

	/**
	 * Velocity inherited from the thrower, mirroring
	 * {@code ProjectileEntity.setVelocity(shooter, ...)}: horizontal momentum
	 * is always carried over, but the vertical component is only added while
	 * airborne. On the ground the client's {@code velocity.y} constantly
	 * holds the leftover gravity step ({@code -0.0784}), which is not real
	 * throw momentum and would otherwise drag every standing throw downward.
	 */
	private static Vec3d shooterVelocity(PlayerEntity player) {
		Vec3d velocity = player.getVelocity();
		double shooterVelY = player.isOnGround() ? 0.0 : velocity.y;
		return new Vec3d(velocity.x, shooterVelY, velocity.z);
	}

	private static float currentTickDelta() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.getRenderTickCounter() == null) {
			return 1.0F;
		}
		return client.getRenderTickCounter().getTickDelta(false);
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
