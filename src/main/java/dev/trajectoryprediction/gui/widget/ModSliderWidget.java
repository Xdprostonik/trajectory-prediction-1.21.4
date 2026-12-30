package dev.trajectoryprediction.gui.widget;

import java.util.function.Consumer;
import java.util.function.DoubleFunction;

import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

/**
 * A labeled slider over an arbitrary real-valued range ({@link SliderWidget}
 * itself works in normalized 0..1 space). The caption shows the current real
 * value formatted by the caller, e.g. {@code "Толщина линии: 2.5"}.
 *
 * <p>Note: the normalized value stays in the inherited {@code value} field of
 * {@link SliderWidget} - this class intentionally does not shadow it.</p>
 */
public class ModSliderWidget extends SliderWidget {
	private final String label;
	private final double min;
	private final double max;
	private final Consumer<Double> setter;
	private final DoubleFunction<String> formatter;
	private boolean ready;

	public ModSliderWidget(int x, int y, int width, int height, String label, double min, double max,
			double initialValue, Consumer<Double> setter, DoubleFunction<String> formatter) {
		super(x, y, width, height, Text.literal(label), toNormalized(initialValue, min, max));
		this.label = label;
		this.min = min;
		this.max = max;
		this.setter = setter;
		this.formatter = formatter;
		this.ready = true;
		updateMessage();
	}

	private static double toNormalized(double value, double min, double max) {
		if (max == min) {
			return 0.0;
		}
		double v = (value - min) / (max - min);
		return Math.max(0.0, Math.min(1.0, v));
	}

	public double getRealValue() {
		return this.min + this.value * (this.max - this.min);
	}

	/** Sets the slider position without firing the setter (used after config reloads). */
	public void setValueSilently(double realValue) {
		double clamped = Math.max(this.min, Math.min(this.max, realValue));
		this.value = toNormalized(clamped, this.min, this.max);
		updateMessage();
	}

	@Override
	protected void applyValue() {
		if (!this.ready) {
			return;
		}
		if (this.setter != null) {
			this.setter.accept(getRealValue());
		}
		updateMessage();
	}

	@Override
	protected void updateMessage() {
		if (!this.ready) {
			// SliderWidget's constructor may call this virtually before our fields are set.
			return;
		}
		setMessage(Text.literal(this.label + ": " + this.formatter.apply(getRealValue())));
	}
}
