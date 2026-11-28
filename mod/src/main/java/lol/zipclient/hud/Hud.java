package lol.zipclient.hud;

import lol.zipclient.platform.Canvas;
import lol.zipclient.Config;
import lol.zipclient.ZipClient;
import lol.zipclient.ui.Draw;
import lol.zipclient.ui.HudEditScreen;
import lol.zipclient.platform.Gfx;
import lol.zipclient.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Hud {
    public static final float PAD_X = 5f;
    public static final float PAD_Y = 3.5f;
    private static final float[] BOX = new float[4];
    private static Component[] cache = new Component[Modules.ALL.size()];

    private Hud() {
    }

    public static void tick(Minecraft mc) {
        for (Module m : Modules.ALL) {
            if (m.enabled() && !m.perFrame()) m.refresh(mc);
        }
    }

    public static void invalidate() {
        for (Module m : Modules.ALL) m.width = -1;
    }

    public static void render(Canvas g) {
        Minecraft mc = Minecraft.getInstance();
        if (Gfx.hudHidden() || Gfx.debugOpen() || Gfx.screen() instanceof HudEditScreen) return;
        drawAll(g, mc, false);
    }

    public static void drawAll(Canvas g, Minecraft mc, boolean editing) {
        int sw = g.width();
        int sh = g.height();
        for (int i = 0; i < Modules.ALL.size(); i++) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled()) continue;
            if (m.perFrame() || m.text.isEmpty()) m.refresh(mc);
            float[] b = box(m, i, sw, sh);
            draw(g, m, i, b[0], b[1], b[2], b[3]);
        }
    }

    static Component component(Module m, int index) {
        if (m.width < 0 || cache[index] == null) {
            cache[index] = Draw.text(m.text, Draw.BODY);
            m.width = Draw.width(cache[index]);
        }
        return cache[index];
    }

    public static float[] box(Module m, int index, int sw, int sh) {
        Config.ModuleConfig c = m.config();
        component(m, index);
        float sc = c.scale;
        float w = (m.width + (c.background ? PAD_X * 2 : 0)) * sc;
        float h = (9 + (c.background ? PAD_Y * 2 : 0)) * sc;
        float x;
        float y;
        if (c.x < 0 || c.y < 0) {
            x = 4;
            y = 4 + slot(index) * 19;
        } else {
            x = c.x * Math.max(0, sw - w);
            y = c.y * Math.max(0, sh - h);
        }
        BOX[0] = Math.round(x * 2) / 2f;
        BOX[1] = Math.round(y * 2) / 2f;
        BOX[2] = w;
        BOX[3] = h;
        return BOX;
    }

    private static int slot(int index) {
        int n = 0;
        for (int i = 0; i < index; i++) {
            Module m = Modules.ALL.get(i);
            if (m.enabled() && (m.config().x < 0 || m.config().y < 0)) n++;
        }
        return n;
    }

    public static void draw(Canvas g, Module m, int index, float x, float y, float w, float h) {
        Config.ModuleConfig c = m.config();
        Theme t = Theme.current();
        float sc = c.scale;
        if (c.background) {
            float r = 4 * sc;
            if (t.glass()) Draw.glass(g, x, y, w, h, r, t.hudBack(), t.hudEdge(), false);
            else Draw.rect(g, x, y, w, h, r, t.hudBack());
        }
        float tx = x + (c.background ? PAD_X * sc : 0);
        float ty = y + (c.background ? PAD_Y * sc : 0);
        Draw.string(g, component(m, index), tx, ty, m.tint(c.color), sc, ZipClient.config().textShadow);
    }

    public static void savePosition(Module m, float x, float y, float w, float h, int sw, int sh) {
        Config.ModuleConfig c = m.config();
        c.x = sw - w <= 0 ? 0 : Math.max(0, Math.min(1, x / (sw - w)));
        c.y = sh - h <= 0 ? 0 : Math.max(0, Math.min(1, y / (sh - h)));
    }
}
