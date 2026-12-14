package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import net.minecraft.network.chat.Component;

/** Help icon that shows a text tooltip after a hover delay. */
final class HelpIcon extends AbstractSpruceWidget {
    private final Component text;

    HelpIcon(Position position, Component text) {
        super(position);
        this.width = GuiIcon.HELP.width();
        this.height = GuiIcon.HELP.height();
        this.text = text;
    }

    @Override
    protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
        GuiIcon.HELP.draw(g, this.getX(), this.getY(), this.getWidth(), this.getHeight());
        if (HoverTip.inside(mx, my, this.getX(), this.getY(), this.getWidth(), this.getHeight())) {
            HoverTip.show(g, this, "", this.text, mx, my);
        }
    }
}
