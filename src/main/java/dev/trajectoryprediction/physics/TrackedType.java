package dev.trajectoryprediction.physics;

import java.util.Optional;

import net.minecraft.entity.Entity;
import net.minecraft.entity.FallingBlockEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.TntEntity;
import net.minecraft.entity.projectile.AbstractFireballEntity;
import net.minecraft.entity.projectile.AbstractWindChargeEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.DragonFireballEntity;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.FishingBobberEntity;
import net.minecraft.entity.projectile.LlamaSpitEntity;
import net.minecraft.entity.projectile.ShulkerBulletEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.entity.projectile.SpectralArrowEntity;
import net.minecraft.entity.projectile.TridentEntity;
import net.minecraft.entity.projectile.WitherSkullEntity;
import net.minecraft.entity.projectile.thrown.EggEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.entity.projectile.thrown.PotionEntity;
import net.minecraft.entity.projectile.thrown.SnowballEntity;

/**
 * Every entity class the mod can draw a predicted trajectory for. Each type
 * has its own checkbox in the GUI and its own persisted on/off switch.
 *
 * <p>The {@link PhysicsParams} values mirror vanilla 1.21.4:</p>
 * <ul>
 *   <li>arrows / spectral arrows / trident: gravity 0.05, drag 0.99</li>
 *   <li>snowball / egg / ender pearl: gravity 0.03, drag 0.99</li>
 *   <li>potion (thrown): gravity 0.05, drag 0.99</li>
 *   <li>experience bottle: gravity 0.07, drag 0.99</li>
 *   <li>wind charge (1.21.4, incl. the breeze variant): no gravity, drag 0.99</li>
 *   <li>ghast / blaze / dragon fireballs: no gravity, drag 0.95</li>
 *   <li>wither skull: no gravity, drag 0.73</li>
 *   <li>shulker bullet: no gravity, drag 0.95 (homing is server-side, see README)</li>
 *   <li>llama spit: gravity 0.06, drag 0.99</li>
 *   <li>item / falling block / primed TNT: gravity 0.04, drag 0.98</li>
 *   <li>fishing bobber: gravity 0.04, drag 0.99, stops at the water surface</li>
 * </ul>
 */
public enum TrackedType {
	// --- Core combat ---
	ENDER_PEARL("Эндер-жемчуг", "Ender Pearl", PhysicsParams.of(0.03, 0.99, 0.12), true),
	ARROW("Стрела", "Arrow", PhysicsParams.of(0.05, 0.99, 0.08), true),
	SPECTRAL_ARROW("Светящаяся стрела", "Spectral Arrow", PhysicsParams.of(0.05, 0.99, 0.08), true),
	TRIDENT("Трезубец", "Trident", PhysicsParams.of(0.05, 0.99, 0.08), true),

	// --- PvP utility ---
	SNOWBALL("Снежок", "Snowball", PhysicsParams.of(0.03, 0.99, 0.12), false),
	EGG("Яйцо", "Egg", PhysicsParams.of(0.03, 0.99, 0.12), false),
	POTION("Зелье", "Potion", PhysicsParams.of(0.05, 0.99, 0.12), true),
	EXPERIENCE_BOTTLE("Пузырёк опыта", "Experience Bottle", PhysicsParams.of(0.07, 0.99, 0.12), false),
	WIND_CHARGE("Заряд ветра", "Wind Charge", PhysicsParams.of(0.0, 0.99, 0.15), true),

	// --- Fireballs & mob projectiles ---
	FIREBALL("Огненный шар гаста", "Fireball", PhysicsParams.of(0.0, 0.95, 0.2), false),
	SMALL_FIREBALL("Маленький огненный шар", "Small Fireball", PhysicsParams.of(0.0, 0.95, 0.2), false),
	WITHER_SKULL("Череп иссушителя", "Wither Skull", PhysicsParams.of(0.0, 0.73, 0.15), false),
	DRAGON_FIREBALL("Дыхание дракона", "Dragon Fireball", PhysicsParams.of(0.0, 0.95, 0.25), false),
	SHULKER_BULLET("Снаряд шалкера", "Shulker Bullet", PhysicsParams.of(0.0, 0.95, 0.2), false),
	LLAMA_SPIT("Плевок ламы", "Llama Spit", PhysicsParams.of(0.06, 0.99, 0.15), false),

