package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;

final class ScrollBar {
    static final int WIDTH = 4;
    static final int RESERVED = WIDTH + 2;
    private static final int MIN_THUMB = 8;
    private static final int THUMB = 0xff6a6a6a;

    private int scrollPx = 0;
    private boolean dragging = false;
    private double grab = 0;

    private int trackX;
    private int trackY;
    private int trackH;
    private int viewH;
    private int contentH;

    void layout(int x, int y, int trackH, int viewH, int contentH) {
        this.trackX = x;
        this.trackY = y;
        this.trackH = Math.max(1, trackH);
        this.viewH = Math.max(1, viewH);
        this.contentH = Math.max(0, contentH);
        this.scrollPx = Math.max(0, Math.min(this.scrollPx, maxScroll()));
    }

    int scroll() {
        return this.scrollPx;
    }

    void reset() {
        this.scrollPx = 0;
        this.dragging = false;
    }

    int maxScroll() {
        return Math.max(0, this.contentH - this.viewH);
    }

    void wheel(double amount, int step) {
        setScroll(this.scrollPx - (int) Math.signum(amount) * step);
    }

    void reveal(int top, int bottom) {
        if (top < this.scrollPx) {
            setScroll(top);
        } else if (bottom > this.scrollPx + this.viewH) {
            setScroll(bottom - this.viewH);
        }
    }

    boolean click(double mx, double my) {
        if (mx < this.trackX || mx >= this.trackX + WIDTH || my < this.trackY || my >= this.trackY + this.trackH) {
            return false;
        }
        int thumbY = thumbY();
        int thumbH = thumbH();
        this.grab = (my >= thumbY && my < thumbY + thumbH) ? my - thumbY : thumbH / 2.0;
        this.dragging = true;
        moveThumbTo(my);
        return true;
    }

    boolean drag(double my) {
        if (!this.dragging) return false;
        moveThumbTo(my);
        return true;
    }

    boolean release() {
        boolean was = this.dragging;
        this.dragging = false;
        return was;
    }

    void render(SpruceGuiGraphics g) {
        g.fill(this.trackX, this.trackY, this.trackX + WIDTH, this.trackY + this.trackH, GuiStyle.LIST_BORDER);
        int thumbY = thumbY();
        g.fill(this.trackX, thumbY, this.trackX + WIDTH, thumbY + thumbH(), THUMB);
    }

    private void moveThumbTo(double my) {
        int free = this.trackH - thumbH();
        if (free <= 0) return;
        double ratio = (my - this.grab - this.trackY) / free;
        setScroll((int) Math.round(ratio * maxScroll()));
    }

    private void setScroll(int px) {
        this.scrollPx = Math.max(0, Math.min(maxScroll(), px));
    }

    private int thumbH() {
        if (this.contentH <= this.viewH) return this.trackH;
        return Math.max(MIN_THUMB, (int) ((long) this.trackH * this.viewH / this.contentH));
    }

    private int thumbY() {
        int max = maxScroll();
        if (max == 0) return this.trackY;
        return this.trackY + (int) ((long) (this.trackH - thumbH()) * this.scrollPx / max);
    }
}
