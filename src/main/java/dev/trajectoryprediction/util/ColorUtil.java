package dev.trajectoryprediction.util;

/**
 * Small pure-function helpers for ARGB colors and HSV conversions.
 * Colors everywhere in the mod are stored as a single {@code int} in
 * {@code 0xAARRGGBB} layout (the same layout Minecraft itself uses),
 * which makes the alpha channel trivial to tweak from the color picker.
 */
public final class ColorUtil {
	private ColorUtil() {
	}

	public static int argb(int alpha, int red, int green, int blue) {
		return (clamp255(alpha) << 24) | (clamp255(red) << 16) | (clamp255(green) << 8) | clamp255(blue);
	}

	public static int alpha(int argb) {
		return (argb >>> 24) & 0xFF;
	}

	public static int red(int argb) {
		return (argb >>> 16) & 0xFF;
	}

	public static int green(int argb) {
		return (argb >>> 8) & 0xFF;
	}

	public static int blue(int argb) {
		return argb & 0xFF;
	}

	public static int withAlpha(int argb, int newAlpha) {
		return (clamp255(newAlpha) << 24) | (argb & 0x00FFFFFF);
	}

	public static int withAlpha(int argb, float newAlpha01) {
		return withAlpha(argb, Math.round(clamp01(newAlpha01) * 255.0F));
	}

	/** Returns the color with its RGB part untouched but forced fully opaque. */
	public static int opaque(int argb) {
		return argb | 0xFF000000;
	}

	public static int clamp255(int value) {
		return Math.max(0, Math.min(255, value));
	}

	public static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	public static double clamp01(double value) {
		return Math.max(0.0, Math.min(1.0, value));
	}

	/**
	 * Converts HSV to an ARGB int.
	 *
	 * @param alpha alpha channel 0..255
	 * @param hue   hue in degrees, 0..360 (values outside are wrapped)
	 * @param saturation saturation 0..1
	 * @param value brightness 0..1
	 */
	public static int hsvToArgb(int alpha, float hue, float saturation, float value) {
		float h = ((hue % 360.0F) + 360.0F) % 360.0F;
		float s = clamp01(saturation);
		float v = clamp01(value);

		float c = v * s;
		float x = c * (1.0F - Math.abs((h / 60.0F) % 2.0F - 1.0F));
		float m = v - c;

		float r, g, b;
		if (h < 60.0F) {
			r = c; g = x; b = 0.0F;
		} else if (h < 120.0F) {
			r = x; g = c; b = 0.0F;
		} else if (h < 180.0F) {
			r = 0.0F; g = c; b = x;
		} else if (h < 240.0F) {
			r = 0.0F; g = x; b = c;
		} else if (h < 300.0F) {
			r = x; g = 0.0F; b = c;
		} else {
			r = c; g = 0.0F; b = x;
		}

		return argb(alpha,
				Math.round((r + m) * 255.0F),
				Math.round((g + m) * 255.0F),
				Math.round((b + m) * 255.0F));
	}

	/**
	 * Converts an ARGB color to HSV.
	 *
	 * @return a three element array {@code {hue(0..360), saturation(0..1), value(0..1)}}
	 */
	public static float[] rgbToHsv(int argb) {
		float r = red(argb) / 255.0F;
		float g = green(argb) / 255.0F;
		float b = blue(argb) / 255.0F;

		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;

		float hue;
		if (delta == 0.0F) {
			hue = 0.0F;
		} else if (max == r) {
			hue = 60.0F * (((g - b) / delta) % 6.0F);
		} else if (max == g) {
			hue = 60.0F * (((b - r) / delta) + 2.0F);
		} else {
			hue = 60.0F * (((r - g) / delta) + 4.0F);
		}
		if (hue < 0.0F) {
			hue += 360.0F;
		}

		float saturation = max == 0.0F ? 0.0F : delta / max;
		return new float[]{hue, saturation, max};
	}

	/** Formats the color as {@code #RRGGBB} (alpha is shown separately in the GUI). */
	public static String toHex(int argb) {
		return String.format("#%02X%02X%02X", red(argb), green(argb), blue(argb));
	}
}
