package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import dev.lambdaurora.spruceui.widget.text.SpruceTextFieldWidget;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/**
 * Modal dialog with a title, a single-line text field and confirm/cancel buttons. The confirm button (and Enter) is
 * enabled only while the stripped text satisfies the validity predicate. Does not close itself: the confirm callback
 * is responsible for changing screen.
 */
final class NameInputScreen extends SpruceScreen {
    /** Panel width, in GUI units. */
    private static final int PANEL_W = 200;
    private static final int PADDING = GuiStyle.PADDING;
    private static final int FIELD_H = 16;
    private static final int BTN_H = 16;
    private static final int GAP = 4;

    private final Screen parent;
    private final Component confirmLabel;
    private final Predicate<String> isValid;
    private final Consumer<String> onConfirm;
    private SpruceTextFieldWidget field;
    private WideButton confirmButton;
    /** Current raw field content (not stripped). */
    private String text;

    /**
     * @param initial   initial field content
     * @param isValid   tested against the stripped text
     * @param onConfirm receives the stripped, valid text
     */
    NameInputScreen(Screen parent, Component title, String initial, Component confirmLabel,
                    Predicate<String> isValid, Consumer<String> onConfirm) {
        super(title);
        this.parent = parent;
        this.text = initial;
        this.confirmLabel = confirmLabel;
        this.isValid = isValid;
        this.onConfirm = onConfirm;
    }

    /**
     * Builds a centered panel holding the accent-colored title line, the focused text field, and side-by-side
     * confirm and cancel buttons; the confirm button state is refreshed from the current text.
     */
    @Override
    protected void init() {
        super.init();
        Font font = Minecraft.getInstance().font;
        int lineH = (int) Math.ceil(font.lineHeight * GuiStyle.TEXT_SCALE) + 1;
        int inner = PANEL_W - PADDING * 2;
        int panelH = PADDING + lineH + GAP + FIELD_H + GAP + BTN_H + PADDING;
        SpruceContainerWidget panel = new SpruceContainerWidget(
                Position.of((this.width - PANEL_W) / 2, (this.height - panelH) / 2), PANEL_W, panelH);
        panel.setBackground(new SimpleColorBackground(GuiStyle.PANEL_BG));
        panel.setBorder(new SimpleBorder(1, GuiStyle.PANEL_BORDER));

        int y = PADDING;
        panel.addChild(new Line(Position.of(panel, PADDING, y), inner, () -> this.title, GuiStyle.TEXT_ACCENT));
        y += lineH + GAP;
        this.field = new FontTextField(Position.of(panel, PADDING, y), inner, FIELD_H, this.title);
        this.field.setText(this.text);
        this.field.setChangedListener(s -> {
            this.text = s;
            updateConfirm();
        });
        panel.addChild(this.field);
        y += FIELD_H + GAP;
        int bw = (inner - GAP) / 2;
        this.confirmButton = new WideButton(Position.of(panel, PADDING, y), bw, BTN_H, this.confirmLabel, this::confirm);
        panel.addChild(this.confirmButton);
        panel.addChild(new WideButton(Position.of(panel, PADDING + bw + GAP, y), bw, BTN_H,
                Component.translatable("berlioz.dialog.cancel"), this::onClose));
        this.addRenderableWidget(panel);
        this.setFocused(panel);
        panel.setFocused(this.field);
        this.field.setFocused(true);
        updateConfirm();
    }

    private void updateConfirm() {
        if (this.confirmButton != null) this.confirmButton.enabled(this.isValid.test(this.text.strip()));
    }

    private void confirm() {
        String name = this.text.strip();
        if (!this.isValid.test(name)) return;
        this.onConfirm.accept(name);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN
                || event.key() == InputConstants.KEY_NUMPADENTER) {
            confirm();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    /** Non-interactive single-line text, truncated to its width by {@link TextFit}. */
    private static final class Line extends AbstractSpruceWidget {
        private final Supplier<Component> text;
        private final int color;

        Line(Position position, int w, Supplier<Component> text, int color) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.text = text;
            this.color = color;
            this.setActive(false);
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            TextFit.draw(g, font, this.text.get().getString(),
                    Style.EMPTY.withFont(GuiStyle.font()), this.getX(), this.getY(),
                    this.getWidth(), GuiStyle.TEXT_SCALE, this.color, false, mx, my);
        }
    }
}
