package dev.trajectoryprediction.gui;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import dev.trajectoryprediction.client.TrajectoryClient;
import dev.trajectoryprediction.config.TrajectoryConfig;
import dev.trajectoryprediction.gui.widget.ModCheckBoxWidget;
import dev.trajectoryprediction.gui.widget.ModSliderWidget;
import dev.trajectoryprediction.gui.widget.ToggleSwitchWidget;
import dev.trajectoryprediction.physics.TrackedType;
import dev.trajectoryprediction.util.ColorUtil;

/**
 * Custom settings screen opened with the {@code \} keybind.
 *
 * <p>Layout (all coordinates are recomputed from the window size in
 * {@link #computeLayout()}):</p>
 * <ul>
 *   <li>header with the master toggle,</li>
 *   <li>left column: feature toggle switches + keybind hints,</li>
 *   <li>right column: three ARGB color rows (own / others / hit) opening an
 *       HSV color-picker popup with alpha slider, palette swatches and a
 *       screen eyedropper; line-width / flight-time / target-size sliders;
 *       target-animation cycle button; preset buttons (PvP / Всё / Минимум),</li>
 *   <li>bottom: scrollable checkbox list of every tracked entity type with
 *       "Выбрать все" / "Снять все" buttons.</li>
 * </ul>
 *
 * <p>Every change is written to {@code config/trajectory-prediction.json}
 * (toggle/checkbox/preset changes immediately, slider drags on mouse
 * release, and always once more when the screen closes).</p>
 */
public class TrajectoryScreen extends Screen {
	// --- Colors of the GUI itself ---
	private static final int COLOR_PANEL = 0xF214181F;
	private static final int COLOR_PANEL_BORDER = 0xFF3A4250;
	private static final int COLOR_HEADER = 0xFF1C222C;
	private static final int COLOR_ACCENT = 0xFF33CCFF;
	private static final int COLOR_TEXT = 0xFFE8ECF1;
	private static final int COLOR_TEXT_DIM = 0xFF9AA3AD;
	private static final int COLOR_TEXT_ACCENT = 0xFF8FD8FF;
	private static final int COLOR_LIST_BG = 0xFF12161D;
	private static final int COLOR_TRACK = 0xFF2A3038;
	private static final int COLOR_THUMB = 0xFF5B6675;

	private static final int ROW_H = 18;
	private static final int[] PALETTE = {
			0xFFFFFFFF, 0xFFC0C0C0, 0xFF808080, 0xFF000000,
			0xFFFF0000, 0xFFFF8000, 0xFFFFFF00, 0xFF00FF00,
			0xFF00FFFF, 0xFF0066FF, 0xFF8000FF, 0xFFFF00FF
	};

	/** The three configurable colors, each fully described by one ARGB int. */
	private enum ColorSlot {
		OWN("Свои траектории"),
		OTHER("Траектории других игроков"),
		HIT("Подсветка попадания");

		final String label;

		ColorSlot(String label) {
			this.label = label;
		}
	}

	private final TrajectoryConfig config;
	private boolean built = false;

	// --- Layout (filled by computeLayout) ---
	private int panelX, panelY, panelW, panelH;
	private int leftX, leftW, rightX, rightW;
	private int togglesY;
	private int colorsY;
	private int slidersY;
	private int animationY;
	private int presetsY;
	private int listX, listY, listW, listH;
	private int listTitleY;
	private int entityScroll;

	// --- Widgets ---
	private ToggleSwitchWidget masterToggle;
	private final List<String> toggleLabels = new ArrayList<>();
	private final List<ToggleSwitchWidget> toggles = new ArrayList<>();
	private ModSliderWidget lineWidthSlider;
	private ModSliderWidget flightTimeSlider;
	private ModSliderWidget targetSizeSlider;
	private ButtonWidget animationButton;
	private ButtonWidget presetPvpButton;
	private ButtonWidget presetAllButton;
	private ButtonWidget presetNoneButton;
	private ButtonWidget selectAllButton;
	private ButtonWidget selectNoneButton;
	private ButtonWidget doneButton;
	private final List<ModCheckBoxWidget> entityCheckboxes = new ArrayList<>();

	// --- Color picker popup state ---
	private ColorSlot editingSlot;
	private float pickerHue;
	private float pickerSaturation;
	private float pickerValue;
	private float pickerAlpha;
	private int dragMode; // 0 none, 1 SV box, 2 hue bar, 3 alpha bar
	private boolean pickingEye;

