package de.eldin.skytrack.gui;

import com.mojang.blaze3d.platform.InputConstants;
import de.eldin.skytrack.config.SkyTrackConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Move the HUD by dragging, resize it with the mouse wheel. */
public final class HudEditorScreen extends Screen {
    private static final String HINT = "Drag to move  •  Mouse wheel to resize";
    private static final int BAR_W = 300, BAR_H = 34, BUTTON_W = 88, BUTTON_H = 20;

    private final SkyTrackConfig config;
    private final GhostHudOverlay hud;
    private final Screen parent;
    private final Canvas bar = new Canvas("editor");
    private boolean sample = true;

    public HudEditorScreen(SkyTrackConfig config, GhostHudOverlay hud, Screen parent) {
        super(Component.literal("SkyTrack HUD Editor"));
        this.config = config;
        this.hud = hud;
        this.parent = parent;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int barX() {
        return (width - BAR_W) / 2;
    }

    private int barY() {
        return height - BAR_H - 34;
    }

    private int button(double mouseX, double mouseY) {
        for (int i = 0; i < 3; i++) {
            if (RenderUtil.inside(mouseX, mouseY, barX() + 10 + i * (BUTTON_W + 8), barY() + 7, BUTTON_W, BUTTON_H)) return i;
        }
        return -1;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        hud.renderInEditor(g, mouseX, mouseY, sample);

        int pixels = minecraft.getWindow().getGuiScale(), x = barX(), y = barY();
        int hovered = button(mouseX, mouseY);
        bar.begin(x, y, BAR_W, BAR_H + 22, pixels);
        bar.round(x, y, BAR_W, BAR_H, 12, 0xF0141C1E);
        bar.outline(x, y, BAR_W, BAR_H, 12, 0x30FFFFFF);
        String[] labels = {sample ? "Preview: On" : "Preview: Off", "Reset Position", "Done"};
        for (int i = 0; i < labels.length; i++) {
            int bx = x + 10 + i * (BUTTON_W + 8);
            boolean main = i == 2;
            bar.round(bx, y + 7, BUTTON_W, BUTTON_H, 10, main
                    ? (hovered == i ? RenderUtil.COL_ACCENT_BRIGHT : RenderUtil.COL_ACCENT)
                    : (hovered == i ? RenderUtil.COL_CONTROL_HOV : RenderUtil.COL_CONTROL));
            bar.textCenter(labels[i], bx + BUTTON_W / 2f, y + 20.2f, 9, Painter.SEMIBOLD, main ? 0xFF111618 : 0xFFFFFFFF);
        }
        String hint = HINT + "  •  " + Math.round(config.hudScale * 100) + "%";
        float hintW = Painter.width(hint, 9, Painter.SEMIBOLD) + 20;
        bar.round(x + (BAR_W - hintW) / 2, y + BAR_H + 3, hintW, 16, 8, 0xD0141C1E);
        bar.textCenter(hint, x + BAR_W / 2f, y + BAR_H + 14, 9,
                Painter.SEMIBOLD, 0xFFFFFFFF);
        bar.show(g, x * pixels, y * pixels);
    }

    private void close() {
        config.save();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            switch (button(event.x(), event.y())) {
                case 0 -> sample = !sample;
                case 1 -> config.resetHudPosition();
                case 2 -> close();
                default -> {
                    return hud.handleMouseClick(event.x(), event.y(), event.button()) || super.mouseClicked(event, doubleClick);
                }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return hud.handleMouseDrag(event.x(), event.y()) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return hud.handleMouseRelease() || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return hud.handleMouseScroll(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            close();
            return true;
        }
        return super.keyPressed(event);
    }
}
