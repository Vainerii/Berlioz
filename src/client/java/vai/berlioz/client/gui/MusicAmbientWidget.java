package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import dev.lambdaurora.spruceui.widget.text.SpruceTextFieldWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import vai.berlioz.client.music.loader.AmbientZoneData;
import vai.berlioz.client.music.loader.AmbientZoneRef;
import vai.berlioz.client.network.BerliozClientNetwork;
import vai.berlioz.client.worldedit.WorldEditTracker;

/**
 * Ambient zones tab of the music screen.
 * <p>
 * Three columns: left panel with the priority list (only when the player is inside 2+ zones), a search field,
 * the zone list and an "add" button; centre panel with either a welcome text or the zone editor (name, two corners,
 * delete/cancel/save); right panel with the edited zone's playlist. All sizes are in GUI units (px).
 * <p>
 * Editing state lives in {@link ZoneEditState}, owned by the screen. Starting or stopping an edit does not update the
 * widget in place: it calls {@link #onRefresh} and the screen rebuilds a new instance. Actions that would lose unsaved
 * changes go through {@link #discardChangesThen(Runnable)}.
 */
public class MusicAmbientWidget extends SpruceContainerWidget {
    private static final int GAP = 8;
    private static final int CENTER_W = 300;
    private static final int TITLE_H = 20;
    private static final int BACK_H = 16;
    private static final int BTN_H = 18;
    private static final int FIELD_H = 16;
    private static final int ROW_GAP = 4;

    /** Maximum number of visible rows in the priority list; more zones scroll. */
    private static final int PRIORITY_MAX_ROWS = 4;

    /** Compass arrows indexed by 45-degree sector, clockwise from north (-Z). */
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    /** Shows a confirmation dialog supplied by the screen. */
    public interface Confirmer {
        /** Asks the user to confirm; runs {@code onConfirm} only if they accept. */
        void confirm(Component title, Component message, Component confirmLabel, Runnable onConfirm);
    }

    /** Opens the head menu at the given position. */
    public BerliozMenu.Opener onOpenMenu = (_, _) -> { };
    /** Saves the working playlist to a file. */
    public Runnable onSavePlaylist = () -> { };
    /** Loads a playlist file into the working playlist. */
    public Runnable onLoadPlaylist = () -> { };
    /** Sends the zone to the server; returns false when it could not be sent (the editor then stays open). */
    public Predicate<AmbientZoneData> onSave = _ -> true;
    /** Deletes the zone with the given id. */
    public Consumer<UUID> onDelete = _ -> { };
    /** Teleports the player to the given zone. */
    public Consumer<AmbientZoneData> onTp = _ -> { };
    /** Called with the new text whenever the search field changes. */
    public Consumer<String> onSearchChanged = _ -> { };
    /** Adds a track from a non-empty, trimmed url typed in the url field. */
    public Consumer<String> onSubmitUrl = _ -> { };
    /** Empties the working playlist. */
    public Runnable onClearPlaylist = () -> { };
    /** Called after editing started or ended: the screen rebuilds this widget from the state. */
    public Runnable onRefresh = () -> { };
    /** Shows a confirmation dialog; the default runs the action immediately. */
    public Confirmer onConfirm = (_, _, _, action) -> action.run();

    private final ZoneEditState state;
    /** Height in px of a scaled single-line label. */
    private final int labelH;
    /** Number of rows of the priority list (0 = section hidden); fixed at construction. */
    private final int priorityRows;
    private final SpruceTextFieldWidget searchField;
    /** Playlist url field; null unless editing. */
    private SpruceTextFieldWidget urlField;
    /** Save button of the editor; null unless editing. */
    private WideButton saveButton;

    /**
     * Builds the whole tab from the current network and edit state.
     *
     * @param state shared editor state; decides between the editor and the welcome view
     */
    public MusicAmbientWidget(Position position, int width, int height, ZoneEditState state) {
        super(position, width, height);
        this.state = state;
        this.labelH = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);

        int innerSide = GuiStyle.PANEL_WIDTH - GuiStyle.PADDING * 2;
        this.addChild(new MenuHeader(Position.of(this, 0, 0), Component.translatable("berlioz.menu.ambient"),
                (mx, my) -> this.onOpenMenu.open(mx, my)));