	// Picker geometry, recomputed from the window size every frame it is drawn.
	private int pickX, pickY, pickW, pickH;
	private int svX, svY, svW, svH;
	private int hueX, hueY, hueW, hueH;
	private int alphaX, alphaY, alphaW, alphaH;
	private int paletteX, paletteY;
	private int eyeBtnX, eyeBtnY, eyeBtnW, eyeBtnH;
	private int pickCloseBtnX, pickCloseBtnY, pickCloseBtnW, pickCloseBtnH;

	public TrajectoryScreen(TrajectoryConfig config) {
		super(Text.literal("Trajectory Prediction"));
		this.config = config;
	}

	// =====================================================================
	// Init / layout
	// =====================================================================

	@Override
	protected void init() {
		super.init();
		computeLayout();
		this.config.ensureAllTypesPresent();
		if (!this.built) {
			buildWidgets();
			this.built = true;
		}
		positionWidgets();
		updateEntityListPositions();
	}

	private void computeLayout() {
		this.panelW = Math.min(512, Math.max(320, this.width - 16));
		this.panelH = Math.min(392, Math.max(300, this.height - 16));
		this.panelX = (this.width - this.panelW) / 2;
		this.panelY = (this.height - this.panelH) / 2;

		this.leftX = this.panelX + 14;
		this.leftW = (this.panelW * 42) / 100;
		this.rightX = this.leftX + this.leftW + 16;
		this.rightW = this.panelX + this.panelW - 14 - this.rightX;

		this.togglesY = this.panelY + 38;
		this.colorsY = this.panelY + 38;
		this.slidersY = this.colorsY + 18 + 3 * 18 + 10;
		this.animationY = this.slidersY + 3 * 24 + 4;
		this.presetsY = this.animationY + 24;

		this.listTitleY = this.panelY + this.panelH - 146;
		this.listX = this.panelX + 14;
		this.listW = this.panelW - 28 - 10;
		this.listY = this.listTitleY + 20;
		this.listH = (this.panelY + this.panelH - 30) - this.listY;
	}

	private void buildWidgets() {
		// Master toggle (header, top-right).
		this.masterToggle = new ToggleSwitchWidget(0, 0, 38, 18, this.config.enabled, value -> {
			this.config.enabled = value;
			this.config.save();
		});
		addDrawableChild(this.masterToggle);

		// Left-column feature toggles.
		addToggle("Свои траектории", this.config.showOwnTrajectories, v -> this.config.showOwnTrajectories = v);
		addToggle("Траектории других игроков", this.config.showOtherTrajectories, v -> this.config.showOtherTrajectories = v);
		addToggle("Предпросмотр в руке", this.config.handPreview, v -> this.config.handPreview = v);
		addToggle("Летящие сущности", this.config.flyingEntities, v -> this.config.flyingEntities = v);
		addToggle("Сквозь стены (Through Walls)", this.config.throughWalls, v -> this.config.throughWalls = v);
		addToggle("Таймер до приземления", this.config.showTimer, v -> this.config.showTimer = v);
		addToggle("Подсветка хитбоксов", this.config.showHitboxHighlight, v -> this.config.showHitboxHighlight = v);
		addToggle("Мишень 1×1 блок", this.config.showTarget, v -> this.config.showTarget = v);

		// Right-column sliders. Setters only update fields; saving happens on
		// mouse release / screen close to avoid hammering the disk while dragging.
		this.lineWidthSlider = new ModSliderWidget(0, 0, 180, 20, "Толщина линии", 1.0, 6.0,
				this.config.lineWidth,
				v -> this.config.lineWidth = v.floatValue(),
				v -> String.format(Locale.ROOT, "%.1f", v));
		addDrawableChild(this.lineWidthSlider);

		this.flightTimeSlider = new ModSliderWidget(0, 0, 180, 20, "Время полёта", 2.0, 12.0,
				this.config.maxFlightTicks / 20.0,
				v -> this.config.maxFlightTicks = Math.round(v.floatValue() * 20.0F),
				v -> String.format(Locale.ROOT, "%.1f с", v));
		addDrawableChild(this.flightTimeSlider);

		this.targetSizeSlider = new ModSliderWidget(0, 0, 180, 20, "Размер мишени", 0.5, 1.5,
				this.config.targetSize,
				v -> this.config.targetSize = v.floatValue(),
				v -> String.format(Locale.ROOT, "%.2f", v));
		addDrawableChild(this.targetSizeSlider);

		// Target animation cycle button.
		this.animationButton = ButtonWidget.builder(Text.literal(animationButtonLabel()), button -> {
			this.config.setTargetAnimation(this.config.getTargetAnimation().next());
			button.setMessage(Text.literal(animationButtonLabel()));
			this.config.save();
		}).position(0, 0).size(180, 20).build();
		addDrawableChild(this.animationButton);

		// Preset buttons.
		this.presetPvpButton = ButtonWidget.builder(Text.literal("Пресет: PvP"), button -> {
			this.config.applyPresetPvp();
			refreshEntityCheckboxes();
			this.config.save();
		}).position(0, 0).size(70, 20).build();
		addDrawableChild(this.presetPvpButton);

		this.presetAllButton = ButtonWidget.builder(Text.literal("Пресет: Всё"), button -> {
			this.config.applyPresetAll();
			refreshEntityCheckboxes();
			this.config.save();
		}).position(0, 0).size(70, 20).build();
		addDrawableChild(this.presetAllButton);

		this.presetNoneButton = ButtonWidget.builder(Text.literal("Пресет: Нет"), button -> {
			this.config.applyPresetNone();
			refreshEntityCheckboxes();
			this.config.save();
		}).position(0, 0).size(70, 20).build();
		addDrawableChild(this.presetNoneButton);

		// Entity list buttons.
		this.selectAllButton = ButtonWidget.builder(Text.literal("Выбрать все"), button -> {
			this.config.applyPresetAll();
			refreshEntityCheckboxes();
			this.config.save();
		}).position(0, 0).size(100, 18).build();
		addDrawableChild(this.selectAllButton);

		this.selectNoneButton = ButtonWidget.builder(Text.literal("Снять все"), button -> {
			this.config.applyPresetNone();
			refreshEntityCheckboxes();
			this.config.save();
		}).position(0, 0).size(100, 18).build();
		addDrawableChild(this.selectNoneButton);

		// Entity checkboxes.
		for (TrackedType type : TrackedType.values()) {
			ModCheckBoxWidget checkbox = new ModCheckBoxWidget(0, 0, Math.max(120, this.listW - 4), ROW_H,
					type.displayNameRu(), type.displayNameEn(),
					this.config.isTypeEnabled(type),
					value -> {
						this.config.setTypeEnabled(type, value);
						this.config.save();
					});
			this.entityCheckboxes.add(checkbox);
			addDrawableChild(checkbox);
		}

		// Done button (footer, bottom-right).
		this.doneButton = ButtonWidget.builder(Text.literal("Готово"), button -> {
			this.config.save();
			this.close();
		}).position(0, 0).size(90, 20).build();
		addDrawableChild(this.doneButton);
	}

