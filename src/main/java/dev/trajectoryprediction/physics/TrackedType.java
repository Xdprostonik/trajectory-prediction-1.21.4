package dev.trajectoryprediction.physics;

/**
 * Item types from the local player's own hands whose throw/shot can be
 * previewed. This is the complete list after the legitimate-only rework:
 * only items that can be held and thrown/fired by the player themselves.
 *
 * <p>Ballistic constants mirror vanilla 1.21.4 (gravity subtracted per tick
 * before the move, drag multiplied after it):</p>
 * <ul>
 *   <li>ender pearl / snowball / egg: gravity 0.03, drag 0.99</li>
 *   <li>arrow (bow and crossbow): gravity 0.05, drag 0.99</li>
 *   <li>trident: gravity 0.05, drag 0.99</li>
 *   <li>thrown potion: gravity 0.05, drag 0.99</li>
 *   <li>experience bottle: gravity 0.07, drag 0.99</li>
 *   <li>wind charge: no gravity, drag 0.99</li>
 *   <li>fishing bobber cast: gravity 0.04, drag 0.99, stops at the water surface</li>
 * </ul>
 *
 * <p>Spectral arrows fired from the player's own bow/crossbow use the plain
 * arrow constants (identical ballistics in vanilla), and a firework-loaded
 * crossbow is approximated with arrow speed/constants; both are documented
 * in the README.</p>
 */
public enum TrackedType {
	ENDER_PEARL("Эндер-жемчуг", "Ender Pearl", PhysicsParams.of(0.03, 0.99)),
	ARROW("Стрела (лук/арбалет)", "Arrow", PhysicsParams.of(0.05, 0.99)),
	TRIDENT("Трезубец", "Trident", PhysicsParams.of(0.05, 0.99)),
	SNOWBALL("Снежок", "Snowball", PhysicsParams.of(0.03, 0.99)),
	EGG("Яйцо", "Egg", PhysicsParams.of(0.03, 0.99)),
	POTION("Зелье (взрывное/оседающее)", "Potion", PhysicsParams.of(0.05, 0.99)),
	EXPERIENCE_BOTTLE("Пузырёк опыта", "Experience Bottle", PhysicsParams.of(0.07, 0.99)),
	WIND_CHARGE("Заряд ветра", "Wind Charge", PhysicsParams.of(0.0, 0.99)),
	FISHING_BOBBER("Поплавок удочки (заброс)", "Fishing Bobber", new PhysicsParams(0.04, 0.99, 0.8, true));

	private final String displayNameRu;
	private final String displayNameEn;
	private final PhysicsParams params;

	TrackedType(String displayNameRu, String displayNameEn, PhysicsParams params) {
		this.displayNameRu = displayNameRu;
		this.displayNameEn = displayNameEn;
		this.params = params;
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
}
