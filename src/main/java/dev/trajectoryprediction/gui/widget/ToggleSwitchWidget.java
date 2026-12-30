package dev.trajectoryprediction.gui.widget;

import java.util.function.Consumer;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.text.Text;

/**
 * A modern iOS-style toggle switch: a rounded pill track with a sliding knob.
 * The knob position is animated towards the current value every frame.
 */
public class ToggleSwitchWidget extends PressableWidget {
	private static final int COLOR_ON = 0xFF2E9E5B;
	private static final int COLOR_ON_HOVER = 0xFF35B567;
	private static final int COLOR_OFF = 0xFF4A5058;
	private static final int COLOR_OFF_HOVER = 0xFF59616B;
	private static final int COLOR_KNOB = 0xFFFFFFFF;
	private static final int COLOR_BORDER = 0x66000000;

	private boolean value;
	private float animation;
	private final Consumer<Boolean> onChange;
	// ClickableWidget's position/size fields are private in 1.21.4; track our own copy.
	private int widgetX;
	private int widgetY;
	private int widgetW;
	private int widgetH;

	public ToggleSwitchWidget(int x, int y, int width, int height, boolean initial, Consumer<Boolean> onChange) {
		super(x, y, width, height, Text.literal(""));
		this.value = initial;
		this.animation = initial ? 1.0F : 0.0F;
		this.onChange = onChange;
		this.widgetX = x;
		this.widgetY = y;
		this.widgetW = width;
		this.widgetH = height;
	}

	// Yarn 1.21.4 signature is setDimensionsAndPosition(width, height, x, y).
	@Override
	public void setDimensionsAndPosition(int width, int height, int x, int y) {
		super.setDimensionsAndPosition(width, height, x, y);
		this.widgetX = x;
		this.widgetY = y;
		this.widgetW = width;
		this.widgetH = height;
	}

	// Keep the render-side copy in sync no matter which setter the screen uses;
	// without this, setX/setY moved only the hitbox while the pill kept
	// rendering at the constructor position (0,0).
	@Override
	public void setX(int x) {
		super.setX(x);
		this.widgetX = x;
	}

	@Override
	public void setY(int y) {
		super.setY(y);
		this.widgetY = y;
	}

	@Override
	public void setWidth(int width) {
		super.setWidth(width);
		this.widgetW = width;
	}

	@Override
	public void setHeight(int height) {
		super.setHeight(height);
		this.widgetH = height;
	}

	@Override
	public void appendClickableNarrations(NarrationMessageBuilder builder) {
		// No narration payload for a plain on/off switch.
	}

	@Override
	public void onPress() {
		this.value = !this.value;
		if (this.onChange != null) {
			this.onChange.accept(this.value);
		}
	}

	public boolean getValue() {
		return this.value;
	}

	/** Changes the value without firing the callback (used when refreshing from config/presets). */
	public void setValueSilently(boolean newValue) {
		this.value = newValue;
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		float target = this.value ? 1.0F : 0.0F;
		this.animation += (target - this.animation) * 0.35F;
		if (Math.abs(target - this.animation) < 0.01F) {
			this.animation = target;
		}

		int trackColor;
		if (this.value) {
			trackColor = this.isHovered() ? COLOR_ON_HOVER : COLOR_ON;
		} else {
			trackColor = this.isHovered() ? COLOR_OFF_HOVER : COLOR_OFF;
		}

		// Pill track.
		roundedRect(context, this.widgetX, this.widgetY, this.widgetW, this.widgetH, this.widgetH / 2, trackColor);
		context.drawBorder(this.widgetX, this.widgetY, this.widgetW, this.widgetH, COLOR_BORDER);

		// Sliding knob.
		int knobSize = this.widgetH - 4;
		int knobMinX = this.widgetX + 2;
		int knobMaxX = this.widgetX + this.widgetW - 2 - knobSize;
		int knobX = knobMinX + Math.round((knobMaxX - knobMinX) * this.animation);
		int knobY = this.widgetY + 2;
		roundedRect(context, knobX, knobY, knobSize, knobSize, knobSize / 2, COLOR_KNOB);
	}

	static void roundedRect(DrawContext context, int x, int y, int width, int height, int radius, int color) {
		int r = Math.max(0, Math.min(radius, Math.min(width, height) / 2));
		context.fill(x + r, y, x + width - r, y + height, color);
		context.fill(x, y + r, x + width, y + height - r, color);
		if (r >= 2) {
			// Corner blocks soften the silhouette without needing a texture.
			context.fill(x + 1, y + 1, x + r, y + r, color);
			context.fill(x + width - r, y + 1, x + width - 1, y + r, color);
			context.fill(x + 1, y + height - r, x + r, y + height - 1, color);
			context.fill(x + width - r, y + height - r, x + width - 1, y + height - 1, color);
		}
	}
}
