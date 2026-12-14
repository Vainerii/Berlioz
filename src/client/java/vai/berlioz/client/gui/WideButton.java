package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Flat button widget with a centered label and an optional icon on its right edge. Draws its own
 * background and border, ignores clicks while disabled and shows a delayed {@link HoverTip} tooltip.
 */
final class WideButton extends AbstractSpruceWidget {
    /** Label restyled with the current {@link GuiStyle#font()} at construction time. */
    private final Component label;
    private final GuiIcon icon;
    private final Runnable onClick;
    private boolean enabled = true;
    private Component tooltip;

    WideButton(Position position, int w, int h, Component label, Runnable onClick) {
        this(position, w, h, label, null, onClick);
    }

    /**
     * Creates a button of {@code w} x {@code h} GUI units. If the label is translatable and the language has
     * the key {@code <key>.tip}, that text becomes the default tooltip.
     *
     * @param icon optional icon drawn in a {@code h} x {@code h} square at the right edge; may be null
     */
    WideButton(Position position, int w, int h, Component label, GuiIcon icon, Runnable onClick) {
        super(position);
        this.width = w;
        this.height = h;
        this.label = label.copy().withStyle(s -> s.withFont(GuiStyle.font()));
        if (label.getContents() instanceof TranslatableContents tc && Language.getInstance().has(tc.getKey() + ".tip")) {
            this.tooltip = Component.translatable(tc.getKey() + ".tip");
        }
        this.icon = icon;
        this.onClick = onClick;
    }

    /** Sets the hover tooltip (overrides the automatic {@code .tip} one) and returns this. */
    WideButton tooltip(Component tooltip) {
        this.tooltip = tooltip;
        return this;
    }

    /** Enables or disables the button; a disabled button is dimmed, not hoverable and not clickable. */
    WideButton enabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    @Override
    protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
        if (!this.enabled) return false;
        this.onClick.run();
        return true;
    }

    /**
     * Draws the bordered button (dimmed when disabled, highlighted on hover), the optional icon at the right edge,
     * the label centered in the space left of the icon at {@link GuiStyle#TEXT_SCALE}, and the tooltip on hover.
     */
    @Override
    protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        boolean hovered = this.enabled && mx >= x && mx < x + w && my >= y && my < y + h;

        int bg = !this.enabled ? GuiStyle.PANEL_BG : (hovered ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG);
        g.fill(x, y, x + w, y + h, bg);
        int border = GuiStyle.BTN_BORDER;
        g.fill(x, y, x + w, y + 1, border);
        g.fill(x, y + h - 1, x + w, y + h, border);
        g.fill(x, y, x + 1, y + h, border);
        g.fill(x + w - 1, y, x + w, y + h, border);

        int regionW = w;
        if (this.icon != null) {
            this.icon.draw(g, x + w - h, y, h, h);
            regionW = w - (h + this.icon.width()) / 2;
        }

        Font font = Minecraft.getInstance().font;
        int textW = font.width(this.label);
        float drawX = x + (regionW - textW * GuiStyle.TEXT_SCALE) / 2f;
        float drawY = y + (h - font.lineHeight * GuiStyle.TEXT_SCALE) / 2f;
        g.pose().pushMatrix();
        g.pose().translate(drawX, drawY);
        g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
        g.text(font, this.label, 0, 0, this.enabled ? 0xffffffff : GuiStyle.TEXT_DIM, true);
        g.pose().popMatrix();

        if (this.tooltip != null && HoverTip.inside(mx, my, x, y, w, h)) {
            HoverTip.show(g, this, "", this.tooltip, mx, my);
        }
    }
}
