package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

final class MenuHeader extends AbstractSpruceWidget {
    private static final int PAD = 3;
    private static final int GAP = 4;
    private static final int ICON_INSET = 3;
    static final int HEIGHT = BerliozMenu.BUTTON_SIZE + PAD * 2;
    static final int BELOW = HEIGHT + 2;

    private final Component name;
    private final BerliozMenu.Opener onOpen;

    MenuHeader(Position position, Component name, BerliozMenu.Opener onOpen) {
        super(position);
        this.name = name.copy().withStyle(s -> s.withFont(GuiStyle.FONT));
        this.onOpen = onOpen;
        int textW = (int) Math.ceil(Minecraft.getInstance().font.width(this.name) * GuiStyle.TEXT_SCALE);
        this.width = PAD + BerliozMenu.BUTTON_SIZE + GAP + textW + PAD + 2;
        this.height = HEIGHT;
    }

    private boolean onButton(double mx, double my) {
        int bx = this.getX() + PAD;
        int by = this.getY() + PAD;
        return mx >= bx && mx < bx + BerliozMenu.BUTTON_SIZE && my >= by && my < by + BerliozMenu.BUTTON_SIZE;
    }

    @Override
    protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
        if (!onButton(event.x(), event.y())) return false;
        this.onOpen.open(this.getX(), this.getY() + HEIGHT);
        return true;
    }

    @Override
    protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        g.fill(x, y, x + w, y + h, GuiStyle.PANEL_BG);
        MenuHeader.border(g, x, y, w, h, GuiStyle.PANEL_BORDER);

        int s = BerliozMenu.BUTTON_SIZE;
        int bx = x + PAD;
        int by = y + PAD;
        g.fill(bx, by, bx + s, by + s, onButton(mx, my) ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG);
        MenuHeader.border(g, bx, by, s, s, GuiStyle.BTN_BORDER);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, BerliozMenu.ICON,
                bx + ICON_INSET, by + ICON_INSET, s - ICON_INSET * 2, s - ICON_INSET * 2);

        Font font = Minecraft.getInstance().font;
        g.pose().pushMatrix();
        g.pose().translate(bx + s + GAP, y + (h - font.lineHeight * GuiStyle.TEXT_SCALE) / 2f);
        g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
        g.text(font, this.name, 0, 0, GuiStyle.TEXT, false);
        g.pose().popMatrix();
    }

    private static void border(SpruceGuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