	private void addToggle(String label, boolean initial, java.util.function.Consumer<Boolean> setter) {
		this.toggleLabels.add(label);
		ToggleSwitchWidget toggle = new ToggleSwitchWidget(0, 0, 36, 16, initial, value -> {
			setter.accept(value);
			this.config.save();
		});
		this.toggles.add(toggle);
		addDrawableChild(toggle);
	}

	private void positionWidgets() {
		// Header master toggle.
		this.masterToggle.setX(this.panelX + this.panelW - 14 - 38);
		this.masterToggle.setY(this.panelY + 6);

		// Left-column toggles sit at the right edge of their label row.
		for (int i = 0; i < this.toggles.size(); i++) {
			ToggleSwitchWidget toggle = this.toggles.get(i);
			toggle.setX(this.leftX + this.leftW - 36);
			toggle.setY(this.togglesY + i * 20 + 1);
		}

		// Right column.
		this.lineWidthSlider.setX(this.rightX);
		this.lineWidthSlider.setY(this.slidersY);
		this.lineWidthSlider.setWidth(this.rightW);
		this.flightTimeSlider.setX(this.rightX);
		this.flightTimeSlider.setY(this.slidersY + 24);
		this.flightTimeSlider.setWidth(this.rightW);
		this.targetSizeSlider.setX(this.rightX);
		this.targetSizeSlider.setY(this.slidersY + 48);
		this.targetSizeSlider.setWidth(this.rightW);

		this.animationButton.setX(this.rightX);
		this.animationButton.setY(this.animationY);
		this.animationButton.setWidth(this.rightW);

		int presetGap = 6;
		int presetW = (this.rightW - presetGap * 2) / 3;
		this.presetPvpButton.setX(this.rightX);
		this.presetPvpButton.setY(this.presetsY);
		this.presetPvpButton.setWidth(presetW);
		this.presetAllButton.setX(this.rightX + presetW + presetGap);
		this.presetAllButton.setY(this.presetsY);
		this.presetAllButton.setWidth(presetW);
		this.presetNoneButton.setX(this.rightX + (presetW + presetGap) * 2);
		this.presetNoneButton.setY(this.presetsY);
		this.presetNoneButton.setWidth(this.rightW - (presetW + presetGap) * 2);

		// Entity-section buttons, right-aligned on the title row.
		this.selectNoneButton.setX(this.panelX + this.panelW - 14 - 100);
		this.selectNoneButton.setY(this.listTitleY);
		this.selectAllButton.setX(this.panelX + this.panelW - 14 - 100 - 6 - 100);
		this.selectAllButton.setY(this.listTitleY);

		// Done button in the footer.
		this.doneButton.setX(this.panelX + this.panelW - 14 - 90);
		this.doneButton.setY(this.panelY + this.panelH - 24);
	}

