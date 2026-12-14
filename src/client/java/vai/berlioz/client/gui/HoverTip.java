package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

final class HoverTip {
    private static final long DELAY_MS = 500L;
    private static final long GRACE_MS = 100L;

    private static Object owner;
    private static String part = "";
    private static long since;
    private static long lastSeen;

    private HoverTip() {}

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
