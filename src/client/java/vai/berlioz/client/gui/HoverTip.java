package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Tooltip with a hover delay for the custom widgets. Tracks, in static state, what is currently hovered and
 * since when; meant to be called every frame from render code on the client thread.
 */
final class HoverTip {
    /** Time the mouse must stay on the same target before the tooltip appears. */
    private static final long DELAY_MS = 500L;
    /** Maximum gap between two frames of hovering before the delay restarts. */
    private static final long GRACE_MS = 100L;

    /** Object that last requested a tooltip. */
    private static Object owner;
    /** Sub-target of the owner (for owners with several hoverable parts). */
    private static String part = "";
    /** Time, in ms, at which the current target started being hovered. */
    private static long since;
    /** Time, in ms, of the last call to {@link #show}. */
    private static long lastSeen;

    private HoverTip() {}

    /**
     * Must be called each frame while the mouse is over a target. Restarts the delay when the owner or part
     * changes or a frame was skipped, and queues the tooltip once {@link #DELAY_MS} has elapsed.
     *
     * @param owner identity of the hovered widget
     * @param part  identifies the hovered sub-area of the owner, empty if there is only one
     */
    static void show(SpruceGuiGraphics g, Object owner, String part, Component text, int mx, int my) {
        long now = Util.getMillis();
        if (owner != HoverTip.owner || !part.equals(HoverTip.part) || now - lastSeen > GRACE_MS) {
            HoverTip.owner = owner;
            HoverTip.part = part;
            since = now;
        }
        lastSeen = now;
        if (now - since >= DELAY_MS) {
            g.vanilla().setTooltipForNextFrame(Minecraft.getInstance().font.split(text, Integer.MAX_VALUE), mx, my);
        }
    }

    static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
