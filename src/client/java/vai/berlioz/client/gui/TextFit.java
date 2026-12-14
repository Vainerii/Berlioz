package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;

/** Helpers to draw single-line text that is truncated with an ellipsis, with the full text in a tooltip. */
final class TextFit {
    private static final String ELLIPSIS = "…";

    private TextFit() {}

    /** Returns the text unchanged if it fits {@code maxWidth}, otherwise trimmed and suffixed with an ellipsis. */
    static Component fit(Font font, String text, Style style, int maxWidth) {
        Component full = Component.literal(text).withStyle(style);
        if (font.width(full) <= maxWidth) return full;
        int room = Math.max(0, maxWidth - font.width(Component.literal(ELLIPSIS).withStyle(style)));
        String kept = font.substrByWidth(FormattedText.of(text, style), room).getString().stripTrailing();
        return Component.literal(kept + ELLIPSIS).withStyle(style);
    }

    /**
     * Draws the text at {@code (x, y)} scaled by {@code scale}, truncated to {@code width} GUI units on screen,
     * and shows the full text as a delayed tooltip when it was cut and the mouse is over it.
     *
     * @param width available width in GUI units, before scaling
     * @param mx    mouse x
     * @param my    mouse y
     */
    static void draw(SpruceGuiGraphics g, Font font, String text, Style style, int x, int y, int width,
                     float scale, int color, boolean shadow, int mx, int my) {
        int maxWidth = (int) (width / scale);
        Component shown = TextFit.fit(font, text, style, maxWidth);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(font, shown, 0, 0, color, shadow);
        g.pose().popMatrix();

        boolean cut = font.width(Component.literal(text).withStyle(style)) > maxWidth;
        int height = (int) Math.ceil(font.lineHeight * scale);
        if (cut && mx >= x && mx < x + width && my >= y && my < y + height) {
            HoverTip.show(g, TextFit.class, x + ":" + y + ":" + text, Component.literal(text), mx, my);
        }
    }
}
