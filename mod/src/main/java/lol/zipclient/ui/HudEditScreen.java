package lol.zipclient.ui;

import lol.zipclient.platform.Canvas;
import lol.zipclient.ZipClient;
import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.BaseScreen;
import lol.zipclient.platform.Gfx;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class HudEditScreen extends BaseScreen {
    private static final float SNAP = 4f;
    private final Screen parent;
    private Module dragging;
    private int dragIndex;
    private float offX;
    private float offY;
    private boolean guideX;
    private boolean guideY;
    private final Component hint = Draw.ui("Drag to move  ·  Scroll to resize  ·  Esc when done", Draw.BODY);
    private final Component reset = Draw.ui("Reset layout", Draw.SEMI);
    private final Component done = Draw.ui("Done", Draw.SEMI);
    private final Component empty = Draw.ui("Turn on a module first, then come back to place it.", Draw.BODY);

    public HudEditScreen(Screen parent) {
        super(Component.literal("Zip HUD"));
        this.parent = parent;
    }

    @Override
    protected void background(Canvas g) {
        g.fill(0, 0, width, height, 0x38000000);
    }

    @Override
    protected void draw(Canvas g, int mouseX, int mouseY) {
        Draw.alpha = 1f;
        Theme t = Theme.current();
        if (guideX) g.fill(width / 2, 0, width / 2 + 1, height, 0x66FFFFFF);
        if (guideY) g.fill(0, height / 2, width, height / 2 + 1, 0x66FFFFFF);
        boolean any = false;
        for (int i = 0; i < Modules.ALL.size(); i++) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled() || !m.placeable()) continue;
            any = true;
            if (m.text().isEmpty()) m.refresh(minecraft);
            float[] b = Hud.box(m, i, width, height);
            float x = b[0], y = b[1], w = b[2], h = b[3];
            boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
            Draw.rect(g, x - 2, y - 2, w + 4, h + 4, 5, m == dragging ? 0x38FFFFFF : hover ? 0x2AFFFFFF : 0x18FFFFFF);
            Draw.outline(g, x - 2, y - 2, w + 4, h + 4, 5, m == dragging || hover ? 0xEEFFFFFF : 0x99FFFFFF);
            if (Hud.drawn(m)) {
                Hud.draw(g, m, i, x, y, w, h);
            } else {
                Component name = Draw.ui(m.name, Draw.SEMI);
                Draw.rect(g, x + w / 2f - Draw.width(name) / 2f - 6, y + 3, Draw.width(name) + 12, 14, 7, 0xB0101010);
                Draw.centered(g, name, x + w / 2f, y + 6, 0xFFFFFFFF, 1f, false);
            }
        }
        float bw = Math.max(Draw.width(hint) + 24, 230);
        float bx = width / 2f - bw / 2f;
        float by = height - 58;
        if (t.glass()) Draw.glass(g, bx, by, bw, 46, 12, 0x3A000000, 0x55FFFFFF, true);
        else Draw.rect(g, bx, by, bw, 46, 12, 0xF0262626);
        Draw.centered(g, any ? hint : empty, width / 2f, by + 9, 0xFFE6E6E6, 1f, false);
        button(g, reset, width / 2f - 84, by + 23, 80, mouseX, mouseY);
        button(g, done, width / 2f + 4, by + 23, 80, mouseX, mouseY);
    }

    private void button(Canvas g, Component label, float x, float y, float w, int mx, int my) {
        boolean hover = mx >= x && mx <= x + w && my >= y && my <= y + 16;
        Draw.rect(g, x, y, w, 16, 5, hover ? 0x33FFFFFF : 0x14FFFFFF);
        Draw.outline(g, x, y, w, 16, 5, 0x66FFFFFF);
        Draw.centered(g, label, x + w / 2f, y + 4, 0xFFFFFFFF, 1f, false);
    }

    private boolean inside(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        if (button != 0) return false;
        float by = height - 58;
        if (inside(mx, my, width / 2f - 84, by + 23, 80, 16)) {
            for (Module m : Modules.ALL) {
                m.config().x = -1;
                m.config().y = -1;
                m.config().scale = 1;
            }
            Hud.invalidate();
            return true;
        }
        if (inside(mx, my, width / 2f + 4, by + 23, 80, 16)) {
            onClose();
            return true;
        }
        for (int i = Modules.ALL.size() - 1; i >= 0; i--) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled() || !m.placeable()) continue;
            float[] b = Hud.box(m, i, width, height);
            if (inside(mx, my, b[0] - 2, b[1] - 2, b[2] + 4, b[3] + 4)) {
                dragging = m;
                dragIndex = i;
                offX = (float) mx - b[0];
                offY = (float) my - b[1];
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean onDrag(double mx, double my, double dx, double dy) {
        if (dragging == null) return false;
        float[] b = Hud.box(dragging, dragIndex, width, height);
        float w = b[2], h = b[3];
        float x = (float) mx - offX;
        float y = (float) my - offY;
        x = Math.max(0, Math.min(width - w, x));
        y = Math.max(0, Math.min(height - h, y));
        if (x < SNAP) x = 0;
        if (y < SNAP) y = 0;
        if (width - w - x < SNAP) x = width - w;
        if (height - h - y < SNAP) y = height - h;
        guideX = Math.abs(x + w / 2f - width / 2f) < SNAP;
        guideY = Math.abs(y + h / 2f - height / 2f) < SNAP;
        if (guideX) x = width / 2f - w / 2f;
        if (guideY) y = height / 2f - h / 2f;
        Hud.savePosition(dragging, x, y, w, h, width, height);
        return true;
    }

    @Override
    protected void onRelease() {
        dragging = null;
        guideX = guideY = false;
    }

    @Override
    protected boolean onScroll(double mx, double my, double sy) {
        for (int i = Modules.ALL.size() - 1; i >= 0; i--) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled() || !m.placeable()) continue;
            float[] b = Hud.box(m, i, width, height);
            if (inside(mx, my, b[0] - 2, b[1] - 2, b[2] + 4, b[3] + 4)) {
                float cx = b[0], cy = b[1];
                m.config().scale = Math.round(Math.max(0.5f, Math.min(2.5f, m.config().scale + (float) Math.signum(sy) * 0.1f)) * 10) / 10f;
                Hud.invalidate();
                if (m.config().x >= 0) {
                    float[] nb = Hud.box(m, i, width, height);
                    Hud.savePosition(m, Math.min(cx, width - nb[2]), Math.min(cy, height - nb[3]), nb[2], nb[3], width, height);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public void onClose() {
        ZipClient.config().save();
        Gfx.open(parent);
    }
}
