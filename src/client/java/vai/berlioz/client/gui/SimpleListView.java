package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Style;

/**
 * Scrollable list of two-line entries (label and detail) with an optional icon, a selected highlight
 * and a {@link ScrollBar}. Rows are supplied lazily on every layout, render and input event.
 */
final class SimpleListView extends AbstractSpruceWidget {
    /** Padding between the list border and the entries, in GUI units. */
    private static final int INSET = 3;
    /** Height of one entry, in GUI units. */
    private static final int ENTRY_H = 22;
    /** Vertical gap between entries, in GUI units. */
    private static final int ENTRY_GAP = 2;
    /** Pixels scrolled per mouse wheel notch. */
    private static final int SCROLL_STEP = 12;
    /** Height at which row icons are drawn, in GUI units. */
    private static final int ICON_H = 8;

    /** Immutable display data for one entry. */
    static final class Row {
        /** First line, drawn highlighted when selected. */
        private final String label;
        /** Second line, drawn dimmed. */
        private final String detail;
        private final boolean selected;
        /** Optional icon drawn before the label; may be null. */
        private final GuiIcon icon;

        Row(String label, String detail, boolean selected) {
            this(label, detail, selected, null);
        }

        Row(String label, String detail, boolean selected, GuiIcon icon) {
            this.label = label;
            this.detail = detail;
            this.selected = selected;
            this.icon = icon;
        }
    }

    /** Source of the rows, queried on every layout, render and input event. */
    private final Supplier<List<Row>> rows;
    private final ScrollBar bar = new ScrollBar();
    /** Receives the row index on a click (also called first on a double-click). */
    IntConsumer onClick = _ -> { };
    /** Receives the row index on a double-click. */
    IntConsumer onDoubleClick = _ -> { };

    SimpleListView(Position position, int w, int h, Supplier<List<Row>> rows) {
        super(position);
        this.width = w;
        this.height = h;
        this.rows = rows;
    }

    private int rowStride() {
        return ENTRY_H + ENTRY_GAP;
    }

    /** Positions the scroll bar along the right edge for {@code n} rows. */
    private void layoutBar(int n) {
        this.bar.layout(this.getX() + this.getWidth() - 1 - ScrollBar.WIDTH, this.getY() + 1,
                this.getHeight() - 2, this.getHeight() - INSET * 2, Math.max(0, n * rowStride() - ENTRY_GAP));
    }

    /** Width of one entry, excluding insets and the scroll bar. */
    private int entryWidth() {
        return this.getWidth() - INSET * 2 - ScrollBar.RESERVED;
    }

    @Override
    protected boolean onMouseScroll(double mx, double my, double sx, double sy) {
        layoutBar(this.rows.get().size());
        this.bar.wheel(sy, SCROLL_STEP);
        return true;
    }

    @Override
    protected boolean onMouseDrag(MouseButtonEvent event, double dx, double dy) {
        layoutBar(this.rows.get().size());
        return this.bar.drag(event.y());
    }

    @Override
    protected boolean onMouseRelease(MouseButtonEvent event) {
        return this.bar.release();
    }

    /** Handles scroll bar clicks, then maps the click to a row index and fires the row callbacks. */
    @Override
    protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
        int n = this.rows.get().size();
        layoutBar(n);
        if (this.bar.click(event.x(), event.y())) return true;
        int rel = (int) event.y() - (this.getY() + INSET) + this.bar.scroll();
        if (rel < 0) return false;
        int index = rel / rowStride();
        if (index >= n || rel % rowStride() >= ENTRY_H) return false;
        if (event.x() >= this.getX() + INSET + entryWidth()) return false;
        this.onClick.accept(index);
        if (dbl) this.onDoubleClick.accept(index);
        return true;
    }

    /** Draws the frame, scroll bar and visible rows, clipped to the list. Hover is passed to the label text. */
    @Override
    protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        g.fill(x, y, x + w, y + h, GuiStyle.LIST_BG);
        g.fill(x, y, x + w, y + 1, GuiStyle.LIST_BORDER);
        g.fill(x, y + h - 1, x + w, y + h, GuiStyle.LIST_BORDER);
        g.fill(x, y, x + 1, y + h, GuiStyle.LIST_BORDER);
        g.fill(x + w - 1, y, x + w, y + h, GuiStyle.LIST_BORDER);

        List<Row> list = this.rows.get();
        layoutBar(list.size());
        boolean inList = mx >= x && mx < x + w && my >= y && my < y + h;
        this.bar.render(g);
        Font font = Minecraft.getInstance().font;
        Style style = Style.EMPTY.withFont(GuiStyle.font());
        int ew = entryWidth();
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        for (int i = 0; i < list.size(); i++) {
            int ey = y + INSET - this.bar.scroll() + i * rowStride();
            if (ey + ENTRY_H <= y || ey >= y + h) continue;
            Row row = list.get(i);
            int ex = x + INSET;
            g.fill(ex, ey, ex + ew, ey + ENTRY_H, row.selected ? GuiStyle.ENTRY_CURRENT : GuiStyle.ENTRY_BG);
            int labelX = ex + 3;
            if (row.icon != null) {
                row.icon.draw(g, labelX, ey + 2, row.icon.width(), ICON_H);
                labelX += row.icon.width() + 2;
            }
            TextFit.draw(g, font, row.label, style, labelX, ey + 2, ex + ew - 3 - labelX, GuiStyle.TEXT_SCALE,
                    row.selected ? GuiStyle.TEXT_ACCENT : GuiStyle.TEXT, false, inList ? mx : -1, inList ? my : -1);
            TextFit.draw(g, font, row.detail, style, ex + 3, ey + 12, ew - 6, GuiStyle.TEXT_SCALE,
                    GuiStyle.TEXT_DIM, false, -1, -1);
        }
        g.disableScissor();
    }
}
