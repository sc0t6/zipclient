package lol.zipclient.hud;

import lol.zipclient.Config;
import lol.zipclient.ZipClient;
import lol.zipclient.platform.Canvas;
import lol.zipclient.platform.Gfx;
import lol.zipclient.ui.Draw;
import lol.zipclient.ui.HudEditScreen;
import lol.zipclient.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Hud {
    public static final float PAD_X = 5f;
    public static final float PAD_Y = 3.5f;
    private static final float[] BOX = new float[4];
    private static final Component[] CACHE = new Component[Modules.ALL.size()];
    private static float lastScale;

    private Hud() {
    }

    public static void tick(Minecraft mc) {
        for (Module m : Modules.ALL) {
            if (m.enabled() && m.kind() == Module.Kind.TEXT && !m.perFrame()) m.refresh(mc);
        }
    }

    public static void invalidate() {
        for (Module m : Modules.ALL) m.width = -1;
    }

    public static boolean drawn(Module m) {
        return m.kind() == Module.Kind.TEXT || m.kind() == Module.Kind.CUSTOM;
    }

    public static void render(Canvas g) {
        Minecraft mc = Minecraft.getInstance();
        if (Gfx.hudHidden() || Gfx.debugOpen() || Gfx.screen() instanceof HudEditScreen) return;
        float s = Draw.scale();
        if (s != lastScale) {
            lastScale = s;
            Draw.clearCaches();
            invalidate();
        }
        Draw.cache = true;
        try {
            drawAll(g, mc);
        } finally {
            Draw.cache = false;
        }
    }

    public static void drawAll(Canvas g, Minecraft mc) {
        int sw = g.width();
        int sh = g.height();
        for (int i = 0; i < Modules.ALL.size(); i++) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled() || !drawn(m)) continue;
            if (m.kind() == Module.Kind.TEXT && (m.perFrame() || m.text.isEmpty())) m.refresh(mc);
            float[] b = box(m, i, sw, sh);
            draw(g, m, i, b[0], b[1], b[2], b[3]);
        }
    }

    static Component component(Module m, int index) {
        if (m.width < 0 || CACHE[index] == null) {
            CACHE[index] = Draw.text(m.text, Draw.BODY, m.config().scale);
            m.width = Draw.width(CACHE[index]);
        }
        return CACHE[index];
    }

    public static float[] box(Module m, int index, int sw, int sh) {
        Config.ModuleConfig c = m.config();
        float sc = c.scale;
        float w;
        float h;
        float dx;
        float dy;
        switch (m.kind()) {
            case CUSTOM -> {
                w = m.baseWidth() * sc;
                h = m.baseHeight() * sc;
                dx = 4;
                dy = 4 + stack(index);
            }
            case VANILLA -> {
                float[] nat = m.natural(sw, sh);
                w = nat[2] * sc;
                h = nat[3] * sc;
                dx = nat[0] + nat[2] / 2f - w / 2f;
                dy = nat[1] + nat[3] / 2f - h / 2f;
            }
            default -> {
                component(m, index);
                w = (m.width + (c.background ? PAD_X * 2 : 0)) * sc;
                h = (9 + (c.background ? PAD_Y * 2 : 0)) * sc;
                dx = 4;
                dy = 4 + stack(index);
            }
        }
        float x;
        float y;
        if (c.x < 0 || c.y < 0) {
            x = dx;
            y = dy;
        } else {
            x = c.x * Math.max(0, sw - w);
            y = c.y * Math.max(0, sh - h);
        }
        float s = Draw.scale();
        BOX[0] = Math.round(x * s) / s;
        BOX[1] = Math.round(y * s) / s;
        BOX[2] = w;
        BOX[3] = h;
        return BOX;
    }

    private static float stack(int index) {
        float y = 0;
        for (int i = 0; i < index; i++) {
            Module m = Modules.ALL.get(i);
            if (!m.enabled() || !drawn(m) || m.config().x >= 0 && m.config().y >= 0) continue;
            float sc = m.config().scale;
            if (m.kind() == Module.Kind.CUSTOM) y += m.baseHeight() * sc + 3;
            else y += (9 + (m.config().background ? PAD_Y * 2 : 0)) * sc + 3;
        }
        return y;
    }

    public static void backdrop(Canvas g, Theme t, float x, float y, float w, float h, float sc) {
        float r = 4 * sc;
        if (t.glass()) Draw.glass(g, x, y, w, h, r, t.hudBack(), t.hudEdge(), false);
        else Draw.rect(g, x, y, w, h, r, t.hudBack());
    }

    public static void draw(Canvas g, Module m, int index, float x, float y, float w, float h) {
        Config.ModuleConfig c = m.config();
        float sc = c.scale;
        if (m.kind() == Module.Kind.CUSTOM) {
            m.render(g, x, y, sc);
            return;
        }
        if (c.background) backdrop(g, Theme.current(), x, y, w, h, sc);
        float tx = x + (c.background ? PAD_X * sc : 0);
        float ty = y + (c.background ? PAD_Y * sc : 0);
        Draw.string(g, component(m, index), tx, ty, m.tint(c.color), sc, ZipClient.config().textShadow);
    }

    public static boolean begin(Canvas g, Module m) {
        if (!m.enabled()) return false;
        int sw = g.width();
        int sh = g.height();
        float[] nat = m.natural(sw, sh);
        float[] b = box(m, Modules.ALL.indexOf(m), sw, sh);
        float bx = b[0];
        float by = b[1];
        float sc = m.config().scale;
        g.push();
        g.translate(bx, by);
        g.scale(sc, sc);
        g.translate(-nat[0], -nat[1]);
        return true;
    }

    public static void end(Canvas g) {
        g.pop();
    }

    public static void transform(Canvas g, Module m, Runnable vanilla) {
        boolean moved = begin(g, m);
        try {
            vanilla.run();
        } finally {
            if (moved) end(g);
        }
    }

    public static void savePosition(Module m, float x, float y, float w, float h, int sw, int sh) {
        Config.ModuleConfig c = m.config();
        c.x = sw - w <= 0 ? 0 : Math.max(0, Math.min(1, x / (sw - w)));
        c.y = sh - h <= 0 ? 0 : Math.max(0, Math.min(1, y / (sh - h)));
    }
}
