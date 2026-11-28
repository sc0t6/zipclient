package lol.zipclient.ui;

import lol.zipclient.platform.Canvas;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import lol.zipclient.Boost;
import lol.zipclient.Config;
import lol.zipclient.ZipClient;
import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.BaseScreen;
import lol.zipclient.platform.Gfx;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public class ZipScreen extends BaseScreen {
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF8EC5FF, 0xFFB7A6FF, 0xFF7CE3A8, 0xFFFFC38A, 0xFFFF9AC1, 0xFFFFE680, 0xFFFF7A7A};
    private static final String[] TITLES = {"Home", "Modules", "Settings"};
    private static final Object[] ICONS = {Draw.ICON_HOME, Draw.ICON_MODULES, Draw.ICON_SETTINGS};
    private static int lastPage = 1;
    private static float panelDX;
    private static float panelDY;

    private record Hit(float x, float y, float w, float h, Runnable action) {
    }

    private interface FloatSetter {
        void set(float value);
    }

    private record Slider(float x, float y, float w, float h, float min, float max, FloatSetter setter) {
    }

    private final Screen parent;
    private final List<Hit> hits = new ArrayList<>();
    private final List<Slider> sliders = new ArrayList<>();
    private final Map<String, Float> anims = new HashMap<>();
    private final Map<String, List<FormattedCharSequence>> wraps = new HashMap<>();
    private int page;
    private Module editing;
    private long opened;
    private long changed;
    private long lastFrame;
    private float dt;
    private float tabX = Float.NaN;
    private float scroll;
    private float scrollTarget;
    private float contentHeight;
    private float viewHeight;
    private float clipTop;
    private float clipBottom;
    private Slider activeSlider;
    private boolean movingPanel;
    private int mouseX;
    private int mouseY;

    public ZipScreen(Screen parent) {
        super(Component.literal("Zip Client"));
        this.parent = parent;
        this.page = lastPage;
    }

    @Override
    protected void init() {
        if (opened == 0) opened = System.nanoTime();
        changed = opened;
    }

    private boolean animated() {
        return ZipClient.config().animations;
    }

    private float anim(String key, boolean on, float speed) {
        float target = on ? 1f : 0f;
        if (!animated()) return target;
        float v = anims.getOrDefault(key, target);
        v += (target - v) * Math.min(1f, dt * speed);
        if (Math.abs(target - v) < 0.002f) v = target;
        anims.put(key, v);
        return v;
    }

    private static float ease(float t) {
        t = Math.max(0, Math.min(1, t));
        float f = 1 - t;
        return 1 - f * f * f;
    }

    private void go(int target) {
        if (target == page && editing == null) return;
        page = target;
        lastPage = target;
        editing = null;
        changed = System.nanoTime();
        scroll = scrollTarget = 0;
    }

    private void edit(Module m) {
        editing = m;
        changed = System.nanoTime();
        scroll = scrollTarget = 0;
    }

    @Override
    protected void background(Canvas g) {
        Theme t = Theme.current();
        if (t.glass() && ZipClient.config().blur) {
            g.blur();
            g.fill(0, 0, width, height, 0x26000000);
        } else {
            g.gradient(0, 0, width, height, 0x55000000, 0x80000000);
        }
    }

    @Override
    protected void draw(Canvas g, int mx, int my) {
        long now = System.nanoTime();
        dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        mouseX = mx;
        mouseY = my;
        hits.clear();
        sliders.clear();
        Theme t = Theme.current();
        float open = animated() ? ease((now - opened) / 2.2e8f) : 1f;
        Draw.alpha = open;

        float pw = Math.max(340, Math.min(width - 40, 580));
        float ph = Math.max(230, Math.min(height - 30, 384));
        float px = Math.round((width - pw) / 2f + panelDX);
        float py = Math.round((height - ph) / 2f + panelDY + (1 - open) * 10);
        float radius = 14;

        if (t.glass()) {
            Draw.shadow(g, px, py, pw, ph, radius, 0x22);
            Draw.rect(g, px, py, pw, ph, radius, 0x2E0C0C0C);
            Draw.glass(g, px, py, pw, ph, radius, t.panel(), t.panelEdge(), true);
        } else {
            Draw.shadow(g, px, py, pw, ph, radius, 0x40);
            Draw.rect(g, px, py, pw, ph, radius, t.panel());
            Draw.outline(g, px, py, pw, ph, radius, t.panelEdge());
        }

        float logoPx = 2.1f;
        Draw.logo(g, px + pw / 2f - Draw.logoWidth(logoPx) / 2f, py + 11, logoPx, 0xFFFFFFFF);
        tabs(g, t, px + pw / 2f, py + 36);

        String title = editing != null ? editing.name : TITLES[page];
        Draw.centered(g, Draw.ui(title, Draw.BOLD), px + pw / 2f, py + 74, t.text(), 1.5f, t.glass());

        float cx = px + 18;
        float cw = pw - 36;
        float top = py + 96;
        float bottom = py + ph - 24;
        viewHeight = bottom - top;
        clipTop = top;
        clipBottom = bottom;
        scroll += (scrollTarget - scroll) * (animated() ? Math.min(1f, dt * 16f) : 1f);
        float slide = animated() ? ease((now - changed) / 1.8e8f) : 1f;
        float baseAlpha = Draw.alpha;
        Draw.alpha = baseAlpha * slide;
        float cy = top - scroll + (1 - slide) * 8;

        g.scissor((int) px + 2, (int) top, (int) (px + pw - 2), (int) bottom);
        if (editing != null) contentHeight = customise(g, t, editing, cx, cy, cw);
        else if (page == 0) contentHeight = home(g, t, cx, cy, cw);
        else if (page == 1) contentHeight = modules(g, t, cx, cy, cw);
        else contentHeight = settings(g, t, cx, cy, cw);
        g.unscissor();
        Draw.alpha = baseAlpha;

        float max = Math.max(0, contentHeight - viewHeight + 6);
        scrollTarget = Math.max(0, Math.min(max, scrollTarget));
        if (!t.glass() && max > 0) {
            int fadeTop = (int) bottom - 18;
            g.gradient((int) px + 2, fadeTop, (int) (px + pw - 2), (int) bottom, Draw.fade(t.panel() & 0x00FFFFFF), Draw.fade(t.panel()));
        }
        if (max > 0) {
            float trackX = px + pw - 7;
            float trackH = viewHeight - 8;
            float thumbH = Math.max(18, trackH * viewHeight / contentHeight);
            float thumbY = top + 4 + (trackH - thumbH) * (scroll / max);
            Draw.rect(g, trackX, thumbY, 3, thumbH, 1.5f, t.track());
        }

        float hx = px + pw / 2f - 32;
        float hy = py + ph - 13;
        boolean handleHover = movingPanel || inside(mx, my, hx - 6, hy - 6, 76, 16);
        Draw.rect(g, hx, hy, 64, 5, 2.5f, handleHover ? Draw.mix(t.track(), 0xFFFFFFFF, 0.3f) : t.track());
        Draw.alpha = 1f;
    }

    private void tabs(Canvas g, Theme t, float centerX, float y) {
        float bw = 30;
        float bh = 22;
        float gap = 3;
        float pad = 4;
        float w = bw * 3 + gap * 2 + pad * 2;
        float x = centerX - w / 2f;
        if (t.glass()) Draw.glass(g, x, y, w, bh + pad * 2, 11, t.pill(), t.cardEdge(), false);
        else Draw.rect(g, x, y, w, bh + pad * 2, 11, t.pill());
        float target = x + pad + page * (bw + gap);
        if (Float.isNaN(tabX) || !animated()) tabX = target;
        else tabX += (target - tabX) * Math.min(1f, dt * 14f);
        Draw.rect(g, tabX, y + pad, bw, bh, 8, t.pillActive());
        for (int i = 0; i < 3; i++) {
            float bx = x + pad + i * (bw + gap);
            boolean hover = inside(mouseX, mouseY, bx, y + pad, bw, bh);
            float h = anim("tab" + i, hover && i != page, 18);
            if (h > 0) Draw.rect(g, bx, y + pad, bw, bh, 8, Draw.withAlpha(0xFFFFFF, 0.08f * h));
            int color = i == page ? 0xFFFFFFFF : Draw.mix(t.muted(), 0xFFFFFFFF, h);
            Draw.icon(g, ICONS[i], bx + bw / 2f - 6.5f, y + pad + bh / 2f - 6.5f, 13, color);
            final int target2 = i;
            hit(bx, y + pad, bw, bh, () -> go(target2), false);
        }
    }

    private float home(Canvas g, Theme t, float x, float y, float w) {
        var mc = minecraft;
        float yy = y + 2;
        if (mc.player != null) {
            Draw.rect(g, x, yy, 30, 30, 6, 0x33000000);
            Draw.face(g, x + 3, yy + 3, 24);
        }
        String name = mc.getUser().getName();
        Draw.string(g, Draw.ui("Welcome back, " + name, Draw.BOLD), x + 40, yy + 3, t.text(), 1.25f, t.glass());
        String where = mc.getCurrentServer() != null ? "Playing on " + mc.getCurrentServer().ip
                : mc.hasSingleplayerServer() ? "Playing in singleplayer" : "Not in a world";
        Draw.string(g, Draw.ui(where + "  ·  Zip Client " + ZipClient.version.split("\\+")[0], Draw.BODY), x + 40, yy + 19, t.muted(), 1f, false);
        yy += 42;

        int on = 0;
        for (Module m : Modules.ALL) if (m.enabled()) on++;
        int ping = 0;
        if (mc.getConnection() != null && mc.player != null) {
            var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            if (info != null) ping = Math.max(0, info.getLatency());
        }
        long secs = ZipClient.joined == 0 ? 0 : (System.currentTimeMillis() - ZipClient.joined) / 1000;
        String session = secs >= 3600 ? secs / 3600 + "h " + secs % 3600 / 60 + "m" : secs / 60 + "m " + secs % 60 + "s";
        String[] labels = {"FPS", "PING", "MODULES", "SESSION"};
        String[] values = {Integer.toString(mc.getFps()), ping + " ms", on + " / " + Modules.ALL.size(), session};
        float gap = 8;
        float sw = (w - gap * 3) / 4f;
        for (int i = 0; i < 4; i++) {
            float sx = x + i * (sw + gap);
            card(g, t, sx, yy, sw, 46, null, false);
            Draw.string(g, Draw.ui(labels[i], Draw.SMALL_SEMI), sx + 10, yy + 8, t.faint(), 1f, false);
            int vc = i == 1 && mc.getConnection() != null ? Modules.color(ping) : t.text();
            Draw.string(g, Draw.ui(values[i], Draw.SEMI), sx + 10, yy + 21, vc, 1.45f, false);
        }
        yy += 58;

        Draw.string(g, Draw.ui("QUICK ACTIONS", Draw.SMALL_SEMI), x + 2, yy, t.faint(), 1f, false);
        yy += 12;
        float aw = (w - gap * 2) / 3f;
        action(g, t, x, yy, aw, Draw.ICON_MODULES, "Edit HUD layout", "Drag your modules anywhere on the screen.", () -> Gfx.open(new HudEditScreen(this)));
        action(g, t, x + aw + gap, yy, aw, Draw.ICON_LAYERS, "Modules", "Turn on FPS, coordinates, ping and more.", () -> go(1));
        action(g, t, x + (aw + gap) * 2, yy, aw, Draw.ICON_SETTINGS, "Settings", "Liquid Glass or Normal, colors and FPS boost.", () -> go(2));
        yy += 66;

        Component tip = Draw.ui("Press " + ZipClient.menuKey.getTranslatedKeyMessage().getString() + " to open Zip at any time.", Draw.BODY);
        Draw.centered(g, tip, x + w / 2f, yy + 2, t.faint(), 1f, false);
        return yy + 14 - y;
    }

    private void action(Canvas g, Theme t, float x, float y, float w, Object icon, String title, String desc, Runnable run) {
        boolean hover = inside(mouseX, mouseY, x, y, w, 56);
        float h = anim("act" + title, hover, 16);
        card(g, t, x, y - h * 1.5f, w, 56, title, hover);
        float yy = y - h * 1.5f;
        Draw.icon(g, icon, x + 10, yy + 10, 11, 0xFFFFFFFF);
        Draw.string(g, Draw.ui(title, Draw.SEMI), x + 26, yy + 11, t.text(), 1f, false);
        lines(g, desc, Draw.SMALL, x + 10, yy + 26, w - 20, t.muted(), 2, 1f);
        hit(x, y, w, 56, run, true);
    }

    private float modules(Canvas g, Theme t, float x, float y, float w) {
        int cols = w < 420 ? 2 : 3;
        float gap = 10;
        float cardW = (w - gap * (cols - 1)) / cols;
        float cardH = 86;
        for (int i = 0; i < Modules.ALL.size(); i++) {
            Module m = Modules.ALL.get(i);
            float cx = x + (i % cols) * (cardW + gap);
            float cy = y + (i / cols) * (cardH + gap);
            moduleCard(g, t, m, cx, cy, cardW, cardH);
        }
        int rows = (Modules.ALL.size() + cols - 1) / cols;
        return rows * (cardH + gap) - gap;
    }

    private void moduleCard(Canvas g, Theme t, Module m, float x, float y, float w, float h) {
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        card(g, t, x, y, w, h, m.id, hover);
        float on = anim("on" + m.id, m.enabled(), 14);
        if (on > 0) {
            Draw.rect(g, x + w - 16, y + 12, 6, 6, 3, Draw.withAlpha(t.accent(), on));
        }
        Draw.string(g, Draw.ui(m.name, Draw.SEMI), x + 11, y + 10, t.text(), 1.1f, false);
        lines(g, m.description, Draw.BODY, x + 11, y + 26, w - 22, t.muted(), 2, 1f);
        float by = y + h - 25;
        Component enable = Draw.ui(m.enabled() ? "Enabled" : "Enable", Draw.SEMI);
        Component custom = Draw.ui("Customise", Draw.SEMI);
        float ew = Draw.width(enable) + 18;
        float cw = Draw.width(custom) + 18;
        button(g, t, enable, x + 11, by, ew, 16, m.enabled(), "en" + m.id, () -> {
            m.setEnabled(!m.enabled());
            ZipClient.config().save();
        });
        button(g, t, custom, x + 11 + ew + 6, by, cw, 16, false, "cu" + m.id, () -> edit(m));
    }

    private float customise(Canvas g, Theme t, Module m, float x, float y, float w) {
        Config.ModuleConfig c = m.config();
        float yy = y;
        Component back = Draw.ui("‹  Modules", Draw.SEMI);
        button(g, t, back, x, yy, Draw.width(back) + 18, 16, false, "back", () -> edit(null));
        Component move = Draw.ui("Move on screen", Draw.SEMI);
        float mw = Draw.width(move) + 18;
        button(g, t, move, x + w - mw, yy, mw, 16, false, "move", () -> Gfx.open(new HudEditScreen(this)));
        yy += 26;

        card(g, t, x, yy, w, 52, null, false);
        if (m.text().isEmpty()) m.refresh(minecraft);
        float[] b = Hud.box(m, Modules.ALL.indexOf(m), width, height);
        float bw = b[2], bh = b[3];
        Draw.string(g, Draw.ui("PREVIEW", Draw.SMALL_SEMI), x + 10, yy + 7, t.faint(), 1f, false);
        Hud.draw(g, m, Modules.ALL.indexOf(m), Math.round(x + w / 2f - bw / 2f), Math.round(yy + 28 - bh / 2f), bw, bh);
        yy += 62;

        float rowsTop = yy;
        int rows = 4 + m.flags.size();
        float rowH = 34;
        card(g, t, x, rowsTop, w, rows * rowH, null, false);
        int r = 0;
        rowLabel(g, t, x, yy, w, r++, "Enabled", "Show this module on your screen.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, m.enabled(), "t-en", () -> m.setEnabled(!m.enabled()));
        yy += rowH;
        rowLabel(g, t, x, yy, w, r++, "Background", "Draw a box behind the text.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.background, "t-bg", () -> c.background = !c.background);
        yy += rowH;
        rowLabel(g, t, x, yy, w, r++, "Size", Math.round(c.scale * 100) + "%");
        slider(g, t, x + w - 132, yy + rowH / 2f - 7, 120, c.scale, 0.5f, 2.5f, v -> c.scale = Math.round(v * 20) / 20f);
        yy += rowH;
        rowLabel(g, t, x, yy, w, r++, "Text color", null);
        swatches(g, t, x + w - 12 - COLORS.length * 17 + 5, yy + rowH / 2f - 6, c.color, v -> c.color = v);
        yy += rowH;
        for (Module.Flag f : m.flags) {
            rowLabel(g, t, x, yy, w, r++, f.label(), f.description());
            toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, m.flag(f.key()), "f-" + f.key(), () -> m.setFlag(f.key(), !m.flag(f.key())));
            yy += rowH;
        }
        yy += 10;
        Component reset = Draw.ui("Reset this module", Draw.SEMI);
        button(g, t, reset, x, yy, Draw.width(reset) + 18, 16, false, "reset", () -> {
            Config.ModuleConfig fresh = new Config.ModuleConfig();
            fresh.enabled = c.enabled;
            ZipClient.config().modules.put(m.id, fresh);
            m.refresh(minecraft);
            Hud.invalidate();
        });
        return yy + 18 - y;
    }

    private void rowLabel(Canvas g, Theme t, float x, float y, float w, int index, String label, String desc) {
        if (index > 0) Draw.rect(g, x + 10, y, w - 20, 0.5f, 0, t.cardEdge());
        if (desc == null) {
            Draw.string(g, Draw.ui(label, Draw.SEMI), x + 12, y + 13, t.text(), 1f, false);
        } else {
            Draw.string(g, Draw.ui(label, Draw.SEMI), x + 12, y + 7, t.text(), 1f, false);
            Draw.string(g, Draw.ui(desc, Draw.SMALL), x + 12, y + 18, t.muted(), 1f, false);
        }
    }

    private float settings(Canvas g, Theme t, float x, float y, float w) {
        Config c = ZipClient.config();
        float rowH = 34;
        float yy = y;

        yy = section(g, t, x, yy, "APPEARANCE");
        card(g, t, x, yy, w, rowH * 4, null, false);
        rowLabel(g, t, x, yy, w, 0, "UI style", "How Zip menus and the HUD look.");
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, new String[]{"Normal", "Liquid Glass"}, c.glass ? 1 : 0, i -> {
            c.glass = i == 1;
            c.save();
        }, "style");
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Accent color", "Used for toggles, sliders and enabled buttons.");
        swatches(g, t, x + w - 12 - COLORS.length * 17 + 5, yy + rowH / 2f - 6, c.accent, v -> c.accent = v);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 2, "Background blur", "Blur the game behind the menu in Liquid Glass.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.blur, "s-blur", () -> c.blur = !c.blur);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 3, "Animations", "Smooth opening, hover and page changes.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.animations, "s-anim", () -> c.animations = !c.animations);
        yy += rowH + 12;

        yy = section(g, t, x, yy, "HUD");
        card(g, t, x, yy, w, rowH * 3, null, false);
        rowLabel(g, t, x, yy, w, 0, "HUD font", "Zip uses a smooth font. Minecraft keeps the pixel font.");
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, new String[]{"Zip", "Minecraft"}, c.zipFont ? 0 : 1, i -> {
            c.zipFont = i == 0;
            Hud.invalidate();
        }, "font");
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Text shadow", "Easier to read on bright blocks.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.textShadow, "s-shadow", () -> c.textShadow = !c.textShadow);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 2, "Layout", "Move and resize your modules.");
        Component edit = Draw.ui("Edit layout", Draw.SEMI);
        float ew = Draw.width(edit) + 18;
        button(g, t, edit, x + w - 12 - ew, yy + rowH / 2f - 8, ew, 16, false, "s-edit", () -> Gfx.open(new HudEditScreen(this)));
        yy += rowH + 12;

        yy = section(g, t, x, yy, "PERFORMANCE");
        List<String> found = Boost.detected();
        float perfH = rowH + 30;
        card(g, t, x, yy, w, perfH, null, false);
        rowLabel(g, t, x, yy, w, 0, "FPS boost", Boost.active() ? "On. Undo puts your old video settings back." : "Lower shadows, particles and clouds. Safe with Sodium.");
        Component label = Draw.ui(Boost.active() ? "Undo" : "Apply", Draw.SEMI);
        float lw = Draw.width(label) + 22;
        button(g, t, label, x + w - 12 - lw, yy + rowH / 2f - 8, lw, 16, !Boost.active(), "s-boost", () -> {
            if (Boost.active()) Boost.undo();
            else Boost.apply();
        });
        String mods = found.isEmpty() ? "No optimization mods found. Sodium and Lithium help the most." : "Working with " + String.join(", ", found) + ".";
        lines(g, mods, Draw.SMALL, x + 12, yy + rowH + 2, w - 24, t.muted(), 2, 1f);
        yy += perfH + 12;

        yy = section(g, t, x, yy, "CONTROLS");
        card(g, t, x, yy, w, rowH, null, false);
        rowLabel(g, t, x, yy, w, 0, "Open menu", "Change it in Options, Controls, Key Binds.");
        Component key = Draw.ui(ZipClient.menuKey.getTranslatedKeyMessage().getString(), Draw.SEMI);
        float kw = Draw.width(key) + 16;
        Draw.rect(g, x + w - 12 - kw, yy + rowH / 2f - 8, kw, 16, 5, t.pill());
        Draw.centered(g, key, x + w - 12 - kw / 2f, yy + rowH / 2f - 4, t.text(), 1f, false);
        yy += rowH;
        return yy - y;
    }

    private float section(Canvas g, Theme t, float x, float y, String name) {
        Draw.string(g, Draw.ui(name, Draw.SMALL_SEMI), x + 2, y, t.faint(), 1f, false);
        return y + 12;
    }

    private void card(Canvas g, Theme t, float x, float y, float w, float h, String key, boolean hover) {
        if (y > clipBottom || y + h < clipTop) return;
        float a = key == null ? 0 : anim("card" + key, hover, 14);
        int fill = Draw.mix(t.card(), t.cardHover(), a);
        if (t.glass()) {
            Draw.glass(g, x, y, w, h, 9, fill, Draw.mix(t.cardEdge(), 0x66FFFFFF, a), false);
        } else {
            Draw.rect(g, x, y, w, h, 9, fill);
            Draw.outline(g, x, y, w, h, 9, Draw.mix(t.cardEdge(), 0xFF4A4A4A, a));
        }
    }

    private void button(Canvas g, Theme t, Component label, float x, float y, float w, float h, boolean filled, String key, Runnable action) {
        boolean hover = inside(mouseX, mouseY, x, y, w, h) && visible(y, h);
        float a = anim("b" + key, hover, 18);
        float f = anim("f" + key, filled, 14);
        int base = Draw.mix(t.button(), t.buttonHover(), a);
        Draw.rect(g, x, y, w, h, 5, Draw.mix(base, t.accent(), f));
        if (f < 1) Draw.outline(g, x, y, w, h, 5, Draw.withAlpha(Draw.mix(t.buttonEdge(), 0xFFFFFFFF, a * 0.4f), ((t.buttonEdge() >>> 24) / 255f) * (1 - f)));
        int text = Draw.mix(t.text(), t.onAccent(), f);
        Draw.centered(g, label, x + w / 2f, y + h / 2f - 4f, text, 1f, false);
        hit(x, y, w, h, action, true);
    }

    private void toggle(Canvas g, Theme t, float x, float y, boolean on, String key, Runnable flip) {
        float a = anim("tg" + key, on, 16);
        int off = t.glass() ? 0x38FFFFFF : 0xFF4A4A4A;
        Draw.rect(g, x, y, 24, 13, 6.5f, Draw.mix(off, t.accent(), a));
        int knob = Draw.mix(0xFFFFFFFF, t.onAccent(), a);
        Draw.rect(g, x + 2 + a * 11, y + 2, 9, 9, 4.5f, knob);
        hit(x - 4, y - 4, 32, 21, () -> {
            flip.run();
            ZipClient.config().save();
        }, true);
    }

    private void segmented(Canvas g, Theme t, float right, float y, String[] labels, int selected, IntConsumer set, String key) {
        float[] ws = new float[labels.length];
        Component[] cs = new Component[labels.length];
        float total = 4;
        for (int i = 0; i < labels.length; i++) {
            cs[i] = Draw.ui(labels[i], Draw.SEMI);
            ws[i] = Draw.width(cs[i]) + 18;
            total += ws[i];
        }
        float x = right - total;
        Draw.rect(g, x, y, total, 18, 7, t.pill());
        float sx = x + 2;
        for (int i = 0; i < selected; i++) sx += ws[i];
        float cur = anims.getOrDefault("seg" + key, sx);
        cur = animated() ? cur + (sx - cur) * Math.min(1f, dt * 14f) : sx;
        if (Math.abs(cur - sx) < 0.05f) cur = sx;
        anims.put("seg" + key, cur);
        Draw.rect(g, cur, y + 2, ws[selected], 14, 5.5f, t.pillActive());
        float bx = x + 2;
        for (int i = 0; i < labels.length; i++) {
            Draw.centered(g, cs[i], bx + ws[i] / 2f, y + 5, i == selected ? t.text() : t.muted(), 1f, false);
            final int idx = i;
            hit(bx, y, ws[i], 18, () -> {
                set.accept(idx);
                ZipClient.config().save();
            }, true);
            bx += ws[i];
        }
    }

    private void swatches(Canvas g, Theme t, float x, float y, int current, IntConsumer set) {
        for (int i = 0; i < COLORS.length; i++) {
            float sx = x + i * 17;
            boolean sel = COLORS[i] == current;
            if (sel) Draw.outline(g, sx - 2, y - 2, 16, 16, 8, 0xFFFFFFFF);
            Draw.rect(g, sx, y, 12, 12, 6, COLORS[i]);
            if (COLORS[i] == 0xFFFFFFFF && !t.glass()) Draw.outline(g, sx, y, 12, 12, 6, 0x40000000);
            final int color = COLORS[i];
            hit(sx - 2, y - 2, 16, 16, () -> {
                set.accept(color);
                ZipClient.config().save();
            }, true);
        }
    }

    private void slider(Canvas g, Theme t, float x, float y, float w, float value, float min, float max, FloatSetter setter) {
        float f = (value - min) / (max - min);
        Draw.rect(g, x, y + 5, w, 4, 2, t.glass() ? 0x38FFFFFF : 0xFF4A4A4A);
        Draw.rect(g, x, y + 5, Math.max(4, w * f), 4, 2, t.accent());
        Draw.rect(g, x + w * f - 5, y + 2, 10, 10, 5, 0xFFFFFFFF);
        if (!t.glass()) Draw.outline(g, x + w * f - 5, y + 2, 10, 10, 5, 0x30000000);
        if (visible(y, 14)) sliders.add(new Slider(x - 5, y, w + 10, 14, min, max, v -> {
            setter.set(v);
            Hud.invalidate();
        }));
    }

    private void lines(Canvas g, String text, String font, float x, float y, float w, int color, int max, float size) {
        String key = text + "|" + (int) w + "|" + size + "|" + font;
        List<FormattedCharSequence> split = wraps.computeIfAbsent(key, k -> minecraft.font.split(Draw.ui(text, font), (int) (w / size)));
        for (int i = 0; i < Math.min(max, split.size()); i++) {
            Draw.sequence(g, split.get(i), x, y + i * 10 * size, color, size);
        }
    }

    private boolean visible(float y, float h) {
        return y + h > clipTop && y < clipBottom;
    }

    private void hit(float x, float y, float w, float h, Runnable action, boolean clipped) {
        if (clipped) {
            float top = Math.max(y, clipTop);
            float bottom = Math.min(y + h, clipBottom);
            if (bottom <= top) return;
            hits.add(new Hit(x, top, w, bottom - top, action));
        } else {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    private static boolean inside(double mx, double my, float x, float y, float w, float h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        if (button != 0) return false;
        for (Slider s : sliders) {
            if (inside(mx, my, s.x, s.y, s.w, s.h)) {
                activeSlider = s;
                drag(mx);
                return true;
            }
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (inside(mx, my, h.x, h.y, h.w, h.h)) {
                h.action.run();
                return true;
            }
        }
        float pw = Math.max(340, Math.min(width - 40, 580));
        float ph = Math.max(230, Math.min(height - 30, 384));
        float px = Math.round((width - pw) / 2f + panelDX);
        float py = Math.round((height - ph) / 2f + panelDY);
        if (inside(mx, my, px + pw / 2f - 38, py + ph - 19, 76, 16)) {
            movingPanel = true;
            return true;
        }
        return false;
    }

    private void drag(double mx) {
        Slider s = activeSlider;
        if (s == null) return;
        float f = (float) ((mx - s.x - 5) / (s.w - 10));
        f = Math.max(0, Math.min(1, f));
        s.setter.set(s.min + (s.max - s.min) * f);
    }

    @Override
    protected boolean onDrag(double mx, double my, double dx, double dy) {
        if (activeSlider != null) {
            drag(mx);
            return true;
        }
        if (movingPanel) {
            panelDX = Math.max(-width / 2f + 60, Math.min(width / 2f - 60, panelDX + (float) dx));
            panelDY = Math.max(-height / 2f + 40, Math.min(height / 2f - 40, panelDY + (float) dy));
            return true;
        }
        return false;
    }

    @Override
    protected void onRelease() {
        if (activeSlider != null) ZipClient.config().save();
        activeSlider = null;
        movingPanel = false;
    }

    @Override
    protected boolean onScroll(double mx, double my, double amount) {
        scrollTarget -= (float) amount * 28f;
        return true;
    }

    @Override
    protected KeyMapping menuKey() {
        return ZipClient.menuKey;
    }

    @Override
    protected boolean onKey(int key, boolean escape, boolean menuKey) {
        if (escape && editing != null) {
            edit(null);
            return true;
        }
        if (menuKey && editing == null) {
            onClose();
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        ZipClient.config().save();
        Draw.alpha = 1f;
        Gfx.open(parent);
    }
}