	private String animationButtonLabel() {
		return "Анимация цели: " + this.config.getTargetAnimation().displayName();
	}

	private void refreshEntityCheckboxes() {
		TrackedType[] types = TrackedType.values();
		for (int i = 0; i < this.entityCheckboxes.size(); i++) {
			this.entityCheckboxes.get(i).setCheckedSilently(this.config.isTypeEnabled(types[i]));
		}
	}

	private void updateEntityListPositions() {
		int totalHeight = TrackedType.values().length * ROW_H;
		int maxScroll = Math.max(0, totalHeight - this.listH);
		this.entityScroll = clamp(this.entityScroll, 0, maxScroll);
		for (int i = 0; i < this.entityCheckboxes.size(); i++) {
			ModCheckBoxWidget checkbox = this.entityCheckboxes.get(i);
			int rowY = this.listY + i * ROW_H - this.entityScroll;
			checkbox.setDimensionsAndPosition(this.listX + 4, rowY, this.listW - 8, ROW_H);
			checkbox.setRowVisible(rowY >= this.listY && rowY + ROW_H <= this.listY + this.listH);
		}
	}

	// =====================================================================
	// Rendering
	// =====================================================================

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		// Dimmed backdrop + gradient (manual, no renderBackground dependency).
		context.fillGradient(0, 0, this.width, this.height, 0xC010141B, 0xE0080B10);

		TextRenderer textRenderer = textRenderer();

		// Panel + header.
		roundedRect(context, this.panelX, this.panelY, this.panelW, this.panelH, 6, COLOR_PANEL);
		context.drawBorder(this.panelX, this.panelY, this.panelW, this.panelH, COLOR_PANEL_BORDER);
		context.fill(this.panelX + 1, this.panelY + 1, this.panelX + this.panelW - 1, this.panelY + 30, COLOR_HEADER);
		context.drawText(textRenderer, "Trajectory Prediction", this.panelX + 14, this.panelY + 8, COLOR_TEXT_ACCENT, true);
		context.drawText(textRenderer, "Мод:", this.panelX + this.panelW - 14 - 38 - 6 - textRenderer.getWidth("Мод:"),
				this.panelY + 10, COLOR_TEXT, false);

		// Left column: section title + toggle labels.
		context.drawText(textRenderer, "Отображение", this.leftX, this.panelY + 36 - 12, COLOR_TEXT_ACCENT, false);
		for (int i = 0; i < this.toggles.size(); i++) {
			context.drawText(textRenderer, this.toggleLabels.get(i),
					this.leftX, this.togglesY + i * 20 + 5, COLOR_TEXT, false);
		}

		// Left column info box under the toggles.
		int infoY = this.togglesY + this.toggles.size() * 20 + 10;
		String[] infoLines = {
				"Предпросмотр в руке: жемчуг, лук, арбалет,",
				"трезубец, снежки, зелья, заряд ветра, удочка.",
				"Быстрый тумблер (]): " + (TrajectoryClient.isQuickDisabled() ? "ВЫКЛ" : "ВКЛ")
		};
		for (int i = 0; i < infoLines.length; i++) {
			context.drawText(textRenderer, infoLines[i], this.leftX, infoY + i * 11,
					i == infoLines.length - 1 ? COLOR_TEXT_ACCENT : COLOR_TEXT_DIM, false);
		}

		// Right column: color rows.
		context.drawText(textRenderer, "Цвета (клик — изменить)", this.rightX, this.colorsY - 12, COLOR_TEXT_ACCENT, false);
		ColorSlot[] slots = ColorSlot.values();
		for (int i = 0; i < slots.length; i++) {
			int rowY = colorRowY(i);
			int argb = getColor(slots[i]);
			context.drawText(textRenderer, slots[i].label, this.rightX, rowY + 4, COLOR_TEXT, false);
			int boxX = this.rightX + this.rightW - 58;
			context.fill(boxX, rowY + 1, boxX + 26, rowY + 15, argb);
			context.drawBorder(boxX, rowY + 1, 26, 14, 0xFF8A94A3);
			context.drawText(textRenderer, ColorUtil.toHex(argb), boxX + 30, rowY + 4, COLOR_TEXT_DIM, false);
		}

