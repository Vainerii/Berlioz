package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;

/**
 * Vertical scroll bar state and rendering shared by list widgets. The owner calls {@link #layout} before
 * each use, forwards mouse events, and reads {@link #scroll()} as the pixel offset of the content.
 */
final class ScrollBar {
    /** Track and thumb width, in GUI units. */
    static final int WIDTH = 4;
    /** Horizontal space an owner should reserve for the bar (width plus margin), in GUI units. */
    static final int RESERVED = WIDTH + 2;
    /** Minimum thumb height, in GUI units. */
    private static final int MIN_THUMB = 8;
    /** Thumb color, ARGB. */
    private static final int THUMB = 0xff6a6a6a;

    /** Current scroll offset, in pixels. */
    private int scrollPx = 0;
    private boolean dragging = false;
    /** Offset in pixels between the mouse and the thumb top at drag start. */
    private double grab = 0;

    private int trackX;
    private int trackY;
    private int trackH;
    /** Height of the visible content area, in pixels. */
    private int viewH;
    /** Total height of the content, in pixels. */
    private int contentH;

    /**
     * Updates geometry and re-clamps the current scroll to the new range.
     *
     * @param x        left of the track
     * @param y        top of the track
     * @param trackH   height of the track
     * @param viewH    height of the visible content area
     * @param contentH total content height
     */
    void layout(int x, int y, int trackH, int viewH, int contentH) {
        this.trackX = x;
        this.trackY = y;
        this.trackH = Math.max(1, trackH);
        this.viewH = Math.max(1, viewH);
        this.contentH = Math.max(0, contentH);
        this.scrollPx = Math.max(0, Math.min(this.scrollPx, maxScroll()));
    }

    /** Returns the scroll offset in pixels, to subtract from content positions. */
    int scroll() {
        return this.scrollPx;
    }

    /** Scrolls back to the top and cancels any drag. */
    void reset() {
        this.scrollPx = 0;
        this.dragging = false;
    }

    int maxScroll() {
        return Math.max(0, this.contentH - this.viewH);
    }

    /** Scrolls by {@code step} pixels against the wheel direction (scrolling up moves toward the top). */
    void wheel(double amount, int step) {
        setScroll(this.scrollPx - (int) Math.signum(amount) * step);
    }

    /** Scrolls the minimum amount needed to bring the content range {@code [top, bottom]} (pixels) into view. */
    void reveal(int top, int bottom) {
        if (top < this.scrollPx) {
            setScroll(top);
        } else if (bottom > this.scrollPx + this.viewH) {
            setScroll(bottom - this.viewH);
        }
    }

    /**
     * Starts a drag if the point is on the track, and jumps the thumb under the mouse.
     *
     * @return true if the click hit the track
     */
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

    /** Moves the thumb while dragging; returns true if a drag is in progress. */
    boolean drag(double my) {
        if (!this.dragging) return false;
        moveThumbTo(my);
        return true;
    }

    /** Ends any drag; returns true if one was in progress. */
    boolean release() {
        boolean was = this.dragging;
        this.dragging = false;
        return was;
    }

    /** Draws the track and thumb. */
    void render(SpruceGuiGraphics g) {
        g.fill(this.trackX, this.trackY, this.trackX + WIDTH, this.trackY + this.trackH, GuiStyle.LIST_BORDER);
        int thumbY = thumbY();
        g.fill(this.trackX, thumbY, this.trackX + WIDTH, thumbY + thumbH(), THUMB);
    }

    /** Scrolls so the thumb top follows the mouse, keeping the grab offset. */
    private void moveThumbTo(double my) {
        int free = this.trackH - thumbH();
        if (free <= 0) return;
        double ratio = (my - this.grab - this.trackY) / free;
        setScroll((int) Math.round(ratio * maxScroll()));
    }

    private void setScroll(int px) {
        this.scrollPx = Math.max(0, Math.min(maxScroll(), px));
    }

    /** Thumb height proportional to the visible fraction (at least {@link #MIN_THUMB}); full track if no scroll. */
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
