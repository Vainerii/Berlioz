package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.util.ColorUtil;
import dev.lambdaurora.spruceui.widget.text.SpruceTextFieldWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;

class FontTextField extends SpruceTextFieldWidget {
    private int firstShown = 0;

    FontTextField(Position position, int width, int height, Component title) {
        super(position, width, height, title);
        this.setRenderTextProvider((str, first) -> {
            this.firstShown = first;
            return FontTextField.styled(str).getVisualOrderText();
        });
    }

    private static Component styled(String s) {
        return Component.literal(s).withStyle(style -> style.withFont(GuiStyle.font(1f)));
    }

    @Override
    protected void drawCursor(SpruceGuiGraphics graphics) {
        if (!this.isFocused()) return;
        Font font = Minecraft.getInstance().font;
        int cursorY = this.getY() + this.getHeight() / 2 - 4;
        String text = this.getText();
        if (text.isEmpty()) {
            graphics.shadowedText(font, Component.literal("_"), this.getX() + 4, cursorY, ColorUtil.TEXT_COLOR);
            return;
        }
        this.cursor().sanitize();
        int first = Math.min(this.firstShown, text.length());
        int column = Math.max(first, Math.min(this.cursor().getPosition(), text.length()));
        int cursorX = this.getX() + 4 + font.width(FontTextField.styled(text.substring(first, column)));
        if (column < text.length()) {
            graphics.fill(cursorX - 1, cursorY - 1, cursorX, cursorY + 9, ColorUtil.TEXT_COLOR);
        } else {
            graphics.shadowedText(font, Component.literal("_"), cursorX, cursorY, ColorUtil.TEXT_COLOR);
        }
    }
}
