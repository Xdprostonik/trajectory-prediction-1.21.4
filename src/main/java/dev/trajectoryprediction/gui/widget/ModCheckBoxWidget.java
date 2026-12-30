package dev.trajectoryprediction.gui.widget;

import java.util.function.Consumer;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.widget.PressableWidget;
import net.minecraft.text.Text;

/**
 * A square checkbox with a checkmark and a two-part label
 * (Russian name in white, English name in grey). Used for the scrollable
 * entity-type list in the settings screen; rows are shown/hidden by the
 * screen depending on the scroll viewport.
 */
public class ModCheckBoxWidget extends PressableWidget {
	private static final int BOX_SIZE = 13;
	private static final int COLOR_BOX = 0xFF1E242E;
	private static final int COLOR_BORDER_OFF = 0xFF6B7280;
	private static final int COLOR_ACCENT = 0xFF2E9E5B;
	private static final int COLOR_LABEL = 0xFFFFFFFF;
	private static final int COLOR_LABEL_EN = 0xFF9AA3AD;

	private boolean checked;
	private final String labelRu;
	private final String labelEn;
	private final Consumer<Boolean> onChange;
	// ClickableWidget's position/size fields are private in 1.21.4; track our own copy.
	private int widgetX;
	private int widgetY;
	private int widgetW;
	private int widgetH;
	/** Rows outside the scroll viewport neither render nor accept clicks. */
	private boolean rowVisible = true;
	/** Visible scroll-list viewport (mouse Y must stay inside to accept clicks). */
	private int viewportTop = Integer.MIN_VALUE;
	private int viewportBottom = Integer.MAX_VALUE;

	public ModCheckBoxWidget(int x, int y, int width, int height, String labelRu, String labelEn,
			boolean initial, Consumer<Boolean> onChange) {
		super(x, y, width, height, Text.literal(labelRu));
		this.labelRu = labelRu;
		this.labelEn = labelEn;
		this.checked = initial;
		this.onChange = onChange;
		this.widgetX = x;
		this.widgetY = y;
		this.widgetW = width;
		this.widgetH = height;
	}

	// Yarn 1.21.4 signature is setDimensionsAndPosition(width, height, x, y).
	// Calling it as (x, y, width, height) silently scrambled the widget's real
	// bounds in ClickableWidget while our own render fields stayed correct -
	// the cause of the phantom top-right clicks and untoggleable checkboxes.
	@Override
	public void setDimensionsAndPosition(int width, int height, int x, int y) {
		super.setDimensionsAndPosition(width, height, x, y);
		this.widgetX = x;
		this.widgetY = y;
		this.widgetW = width;
		this.widgetH = height;
	}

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

	/** Restricts clicks to the visible scroll-list rect (set by the screen). */
	public void setViewportBounds(int top, int bottomExclusive) {
		this.viewportTop = top;
		this.viewportBottom = bottomExclusive;
	}

	@Override
	public void appendClickableNarrations(NarrationMessageBuilder builder) {
		// No narration payload for a plain checkbox row.
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button != 0 || !this.rowVisible) {
			return false;
		}
		// Strictly inside the visible scroll viewport...
		if (mouseY < this.viewportTop || mouseY >= this.viewportBottom) {
			return false;
		}
		// ...and strictly inside this row's own bounds (tracked fields, which
		// mirror the real widget geometry after the setter fixes above).
		if (mouseX < this.widgetX || mouseX >= this.widgetX + this.widgetW
				|| mouseY < this.widgetY || mouseY >= this.widgetY + this.widgetH) {
			return false;
		}
		onPress();
		return true;
	}

	@Override
	public void onPress() {
		this.checked = !this.checked;
		if (this.onChange != null) {
			this.onChange.accept(this.checked);
		}
	}

	public boolean isChecked() {
		return this.checked;
	}

	/** Changes the state without firing the callback (preset refresh). */
	public void setCheckedSilently(boolean value) {
		this.checked = value;
	}

	/** Rows outside the scroll viewport are hidden (not rendered, not clickable). */
	public void setRowVisible(boolean visible) {
		this.rowVisible = visible;
	}

	@Override
	protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
		if (!this.rowVisible) {
			return;
		}
		int boxX = this.widgetX;
		int boxY = this.widgetY + (this.widgetH - BOX_SIZE) / 2;

		context.fill(boxX, boxY, boxX + BOX_SIZE, boxY + BOX_SIZE, COLOR_BOX);
		context.drawBorder(boxX, boxY, BOX_SIZE, BOX_SIZE, this.checked ? COLOR_ACCENT : COLOR_BORDER_OFF);
		if (this.checked) {
			context.fill(boxX + 2, boxY + 2, boxX + BOX_SIZE - 2, boxY + BOX_SIZE - 2, COLOR_ACCENT);
		}

		TextRenderer textRenderer = MinecraftClient.getInstance().textRenderer;
		int textY = this.widgetY + (this.widgetH - 8) / 2;
		if (this.checked) {
			context.drawText(textRenderer, "✓", boxX + 3, boxY + 2, 0xFFFFFFFF, false);
		}
		context.drawText(textRenderer, this.labelRu, boxX + BOX_SIZE + 6, textY, COLOR_LABEL, false);
		if (this.labelEn != null && !this.labelEn.isEmpty()) {
			int enX = boxX + BOX_SIZE + 6 + textRenderer.getWidth(this.labelRu) + 6;
			context.drawText(textRenderer, "· " + this.labelEn, enX, textY, COLOR_LABEL_EN, false);
		}
	}
}