        // Left, below menu header = zone priority (in 2+ zones) + search + zone list + new zone
        int leftTop = MenuHeader.BELOW;
        this.addChild(new Panel(Position.of(this, 0, leftTop), GuiStyle.PANEL_WIDTH, height - leftTop));
        this.priorityRows = MusicAmbientWidget.priorityRows(BerliozClientNetwork.getZonesHere().size());
        int searchTop = leftTop + GuiStyle.PADDING;
        if (this.priorityRows > 0) {
            this.addChild(new ScaledLabel(Position.of(this, GuiStyle.PADDING, searchTop), innerSide, false,
                    Component.translatable("berlioz.ambient.priority")));
            int prioTop = searchTop + this.labelH + 2;
            int prioH = PriorityListView.heightFor(this.priorityRows);
            this.addChild(new PriorityListView(Position.of(this, GuiStyle.PADDING, prioTop), innerSide, prioH));
            searchTop = prioTop + prioH + ROW_GAP * 2;
        }
        this.searchField = field(GuiStyle.PADDING, searchTop, innerSide, GuiStyle.URL_FIELD_H,
                Component.translatable("berlioz.ambient.search"));
        this.searchField.setChangedListener(text -> this.onSearchChanged.accept(text));
        int listTop = searchTop + GuiStyle.URL_FIELD_H + ROW_GAP;
        int listH = height - GuiStyle.PADDING - BTN_H - ROW_GAP - listTop;
        this.addChild(new ZoneListView(Position.of(this, GuiStyle.PADDING, listTop), innerSide, listH));
        this.addChild(new WideButton(
                Position.of(this, GuiStyle.PADDING, height - GuiStyle.PADDING - BTN_H), innerSide, BTN_H,
                Component.translatable("berlioz.ambient.add"), this::requestNew));