		// Entity list background + title (checkboxes themselves are widgets).
		context.drawText(textRenderer, "Сущности:", this.listX, this.listTitleY + 5, COLOR_TEXT_ACCENT, false);
		context.fill(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH, COLOR_LIST_BG);
		context.drawBorder(this.listX, this.listY, this.listW, this.listH, COLOR_PANEL_BORDER);

		// Footer hint.
		context.drawText(textRenderer, "\\ — меню · ] — быстрый вкл/выкл · настройки: config/trajectory-prediction.json",
				this.panelX + 14, this.panelY + this.panelH - 18, COLOR_TEXT_DIM, false);

		// All widgets (toggles, sliders, buttons, checkboxes, ...).
		super.render(context, mouseX, mouseY, delta);

		// Entity list scrollbar on top of the widget pass.
		drawEntityScrollbar(context);

		// Color picker popup last, so it floats above everything.
		if (this.editingSlot != null) {
			drawColorPicker(context, mouseX, mouseY);
		}
	}

	private int colorRowY(int index) {
		return this.colorsY + index * 18;
	}

	private void drawEntityScrollbar(DrawContext context) {
		int trackX = this.listX + this.listW + 3;
		context.fill(trackX, this.listY, trackX + 5, this.listY + this.listH, COLOR_TRACK);
		int totalHeight = TrackedType.values().length * ROW_H;
		int maxScroll = Math.max(1, totalHeight - this.listH);
		int thumbHeight = Math.max(14, this.listH * this.listH / Math.max(1, totalHeight));
		int thumbY = this.listY + (this.listH - thumbHeight) * this.entityScroll / maxScroll;
		context.fill(trackX, thumbY, trackX + 5, thumbY + thumbHeight, COLOR_THUMB);
	}

	// =====================================================================
	// Color picker popup
	// =====================================================================

	private void computePickerGeometry() {
		this.pickW = 316;
		this.pickH = 256;
		this.pickX = (this.width - this.pickW) / 2;
		this.pickY = (this.height - this.pickH) / 2;

		this.svX = this.pickX + 14;
		this.svY = this.pickY + 32;
		this.svW = 172;
		this.svH = 122;

		this.hueX = this.svX + this.svW + 10;
		this.hueY = this.svY;
		this.hueW = 18;
		this.hueH = this.svH;

		this.alphaX = this.svX;
		this.alphaY = this.svY + this.svH + 14;
		this.alphaW = this.svW + 10 + this.hueW;
		this.alphaH = 14;

		this.paletteX = this.svX;
		this.paletteY = this.alphaY + this.alphaH + 12;

		this.eyeBtnX = this.svX;
		this.eyeBtnY = this.paletteY + 20;
		this.eyeBtnW = 150;
		this.eyeBtnH = 20;

		this.pickCloseBtnX = this.pickX + this.pickW - 14 - 90;
		this.pickCloseBtnY = this.eyeBtnY;
		this.pickCloseBtnW = 90;
		this.pickCloseBtnH = 20;
	}

	private void drawColorPicker(DrawContext context, int mouseX, int mouseY) {
		computePickerGeometry();
		TextRenderer textRenderer = textRenderer();
		int currentArgb = ColorUtil.hsvToArgb(Math.round(this.pickerAlpha * 255.0F),
				this.pickerHue, this.pickerSaturation, this.pickerValue);

		roundedRect(context, this.pickX, this.pickY, this.pickW, this.pickH, 6, 0xF21B212B);
		context.drawBorder(this.pickX, this.pickY, this.pickW, this.pickH,
				this.pickingEye ? 0xFFFF00FF : COLOR_PANEL_BORDER);
		context.drawText(textRenderer, "Выбор цвета: " + this.editingSlot.label,
				this.pickX + 14, this.pickY + 10, COLOR_TEXT_ACCENT, true);

		// --- Saturation/Value box: vertical fillGradient strips per saturation step ---
		for (int x = 0; x < this.svW; x += 3) {
			float s = (x + 1.5F) / this.svW;
			int top = ColorUtil.hsvToArgb(Math.round(this.pickerAlpha * 255.0F), this.pickerHue, s, 1.0F);
			int bottom = ColorUtil.hsvToArgb(Math.round(this.pickerAlpha * 255.0F), this.pickerHue, s, 0.0F);
			context.fillGradient(this.svX + x, this.svY, this.svX + Math.min(x + 3, this.svW), this.svY + this.svH, top, bottom);
		}
		context.drawBorder(this.svX, this.svY, this.svW, this.svH, 0xAAFFFFFF);
		int selX = this.svX + Math.round(this.pickerSaturation * (this.svW - 1));
		int selY = this.svY + Math.round((1.0F - this.pickerValue) * (this.svH - 1));
		context.fill(selX - 5, selY, selX + 6, selY + 1, 0xFFFFFFFF);
		context.fill(selX, selY - 5, selX + 1, selY + 6, 0xFFFFFFFF);
		context.drawBorder(selX - 4, selY - 4, 9, 9, 0xFF000000);

		// --- Hue bar (vertical rainbow) ---
		for (int y = 0; y < this.hueH; y += 3) {
			float h = (1.0F - (y + 1.5F) / this.hueH) * 360.0F;
			int c = ColorUtil.hsvToArgb(255, h, 1.0F, 1.0F);
			context.fill(this.hueX, this.hueY + y, this.hueX + this.hueW, this.hueY + Math.min(y + 3, this.hueH), c);
		}
		context.drawBorder(this.hueX, this.hueY, this.hueW, this.hueH, 0xAAFFFFFF);
		int hueSelY = this.hueY + Math.round((1.0F - this.pickerHue / 360.0F) * (this.hueH - 1));
		context.fill(this.hueX - 2, hueSelY, this.hueX + this.hueW + 2, hueSelY + 2, 0xFFFFFFFF);

		// --- Preview + readouts ---
		int infoX = this.hueX + this.hueW + 12;
		int infoW = this.pickX + this.pickW - 14 - infoX;
		context.fill(infoX, this.svY, infoX + infoW, this.svY + 42, currentArgb);
		context.drawBorder(infoX, this.svY, infoW, 42, 0xAAFFFFFF);
		context.drawText(textRenderer, ColorUtil.toHex(currentArgb), infoX, this.svY + 48, COLOR_TEXT, false);
		context.drawText(textRenderer, "Alpha: " + Math.round(this.pickerAlpha * 100.0F) + "%",
				infoX, this.svY + 62, COLOR_TEXT, false);
		context.drawText(textRenderer, "H:" + Math.round(this.pickerHue)
				+ " S:" + Math.round(this.pickerSaturation * 100.0F) + "%", infoX, this.svY + 74, COLOR_TEXT_DIM, false);
		context.drawText(textRenderer, "V:" + Math.round(this.pickerValue * 100.0F) + "%",
				infoX, this.svY + 85, COLOR_TEXT_DIM, false);

		// --- Alpha slider over a checkerboard ---
		int checkerA = 0xFF3A414D;
		int checkerB = 0xFF22272F;
		for (int cx = 0; cx < this.alphaW; cx += 8) {
			for (int cy = 0; cy < this.alphaH; cy += 8) {
				context.fill(this.alphaX + cx, this.alphaY + cy,
						this.alphaX + Math.min(cx + 8, this.alphaW), this.alphaY + Math.min(cy + 8, this.alphaH),
						((cx / 8) + (cy / 8)) % 2 == 0 ? checkerA : checkerB);
			}
		}
		int rgbPart = currentArgb & 0x00FFFFFF;
		for (int x = 0; x < this.alphaW; x += 4) {
			float a = (x + 2.0F) / this.alphaW;
			int c = (Math.round(a * 255.0F) << 24) | rgbPart;
			context.fill(this.alphaX + x, this.alphaY, this.alphaX + Math.min(x + 4, this.alphaW), this.alphaY + this.alphaH, c);
		}
		context.drawBorder(this.alphaX, this.alphaY, this.alphaW, this.alphaH, 0xAAFFFFFF);
		int alphaSelX = this.alphaX + Math.round(this.pickerAlpha * (this.alphaW - 1));
		context.fill(alphaSelX, this.alphaY - 2, alphaSelX + 2, this.alphaY + this.alphaH + 2, 0xFFFFFFFF);

		// --- Palette swatches ---
		context.drawText(textRenderer, "Палитра:", this.paletteX, this.paletteY - 9, COLOR_TEXT_DIM, false);
		for (int i = 0; i < PALETTE.length; i++) {
			int swX = this.paletteX + i * 22;
			boolean hovered = mouseX >= swX && mouseX < swX + 19 && mouseY >= this.paletteY && mouseY < this.paletteY + 14;
			context.fill(swX, this.paletteY, swX + 19, this.paletteY + 14, PALETTE[i]);
			context.drawBorder(swX, this.paletteY, 19, 14, hovered ? 0xFFFFFFFF : 0x33000000);
		}

		// --- Eyedropper + close buttons (manual widgets, drawn/handled here) ---
		String eyeLabel = this.pickingEye ? "Кликните по экрану…" : "Пипетка (с экрана)";
		drawFlatButton(context, textRenderer, this.eyeBtnX, this.eyeBtnY, this.eyeBtnW, this.eyeBtnH,
				eyeLabel, this.pickingEye || isHover(mouseX, mouseY, this.eyeBtnX, this.eyeBtnY, this.eyeBtnW, this.eyeBtnH));
		drawFlatButton(context, textRenderer, this.pickCloseBtnX, this.pickCloseBtnY, this.pickCloseBtnW, this.pickCloseBtnH,
				"Готово", isHover(mouseX, mouseY, this.pickCloseBtnX, this.pickCloseBtnY, this.pickCloseBtnW, this.pickCloseBtnH));
	}

	private void drawFlatButton(DrawContext context, TextRenderer textRenderer, int x, int y, int w, int h,
			String label, boolean highlighted) {
		context.fill(x, y, x + w, y + h, highlighted ? 0xFF2C3E55 : 0xFF232A35);
		context.drawBorder(x, y, w, h, highlighted ? COLOR_ACCENT : COLOR_PANEL_BORDER);
		int textX = x + (w - textRenderer.getWidth(label)) / 2;
		context.drawText(textRenderer, label, textX, y + (h - 8) / 2, COLOR_TEXT, false);
	}

	// --- Color slot <-> config mapping ---

	private int getColor(ColorSlot slot) {
		return switch (slot) {
			case OWN -> this.config.ownColor;
			case OTHER -> this.config.otherColor;
			case HIT -> this.config.hitColor;
		};
	}

	private void setColor(ColorSlot slot, int argb) {
		switch (slot) {
			case OWN -> this.config.ownColor = argb;
			case OTHER -> this.config.otherColor = argb;
			case HIT -> this.config.hitColor = argb;
		}
	}

	private void openPicker(ColorSlot slot) {
		this.editingSlot = slot;
		int argb = getColor(slot);
		float[] hsv = ColorUtil.rgbToHsv(argb);
		this.pickerHue = hsv[0];
		this.pickerSaturation = hsv[1];
		this.pickerValue = hsv[2];
		this.pickerAlpha = ColorUtil.alpha(argb) / 255.0F;
		this.dragMode = 0;
		this.pickingEye = false;
	}

	private void closePicker() {
		this.editingSlot = null;
		this.pickingEye = false;
		this.dragMode = 0;
		this.config.save();
	}

	private void applyPickerToConfig() {
		if (this.editingSlot == null) {
			return;
		}
		int argb = ColorUtil.hsvToArgb(Math.round(this.pickerAlpha * 255.0F),
				this.pickerHue, this.pickerSaturation, this.pickerValue);
		setColor(this.editingSlot, argb);
	}

	private void updateSvSelection(int mouseX, int mouseY) {
		this.pickerSaturation = clamp((mouseX - this.svX) / (float) this.svW, 0.0F, 1.0F);
		this.pickerValue = 1.0F - clamp((mouseY - this.svY) / (float) this.svH, 0.0F, 1.0F);
		applyPickerToConfig();
	}

	private void updateHueSelection(int mouseY) {
		float t = 1.0F - clamp((mouseY - this.hueY) / (float) this.hueH, 0.0F, 1.0F);
		this.pickerHue = t * 360.0F;
		applyPickerToConfig();
	}

	private void updateAlphaSelection(int mouseX) {
		this.pickerAlpha = clamp((mouseX - this.alphaX) / (float) this.alphaW, 0.0F, 1.0F);
		applyPickerToConfig();
	}

	/**
	 * Eyedropper: reads the pixel under the cursor from the main framebuffer
	 * (the game + this GUI as currently rendered) and adopts its RGB,
	 * keeping the picker's current alpha.
	 */
	private void pickFromScreen(double mouseX, double mouseY) {
		MinecraftClient client = MinecraftClient.getInstance();
		Framebuffer framebuffer = client.getFramebuffer();
		double scaleX = (double) framebuffer.textureWidth / Math.max(1, client.getWindow().getScaledWidth());
		double scaleY = (double) framebuffer.textureHeight / Math.max(1, client.getWindow().getScaledHeight());
		int px = clamp((int) (mouseX * scaleX), 0, Math.max(0, framebuffer.textureWidth - 1));
		int py = clamp((int) (mouseY * scaleY), 0, Math.max(0, framebuffer.textureHeight - 1));

		ByteBuffer pixels = ByteBuffer.allocateDirect(4);
		framebuffer.beginRead();
		GL11.glReadPixels(px, framebuffer.textureHeight - 1 - py, 1, 1,
				GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
		framebuffer.endRead();

		int r = pixels.get(0) & 0xFF;
		int g = pixels.get(1) & 0xFF;
		int b = pixels.get(2) & 0xFF;
		float[] hsv = ColorUtil.rgbToHsv(ColorUtil.argb(255, r, g, b));
		this.pickerHue = hsv[0];
		this.pickerSaturation = hsv[1];
		this.pickerValue = hsv[2];
		applyPickerToConfig();
	}

	// =====================================================================
	// Mouse / keyboard
	// =====================================================================

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		int mx = (int) mouseX;
		int my = (int) mouseY;

		if (this.editingSlot != null) {
			computePickerGeometry();
			if (this.pickingEye) {
				pickFromScreen(mouseX, mouseY);
				this.pickingEye = false;
				return true;
			}
			if (isHover(mx, my, this.svX, this.svY, this.svW, this.svH)) {
				this.dragMode = 1;
				updateSvSelection(mx, my);
				return true;
			}
			if (isHover(mx, my, this.hueX, this.hueY, this.hueW, this.hueH)) {
				this.dragMode = 2;
				updateHueSelection(my);
				return true;
			}
			if (isHover(mx, my, this.alphaX, this.alphaY, this.alphaW, this.alphaH)) {
				this.dragMode = 3;
				updateAlphaSelection(mx);
				return true;
			}
			for (int i = 0; i < PALETTE.length; i++) {
				int swX = this.paletteX + i * 22;
				if (isHover(mx, my, swX, this.paletteY, 19, 14)) {
					float[] hsv = ColorUtil.rgbToHsv(PALETTE[i]);
					this.pickerHue = hsv[0];
					this.pickerSaturation = hsv[1];
					this.pickerValue = hsv[2];
					applyPickerToConfig();
					return true;
				}
			}
			if (isHover(mx, my, this.eyeBtnX, this.eyeBtnY, this.eyeBtnW, this.eyeBtnH)) {
				this.pickingEye = true;
				return true;
			}
			if (isHover(mx, my, this.pickCloseBtnX, this.pickCloseBtnY, this.pickCloseBtnW, this.pickCloseBtnH)) {
				closePicker();
				return true;
			}
			if (isHover(mx, my, this.pickX, this.pickY, this.pickW, this.pickH)) {
				return true; // consume clicks inside the popup
			}
			closePicker();
			return true;
		}

		// Color rows open the picker.
		ColorSlot[] slots = ColorSlot.values();
		for (int i = 0; i < slots.length; i++) {
			int rowY = colorRowY(i);
			int boxX = this.rightX + this.rightW - 58;
			if (isHover(mx, my, boxX - 4, rowY, 70, 16)) {
				openPicker(slots[i]);
				return true;
			}
		}

		return super.mouseClicked(mouseX, mouseY, button);
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (this.editingSlot != null && this.dragMode != 0) {
			int mx = (int) mouseX;
			int my = (int) mouseY;
			if (this.dragMode == 1) {
				updateSvSelection(mx, my);
			} else if (this.dragMode == 2) {
				updateHueSelection(my);
			} else if (this.dragMode == 3) {
				updateAlphaSelection(mx);
			}
			return true;
		}
		return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		if (this.dragMode != 0) {
			this.dragMode = 0;
			this.config.save();
			return true;
		}
		boolean result = super.mouseReleased(mouseX, mouseY, button);
		// Persist slider positions once the drag is over.
		this.config.save();
		return result;
	}

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		if (this.editingSlot != null && this.pickingEye) {
			pickFromScreen(mouseX, mouseY);
		}
		super.mouseMoved(mouseX, mouseY);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (isHover((int) mouseX, (int) mouseY, this.listX, this.listY, this.listW, this.listH)) {
			int notches = (int) verticalAmount;
			if (notches == 0) {
				notches = verticalAmount > 0 ? 1 : -1;
			}
			this.entityScroll -= notches * ROW_H;
			updateEntityListPositions();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (this.editingSlot != null && keyCode == GLFW.GLFW_KEY_ESCAPE) {
			closePicker();
			return true;
		}
		return super.keyPressed(keyCode, scanCode, modifiers);
	}

	@Override
	public void removed() {
		this.config.save();
		super.removed();
	}

	// =====================================================================
	// Helpers
	// =====================================================================

	private TextRenderer textRenderer() {
		return MinecraftClient.getInstance().textRenderer;
	}

	private static boolean isHover(int mouseX, int mouseY, int x, int y, int w, int h) {
		return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	private static void roundedRect(DrawContext context, int x, int y, int width, int height, int radius, int color) {
		int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
		context.fill(x + r, y, x + width - r, y + height, color);
		context.fill(x, y + r, x + width, y + height - r, color);
		context.fill(x + 1, y + 1, x + r, y + r, color);
		context.fill(x + width - r, y + 1, x + width - 1, y + r, color);
		context.fill(x + 1, y + height - r, x + r, y + height - 1, color);
		context.fill(x + width - r, y + height - r, x + width - 1, y + height - 1, color);
	}
}