	// --- Other moving objects ---
	ITEM("Выброшенный предмет", "Item", PhysicsParams.of(0.04, 0.98, 0.15), false),
	FALLING_BLOCK("Падающий блок", "Falling Block", PhysicsParams.of(0.04, 0.98, 0.2), false),
	TNT("Зажжённый динамит", "Primed TNT", PhysicsParams.of(0.04, 0.98, 0.2), false),
	FISHING_BOBBER("Поплавок удочки", "Fishing Bobber", new PhysicsParams(0.04, 0.99, 0.8, true, 0.08), false);

	private final String displayNameRu;
	private final String displayNameEn;
	private final PhysicsParams params;
	private final boolean inPvpPreset;

	TrackedType(String displayNameRu, String displayNameEn, PhysicsParams params, boolean inPvpPreset) {
		this.displayNameRu = displayNameRu;
		this.displayNameEn = displayNameEn;
		this.params = params;
		this.inPvpPreset = inPvpPreset;
	}

	public String displayNameRu() {
		return this.displayNameRu;
	}

	public String displayNameEn() {
		return this.displayNameEn;
	}

	public PhysicsParams params() {
		return this.params;
	}

	/** Whether this type is enabled by the quick "PvP" preset in the GUI. */
	public boolean inPvpPreset() {
		return this.inPvpPreset;
	}

	/**
	 * Maps a world entity to its tracked type, if the entity is trackable at all.
	 * Subclasses are always tested before their superclasses (e.g. the spectral
	 * arrow before the plain arrow, the wither skull before the generic fireball).
	 */
	public static Optional<TrackedType> fromEntity(Entity entity) {
		if (entity instanceof SpectralArrowEntity) {
			return Optional.of(SPECTRAL_ARROW);
		}
		if (entity instanceof ArrowEntity) {
			return Optional.of(ARROW);
		}
		if (entity instanceof TridentEntity) {
			return Optional.of(TRIDENT);
		}
		if (entity instanceof EnderPearlEntity) {
			return Optional.of(ENDER_PEARL);
		}
		if (entity instanceof SnowballEntity) {
			return Optional.of(SNOWBALL);
		}
		if (entity instanceof EggEntity) {
			return Optional.of(EGG);
		}
		if (entity instanceof PotionEntity) {
			return Optional.of(POTION);
		}
		if (entity instanceof ExperienceBottleEntity) {
			return Optional.of(EXPERIENCE_BOTTLE);
		}
		if (entity instanceof AbstractWindChargeEntity) {
			// Covers both WindChargeEntity (player-thrown) and BreezeWindChargeEntity (breeze-thrown) in 1.21.4.
			return Optional.of(WIND_CHARGE);
		}
		if (entity instanceof WitherSkullEntity) {
			return Optional.of(WITHER_SKULL);
		}
		if (entity instanceof DragonFireballEntity) {
			return Optional.of(DRAGON_FIREBALL);
		}
		if (entity instanceof SmallFireballEntity) {
			return Optional.of(SMALL_FIREBALL);
		}
		if (entity instanceof FireballEntity || entity instanceof AbstractFireballEntity) {
			return Optional.of(FIREBALL);
		}
		if (entity instanceof ShulkerBulletEntity) {
			return Optional.of(SHULKER_BULLET);
		}
		if (entity instanceof LlamaSpitEntity) {
			return Optional.of(LLAMA_SPIT);
		}
		if (entity instanceof FishingBobberEntity) {
			return Optional.of(FISHING_BOBBER);
		}
		if (entity instanceof ItemEntity) {
			return Optional.of(ITEM);
		}
		if (entity instanceof FallingBlockEntity) {
			return Optional.of(FALLING_BLOCK);
		}
		if (entity instanceof TntEntity) {
			return Optional.of(TNT);
		}
		return Optional.empty();
	}
}