        buildRightPanel(width - GuiStyle.PANEL_WIDTH, height, innerSide);
        if (state.editing) {
            buildEditor((width - CENTER_W) / 2);
        } else {
            buildWelcome((width - CENTER_W) / 2);
        }
    }

    /** Returns the rows shown by the priority section for {@code n} zones at the player (0 = hidden). */
    static int priorityRows(int n) {
        return n < 2 ? 0 : Math.min(n, PRIORITY_MAX_ROWS);
    }

    int priorityRows() {
        return this.priorityRows;
    }

    /** Sets the search field text; this fires {@link #onSearchChanged}. */
    public void setSearchText(String text) {
        this.searchField.setText(text);
    }

    /**
     * Builds the right panel: the edited zone's playlist with its url field and editor buttons, or a hint to pick
     * a zone when not editing.
     */
    private void buildRightPanel(int rightX, int height, int innerSide) {
        this.addChild(new Panel(Position.of(this, rightX, 0), GuiStyle.PANEL_WIDTH, height));
        this.addChild(new ScaledLabel(Position.of(this, rightX + GuiStyle.PADDING,
                GuiStyle.PADDING + (BACK_H - this.labelH) / 2), innerSide, false,
                Component.translatable("berlioz.ambient.zonePlaylist")));
        int top = GuiStyle.PADDING + BACK_H + ROW_GAP;

        if (!this.state.editing) {
            this.addChild(new WrappedText(Position.of(this, rightX + GuiStyle.PADDING, top + ROW_GAP), innerSide,
                    Component.translatable("berlioz.ambient.pickZone"), GuiStyle.TEXT_DIM));
            return;
        }
        int addBtnY = height - GuiStyle.PADDING - GuiStyle.ADD_BUTTON_H;
        int urlY = addBtnY - 2 - GuiStyle.URL_FIELD_H;
        TrackListWidget trackView = new TrackListWidget(
                Position.of(this, rightX + GuiStyle.PADDING, top), innerSide, urlY - ROW_GAP - top, false);
        trackView.setPlaylist(this.state.working);
        this.addChild(trackView);
        this.urlField = field(rightX + GuiStyle.PADDING, urlY, innerSide, GuiStyle.URL_FIELD_H,
                Component.translatable("berlioz.ambient.url"));
        EditorRow.add(this, rightX + GuiStyle.PADDING, addBtnY, innerSide, GuiStyle.ADD_BUTTON_H,
                this::addTrackFromField, () -> this.onClearPlaylist.run(),
                () -> this.onSavePlaylist.run(), () -> this.onLoadPlaylist.run());
    }

    /** Builds the centre panel shown when no zone is being edited: what zones are, how to make one, and an add button. */
    private void buildWelcome(int centerX) {
        int inner = CENTER_W - GuiStyle.PADDING * 2;
        int cx = centerX + GuiStyle.PADDING;
        int top = TITLE_H + GAP;
        List<WrappedText> texts = List.of(
                new WrappedText(Position.of(this, cx, 0), inner,
                        Component.translatable("berlioz.ambient.welcome.intro"), GuiStyle.TEXT),
                new WrappedText(Position.of(this, cx, 0), inner,
                        Component.translatable("berlioz.ambient.welcome.step1"), GuiStyle.TEXT_DIM),
                new WrappedText(Position.of(this, cx, 0), inner,
                        Component.translatable("berlioz.ambient.welcome.step2"), GuiStyle.TEXT_DIM),
                new WrappedText(Position.of(this, cx, 0), inner,
                        Component.translatable("berlioz.ambient.welcome.step3"), GuiStyle.TEXT_DIM));
        int textH = 0;
        for (WrappedText t : texts) textH += t.getHeight() + ROW_GAP;
        int panelH = GuiStyle.PADDING + textH + ROW_GAP + BTN_H + GuiStyle.PADDING;
        this.addChild(new Panel(Position.of(this, centerX, top), CENTER_W, panelH));

        int y = top + GuiStyle.PADDING;
        for (WrappedText t : texts) {
            this.addChild(new WrappedText(Position.of(this, cx, y), inner, t.text, t.color));
            y += t.getHeight() + ROW_GAP;
        }
        y += ROW_GAP;
        int btnW = inner * 2 / 3;
        int btnX = cx + (inner - btnW) / 2;
        this.addChild(new WideButton(Position.of(this, btnX, y), btnW, BTN_H,
                Component.translatable("berlioz.ambient.add"), this::requestNew));
    }

    /**
     * Builds the centre panel shown while editing: header, name field, two corner blocks, the WorldEdit fill button,
     * then delete / cancel / save. Field edits are written straight back into the {@link ZoneEditState}.
     */
    private void buildEditor(int centerX) {
        int inner = CENTER_W - GuiStyle.PADDING * 2;
        int cx = centerX + GuiStyle.PADDING;
        int top = TITLE_H + GAP;
        int cornerH = this.labelH + 2 + FIELD_H + ROW_GAP + FIELD_H + ROW_GAP * 2;
        int panelH = GuiStyle.PADDING + this.labelH + ROW_GAP * 2 + FIELD_H + ROW_GAP * 2 + cornerH * 2
                + BTN_H + ROW_GAP * 2 + BTN_H + GuiStyle.PADDING;
        this.addChild(new Panel(Position.of(this, centerX, top), CENTER_W, panelH));

        int y = top + GuiStyle.PADDING;
        this.addChild(new LiveLabel(Position.of(this, cx, y), inner, this::headerText, () -> GuiStyle.TEXT_ACCENT)
                .fitted());
        y += this.labelH + ROW_GAP * 2;

        SpruceTextFieldWidget nameField = field(cx, y, inner, FIELD_H, Component.translatable("berlioz.ambient.name"));
        nameField.setText(this.state.name);
        nameField.setChangedListener(s -> {
            this.state.name = s;
            updateSaveButton();
        });
        y += FIELD_H + ROW_GAP * 2;

        SpruceTextFieldWidget[] pos1 = new SpruceTextFieldWidget[3];
        SpruceTextFieldWidget[] pos2 = new SpruceTextFieldWidget[3];
        y = buildCorner(cx, y, inner, Component.translatable("berlioz.ambient.pos1"), pos1, this.state.pos1);
        y = buildCorner(cx, y, inner, Component.translatable("berlioz.ambient.pos2"), pos2, this.state.pos2);


        int weW = inner / 2;
        this.addChild(new WideButton(Position.of(this, cx + (inner - weW) / 2, y), weW, BTN_H,
                Component.translatable("berlioz.ambient.fillWe"), () -> fillFromWorldEdit(pos1, pos2)));
        y += BTN_H + ROW_GAP * 2;

        int actW = (inner - 2 * GAP) / 3;
        this.addChild(new WideButton(Position.of(this, cx, y), actW, BTN_H,
                Component.translatable("berlioz.ambient.delete"), this::requestDelete)
                .enabled(this.state.editId != null));
        this.addChild(new WideButton(Position.of(this, cx + actW + GAP, y), actW, BTN_H,
                Component.translatable("berlioz.ambient.cancel"), this::requestCancel));
        this.saveButton = new WideButton(Position.of(this, cx + (actW + GAP) * 2, y), actW, BTN_H,
                Component.translatable("berlioz.ambient.save"), this::requestSave);
        this.addChild(this.saveButton);
        updateSaveButton();
    }

    /**
     * Adds one corner block: label, x/y/z integer fields and the "set from player" / "set from look" buttons.
     *
     * @param fields output array filled with the three created fields
     * @param values the state strings backing the fields; updated live as the user types
     * @return the y below the block
     */
    private int buildCorner(int x, int startY, int colW, Component label,
                            SpruceTextFieldWidget[] fields, String[] values) {
        int y = startY;
        this.addChild(new ScaledLabel(Position.of(this, x, y), colW, false, label));
        y += this.labelH + 2;

        int fw = (colW - 2 * 2) / 3;
        for (int i = 0; i < 3; i++) {
            int axis = i;
            fields[i] = field(x + (fw + 2) * i, y, fw, FIELD_H, Component.literal("xyz".substring(i, i + 1)), false);
            fields[i].setTextPredicate(MusicAmbientWidget::isIntInput);
            fields[i].setText(values[i]);
            fields[i].setChangedListener(s -> {
                values[axis] = s;
                updateSaveButton();
            });
        }
        y += FIELD_H + ROW_GAP;

        int bw = (colW - GAP) / 2;
        this.addChild(new WideButton(Position.of(this, x, y), bw, FIELD_H,
                Component.translatable("berlioz.ambient.setPlayer"), () -> setFromPlayer(fields)));
        this.addChild(new WideButton(Position.of(this, x + bw + GAP, y), bw, FIELD_H,
                Component.translatable("berlioz.ambient.setLook"), () -> setFromLook(fields)));
        return y + FIELD_H + ROW_GAP * 2;
    }

    private SpruceTextFieldWidget field(int x, int y, int w, int h, Component title) {
        return field(x, y, w, h, title, true);
    }

    /**
     * Adds a text field and, optionally, a {@link Placeholder} showing {@code title} while it is empty and unfocused.
     */
    private SpruceTextFieldWidget field(int x, int y, int w, int h, Component title, boolean placeholder) {
        SpruceTextFieldWidget f = new FontTextField(Position.of(this, x, y), w, h, title);
        this.addChild(f);
        if (placeholder) {
            this.addChild(new Placeholder(Position.of(this, x + 4, y + (h - this.labelH) / 2), w - 8, f, title));
        }
        return f;
    }

    /** Starts a new zone, after confirming if there are unsaved changes. */
    private void requestNew() {
        discardChangesThen(() -> {
            this.state.startNew();
            this.onRefresh.run();
        });
    }

    /** Edits the given zone, after confirming if needed; does nothing if it is already the one being edited. */
    private void requestEdit(AmbientZoneData zone) {
        if (this.state.editing && zone.id().equals(this.state.editId)) return;
        discardChangesThen(() -> {
            this.state.startEdit(zone);
            this.onRefresh.run();
        });
    }

    /** Leaves the editor without saving, after confirming if there are unsaved changes. */
    private void requestCancel() {
        discardChangesThen(() -> {
            this.state.stop();
            this.onRefresh.run();
        });
    }

    /** Deletes the edited zone after an always-shown confirmation; no-op for a zone not yet saved. */
    private void requestDelete() {
        UUID id = this.state.editId;
        if (id == null) return;
        this.onConfirm.confirm(Component.translatable("berlioz.ambient.delete.title"),
                Component.translatable("berlioz.ambient.delete.message", this.state.displayName()),
                Component.translatable("berlioz.ambient.delete"), () -> {
                    this.onDelete.accept(id);
                    this.state.stop();
                    this.onRefresh.run();
                });
    }

    /** Sends the zone through {@link #onSave}; leaves the editor only if the send succeeded. */
    private void requestSave() {
        if (!this.state.canSave()) return;
        if (!this.onSave.test(this.state.toZone())) return;
        this.state.stop();
        this.onRefresh.run();
    }

    /**
     * Runs the action at once if there are no unsaved changes, otherwise only after the user confirms the
     * "unsaved changes" dialog.
     */
    public void discardChangesThen(Runnable action) {
        if (!this.state.isDirty()) {
            action.run();
            return;
        }
        this.onConfirm.confirm(Component.translatable("berlioz.ambient.unsaved.title"),
                Component.translatable("berlioz.ambient.unsaved.message", this.state.displayName()),
                Component.translatable("berlioz.ambient.unsaved.confirm"), action);
    }

    /** Submits the trimmed url field content through {@link #onSubmitUrl} and clears the field; ignores blank text. */
    private void addTrackFromField() {
        String url = this.urlField.getText().trim();
        if (!url.isEmpty()) {
            this.urlField.setText("");
            this.onSubmitUrl.accept(url);
        }
    }

    private void updateSaveButton() {
        if (this.saveButton != null) this.saveButton.enabled(this.state.canSave());
    }

    private Component headerText() {
        return this.state.editId == null && !this.state.hasName()
                ? Component.translatable("berlioz.ambient.newZone")
                : Component.literal(this.state.displayName());
    }

    /** Returns the known zones whose name contains the search text (case-insensitive); all zones if it is blank. */
    private List<AmbientZoneData> visibleZones() {
        String filter = this.searchField.getText().strip().toLowerCase(Locale.ROOT);
        List<AmbientZoneData> out = new ArrayList<>();
        for (AmbientZoneData z : BerliozClientNetwork.getAmbientZones()) {
            if (filter.isEmpty() || z.name().toLowerCase(Locale.ROOT).contains(filter)) out.add(z);
        }
        return out;
    }

    /** Fills a corner with the player's block position; no-op without a player. */
    private static void setFromPlayer(SpruceTextFieldWidget[] fields) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) {
            setCorner(fields, p.getBlockX(), p.getBlockY(), p.getBlockZ());
        }
    }

    /** Max distance (blocks) the "look" target can pick a block from. */
    private static final double LOOK_REACH = 128.0;

    /** Fills a corner with the block the camera is looking at (within {@link #LOOK_REACH}); no-op if none is hit. */
    private static void setFromLook(SpruceTextFieldWidget[] fields) {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        if (camera == null || mc.level == null) {
            return;
        }
        Vec3 eye = camera.getEyePosition(1.0f);
        Vec3 end = eye.add(camera.getViewVector(1.0f).scale(LOOK_REACH));
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, camera));
        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            setCorner(fields, pos.getX(), pos.getY(), pos.getZ());
        }
    }

    /** Fills both corners from the WorldEdit selection; no-op unless both positions are set. */
    private static void fillFromWorldEdit(SpruceTextFieldWidget[] pos1, SpruceTextFieldWidget[] pos2) {
        WorldEditTracker wet = WorldEditTracker.getInstance();
        if (wet.hasFirstPosition() && wet.hasSecondPosition()) {
            setCorner(pos1, wet.getFirstX(), wet.getFirstY(), wet.getFirstZ());
            setCorner(pos2, wet.getSecondX(), wet.getSecondY(), wet.getSecondZ());
        }
    }

    private static void setCorner(SpruceTextFieldWidget[] fields, int x, int y, int z) {
        fields[0].setText(Integer.toString(x));
        fields[1].setText(Integer.toString(y));
        fields[2].setText(Integer.toString(z));
    }

    /** Text predicate for coordinate fields: accepts empty, a lone "-" (typing in progress) or an integer. */
    private static boolean isIntInput(String s) {
        return s.isEmpty() || s.equals("-") || s.matches("-?\\d+");
    }

    /** Returns the compass arrow for a world-space offset (north = -Z, east = +X), rounded to 8 sectors. */
    private static String arrowFor(double dx, double dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        int sector = ((int) Math.round(bearing / 45.0) % 8 + 8) % 8;
        return ARROWS[sector];
    }

    /** Draws a 1 px rectangular outline inside the given bounds. */
    private static void drawBorder(SpruceGuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** Draws text scaled by {@link GuiStyle#TEXT_SCALE} with its top-left at (x, y), without shadow. */
    private static void drawText(SpruceGuiGraphics g, Font font, Component text, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    /** Returns a literal component using the GUI font (see {@link GuiStyle#font()}). */
    private static Component carlito(String s) {
        return Component.literal(s).withStyle(style -> style.withFont(GuiStyle.font()));
    }

    /** Returns a copy of the component with the GUI font applied. */
    private static Component styled(Component c) {
        return c.copy().withStyle(s -> s.withFont(GuiStyle.font()));
    }

    /** Dim hint text drawn over an empty, unfocused text field. Inactive, so clicks reach the field. */
    private static final class Placeholder extends AbstractSpruceWidget {
        private final SpruceTextFieldWidget field;
        private final Component text;

        Placeholder(Position position, int w, SpruceTextFieldWidget field, Component text) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.field = field;
            this.text = styled(text);
            this.setActive(false);  // never takes clicks meant for the field
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            if (!this.field.getText().isEmpty() || this.field.isFocused()) return;
            drawText(g, Minecraft.getInstance().font, this.text, this.getX(), this.getY(), GuiStyle.TEXT_DIM);
        }
    }

    /** Single-line label whose text and color are re-read from suppliers on every frame. */
    private static final class LiveLabel extends AbstractSpruceWidget {
        private final Supplier<Component> text;
        private final Supplier<Integer> color;
        /** When true, the text is drawn through {@link TextFit} (clipped/scrolled to the width) instead of plain. */
        private boolean fitted = false;

        LiveLabel(Position position, int w, Supplier<Component> text, Supplier<Integer> color) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.text = text;
            this.color = color;
            this.setActive(false);
        }

        LiveLabel fitted() {
            this.fitted = true;
            return this;
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            if (this.fitted) {
                TextFit.draw(g, font, this.text.get().getString(), Style.EMPTY.withFont(GuiStyle.font()),
                        this.getX(), this.getY(), this.getWidth(), GuiStyle.TEXT_SCALE, this.color.get(), false, mx, my);
            } else {
                drawText(g, font, styled(this.text.get()), this.getX(), this.getY(), this.color.get());
            }
        }
    }

    /** Static multi-line text, word-wrapped to the given width at construction; height follows the line count. */
    private static final class WrappedText extends AbstractSpruceWidget {
        private final Component text;
        private final int color;
        private final List<FormattedCharSequence> lines;
        private final int lineH;

        WrappedText(Position position, int w, Component text, int color) {
            super(position);
            Font font = Minecraft.getInstance().font;
            this.width = w;
            this.text = text;
            this.color = color;
            this.lines = font.split(styled(text), (int) (w / GuiStyle.TEXT_SCALE));
            this.lineH = (int) Math.ceil(font.lineHeight * GuiStyle.TEXT_SCALE) + 1;
            this.height = this.lines.size() * this.lineH;
            this.setActive(false);
        }

        /** Draws each pre-wrapped line at {@link GuiStyle#TEXT_SCALE}, stacked from the widget's top edge. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            int y = this.getY();
            for (FormattedCharSequence line : this.lines) {
                g.pose().pushMatrix();
                g.pose().translate(this.getX(), y);
                g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
                g.text(font, line, 0, 0, this.color, false);
                g.pose().popMatrix();
                y += this.lineH;
            }
        }
    }

    /** Filled rectangle with a border, used as a column background. */
    private static final class Panel extends AbstractSpruceWidget {
        Panel(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.PANEL_BG);
            drawBorder(g, x, y, w, h, GuiStyle.PANEL_BORDER);
        }
    }

    /**
     * Static single-line label in the GUI font. Centered labels use the normal text color with shadow; left-aligned
     * ones are dim without shadow.
     */
    private static final class ScaledLabel extends AbstractSpruceWidget {
        private final Component text;
        private final boolean centered;

        ScaledLabel(Position position, int w, boolean centered, Component text) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.centered = centered;
            this.text = styled(text);
        }

        /** Draws the label at {@link GuiStyle#TEXT_SCALE}, horizontally centered in the widget or left-aligned. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            int textW = font.width(this.text);
            int drawX = this.centered
                    ? this.getX() + (int) ((this.getWidth() - textW * GuiStyle.TEXT_SCALE) / 2f)
                    : this.getX();
            g.pose().pushMatrix();
            g.pose().translate(drawX, this.getY());
            g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
            g.text(font, this.text, 0, 0, this.centered ? GuiStyle.TEXT : GuiStyle.TEXT_DIM, this.centered);
            g.pose().popMatrix();
        }
    }

    /**
     * Scrollable list of the (filtered) ambient zones. Each entry shows the name, distance and direction to the
     * zone, and two mini buttons (teleport on top, edit below). Clicking the teleport button calls {@link #onTp};
     * clicking elsewhere on the entry starts editing it.
     */
    private final class ZoneListView extends AbstractSpruceWidget {
        private static final int INSET = 3;
        private static final int ENTRY_H = 28;
        private static final int ENTRY_GAP = 2;
        /** Mini button size in px. */
        private static final int MINI_W = 22;
        private static final int MINI_H = 13;
        /** Scroll distance in px per wheel notch. */
        private static final int SCROLL_STEP = 14;

        private final ScrollBar bar = new ScrollBar();

        ZoneListView(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        private int rowStride() {
            return ENTRY_H + ENTRY_GAP;
        }

        /** Re-lays out the scroll bar for {@code n} entries; called before every use since the list is dynamic. */
        private void layoutBar(int n) {
            int contentH = Math.max(0, n * rowStride() - ENTRY_GAP);
            this.bar.layout(this.getX() + this.getWidth() - 1 - ScrollBar.WIDTH, this.getY() + 1,
                    this.getHeight() - 2, this.getHeight() - INSET * 2, contentH);
        }

        private int entryWidth() {
            return this.getWidth() - INSET * 2 - ScrollBar.RESERVED;
        }

        @Override
        protected boolean onMouseScroll(double mx, double my, double sx, double sy) {
            layoutBar(MusicAmbientWidget.this.visibleZones().size());
            this.bar.wheel(sy, SCROLL_STEP);
            return true;
        }

        @Override
        protected boolean onMouseDrag(MouseButtonEvent event, double dx, double dy) {
            layoutBar(MusicAmbientWidget.this.visibleZones().size());
            return this.bar.drag(event.y());
        }

        @Override
        protected boolean onMouseRelease(MouseButtonEvent event) {
            return this.bar.release();
        }

        /**
         * Handles a click: first the scroll bar, then the entry under the cursor. The teleport mini button (top
         * right of an entry) calls {@code onTp}; any other part of the entry starts editing that zone.
         */
        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            List<AmbientZoneData> zones =MusicAmbientWidget.this.visibleZones();
            layoutBar(zones.size());
            if (this.bar.click(event.x(), event.y())) return true;
            int rel = (int) event.y() - (this.getY() + INSET) + this.bar.scroll();
            if (rel < 0) return false;
            int index = rel / rowStride();
            int within = rel % rowStride();
            if (index >= zones.size() || within >= ENTRY_H) return false;
            AmbientZoneData zone = zones.get(index);
            int btnX = this.getX() + INSET + entryWidth() - MINI_W;
            int mx = (int) event.x();
            if (mx >= btnX && mx < btnX + MINI_W && within < MINI_H) {
                MusicAmbientWidget.this.onTp.accept(zone);
            } else {
                MusicAmbientWidget.this.requestEdit(zone);
            }
            return true;
        }

        /**
         * Draws the list background and border, the scroll bar, then the visible entries clipped to the list
         * bounds (entries fully outside the viewport are skipped).
         */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.LIST_BG);
            drawBorder(g, x, y, w, h, GuiStyle.LIST_BORDER);

            List<AmbientZoneData> zones = MusicAmbientWidget.this.visibleZones();
            layoutBar(zones.size());
            this.bar.render(g);
            LocalPlayer p = Minecraft.getInstance().player;
            Font font = Minecraft.getInstance().font;
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            for (int i = 0; i < zones.size(); i++) {
                int entryY = y + INSET - this.bar.scroll() + i * rowStride();
                if (entryY + ENTRY_H <= y || entryY >= y + h) continue;
                boolean inList = mx >= x && mx < x + w && my >= y && my < y + h;
                drawEntry(g, font, zones.get(i), p, x + INSET, entryY, entryWidth(),
                        inList ? mx : -1, inList ? my : -1);
            }
            g.disableScissor();
        }

        /**
         * Draws one entry at (ex, ey). The distance is to the zone edge ("--" without a player, blank arrow when
         * inside the zone).
         *
         * @param mx mouse x, or -1 when the mouse is outside the list
         * @param my mouse y, or -1 when the mouse is outside the list
         */
        private void drawEntry(SpruceGuiGraphics g, Font font, AmbientZoneData zone, LocalPlayer p,
                               int ex, int ey, int ew, int mx, int my) {
            boolean current = MusicAmbientWidget.this.state.editing
                    && zone.id().equals(MusicAmbientWidget.this.state.editId);
            g.fill(ex, ey, ex + ew, ey + ENTRY_H, current ? GuiStyle.ENTRY_CURRENT : GuiStyle.ENTRY_BG);

            String name = zone.name().isEmpty() ? "?" : zone.name();
            TextFit.draw(g, font, name, Style.EMPTY.withFont(GuiStyle.font()), ex + 2, ey + 2, ew - MINI_W - 4,
                    GuiStyle.TEXT_SCALE, current ? GuiStyle.TEXT_ACCENT : GuiStyle.TEXT, false, mx, my);

            String dist = "--";
            String arrow = "";
            if (p != null) {
                double edge = zone.edgeDistance(p.getX(), p.getY(), p.getZ());
                dist = (int) Math.ceil(edge) + "m";
                if (edge > 0) {
                    arrow = arrowFor(zone.nearestX(p.getX()) - p.getX(), zone.nearestZ(p.getZ()) - p.getZ());
                }
            }
            g.pose().pushMatrix();
            g.pose().translate(ex + 2, ey + 14);
            g.pose().scale(GuiStyle.TEXT_SCALE, GuiStyle.TEXT_SCALE);
            g.text(font, Component.literal(arrow + " "), 0, 0, GuiStyle.TEXT_DIM, false);
            g.pose().popMatrix();
            drawText(g, font, carlito("  " + dist), ex + 2 + 8, ey + 14, GuiStyle.TEXT_DIM);

            int btnX = ex + ew - MINI_W;
            miniButton(g, GuiIcon.TELEPORT, "tp:" + zone.id(), Component.translatable("berlioz.tip.teleport"), btnX, ey, mx, my);
            miniButton(g, GuiIcon.EDIT, "edit:" + zone.id(), Component.translatable("berlioz.tip.editZone"), btnX, ey + MINI_H + 2, mx, my);
        }

        private void miniButton(SpruceGuiGraphics g, GuiIcon icon, String part, Component tip, int bx, int by,
                                int mx, int my) {
            boolean hovered = mx >= bx && mx < bx + MINI_W && my >= by && my < by + MINI_H;
            g.fill(bx, by, bx + MINI_W, by + MINI_H, hovered ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG);
            drawBorder(g, bx, by, MINI_W, MINI_H, GuiStyle.BTN_BORDER);
            icon.draw(g, bx, by, MINI_W, MINI_H);
            if (hovered) HoverTip.show(g, this, part, tip, mx, my);
        }
    }

    /**
     * Scrollable list of the zones at the player's position, in priority order, with up/down arrows per row.
     * Clicking an arrow swaps the row with its neighbour and sends the new order with
     * {@link BerliozClientNetwork#sendZonePriority(List)}; the list itself is read from the network state each frame.
     */
    private static final class PriorityListView extends AbstractSpruceWidget {
        private static final int INSET = 2;
        private static final int ROW_H = 13;
        /** Gap in px between rows (shadows the outer {@code ROW_GAP}). */
        private static final int ROW_GAP = 1;
        /** Arrow button size in px. */
        private static final int ARROW_W = 13;
        private static final int ARROW_H = 11;
        private static final int SCROLL_STEP = ROW_H + ROW_GAP;

        private final ScrollBar bar = new ScrollBar();

        PriorityListView(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        /** Returns the widget height in px needed to show {@code rows} rows. */
        static int heightFor(int rows) {
            return INSET * 2 + rows * (ROW_H + ROW_GAP) - ROW_GAP;
        }

        private void layoutBar(int n) {
            int contentH = Math.max(0, n * (ROW_H + ROW_GAP) - ROW_GAP);
            this.bar.layout(this.getX() + this.getWidth() - 1 - ScrollBar.WIDTH, this.getY() + 1,
                    this.getHeight() - 2, this.getHeight() - INSET * 2, contentH);
        }

        private int rowWidth() {
            return this.getWidth() - INSET * 2 - ScrollBar.RESERVED;
        }

        @Override
        protected boolean onMouseScroll(double mx, double my, double sx, double sy) {
            layoutBar(BerliozClientNetwork.getZonesHere().size());
            this.bar.wheel(sy, SCROLL_STEP);
            return true;
        }

        @Override
        protected boolean onMouseDrag(MouseButtonEvent event, double dx, double dy) {
            layoutBar(BerliozClientNetwork.getZonesHere().size());
            return this.bar.drag(event.y());
        }

        @Override
        protected boolean onMouseRelease(MouseButtonEvent event) {
            return this.bar.release();
        }

        /**
         * Handles a click: first the scroll bar, then the up/down arrows of the row under the cursor. An arrow swaps
         * the row with its neighbour and sends the new order to the server; arrows with no neighbour do nothing.
         */
        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            List<AmbientZoneRef> zones = BerliozClientNetwork.getZonesHere();
            layoutBar(zones.size());
            if (this.bar.click(event.x(), event.y())) return true;
            int rel = (int) event.y() - (this.getY() + INSET) + this.bar.scroll();
            if (rel < 0) return false;
            int index = rel / (ROW_H + ROW_GAP);
            int within = rel % (ROW_H + ROW_GAP);
            if (index >= zones.size() || within >= ROW_H) return false;
            int downX = this.getX() + INSET + rowWidth() - ARROW_W - 1;
            int upX = downX - ARROW_W - 1;
            int mx = (int) event.x();
            int target = -1;
            if (mx >= upX && mx < upX + ARROW_W) target = index - 1;
            if (mx >= downX && mx < downX + ARROW_W) target = index + 1;
            if (target < 0 || target >= zones.size()) return false;
            List<UUID> order = new ArrayList<>();
            for (AmbientZoneRef z : zones) order.add(z.id());
            order.set(target, zones.get(index).id());
            order.set(index, zones.get(target).id());
            BerliozClientNetwork.sendZonePriority(order);
            return true;
        }

        /**
         * Draws the list background, border and scroll bar, then each visible row (clipped to the list): the zone
         * name fitted before the arrows, the up/down arrow buttons, and a tooltip for the hovered arrow.
         */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.LIST_BG);
            drawBorder(g, x, y, w, h, GuiStyle.LIST_BORDER);

            List<AmbientZoneRef> zones = BerliozClientNetwork.getZonesHere();
            layoutBar(zones.size());
            this.bar.render(g);
            Font font = Minecraft.getInstance().font;
            boolean inList = mx >= x && mx < x + w && my >= y && my < y + h;
            int hx = inList ? mx : -1;
            int hy = inList ? my : -1;
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
            for (int i = 0; i < zones.size(); i++) {
                int ry = y + INSET - this.bar.scroll() + i * (ROW_H + ROW_GAP);
                if (ry + ROW_H <= y || ry >= y + h) continue;
                int rx = x + INSET;
                int rw = rowWidth();
                g.fill(rx, ry, rx + rw, ry + ROW_H, GuiStyle.ENTRY_BG);
                int downX = rx + rw - ARROW_W - 1;
                int upX = downX - ARROW_W - 1;
                String name = zones.get(i).name().isEmpty() ? "?" : zones.get(i).name();
                TextFit.draw(g, font, name, Style.EMPTY.withFont(GuiStyle.font()), rx + 2, ry + 3, upX - rx - 4,
                        GuiStyle.TEXT_SCALE, GuiStyle.TEXT, false, hx, hy);
                arrow(g, GuiIcon.MOVE_UP, upX, ry + 1, i > 0, hx, hy);
                arrow(g, GuiIcon.MOVE_DOWN, downX, ry + 1, i < zones.size() - 1, hx, hy);
                if (HoverTip.inside(hx, hy, upX, ry + 1, ARROW_W, ARROW_H)) {
                    HoverTip.show(g, this, "up" + i, Component.translatable("berlioz.tip.priorityUp"), hx, hy);
                } else if (HoverTip.inside(hx, hy, downX, ry + 1, ARROW_W, ARROW_H)) {
                    HoverTip.show(g, this, "down" + i, Component.translatable("berlioz.tip.priorityDown"), hx, hy);
                }
            }
            g.disableScissor();
        }

        /** Draws an arrow button; disabled ones (first row up, last row down) are dimmed and have no hover. */
        private static void arrow(SpruceGuiGraphics g, GuiIcon icon, int bx, int by, boolean enabled,
                                  int mx, int my) {
            boolean hovered = enabled && mx >= bx && mx < bx + ARROW_W && my >= by && my < by + ARROW_H;
            g.fill(bx, by, bx + ARROW_W, by + ARROW_H,
                    !enabled ? GuiStyle.PANEL_BG : (hovered ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG));
            drawBorder(g, bx, by, ARROW_W, ARROW_H, GuiStyle.BTN_BORDER);
            icon.draw(g, bx, by, ARROW_W, ARROW_H, enabled ? 0xffffffff : 0x59ffffff);
        }
    }
}
