package lol.zipclient.ui;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;
import lol.zipclient.Auto;
import lol.zipclient.Config;
import lol.zipclient.Crowd;
import lol.zipclient.Perf;
import lol.zipclient.ZipClient;
import lol.zipclient.hud.Hud;
import lol.zipclient.hud.Module;
import lol.zipclient.hud.Modules;
import lol.zipclient.platform.BaseScreen;
import lol.zipclient.platform.Canvas;
import lol.zipclient.platform.Gfx;
import lol.zipclient.platform.Video;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public class ZipScreen extends BaseScreen {
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF8EC5FF, 0xFFB7A6FF, 0xFF7CE3A8, 0xFFFFC38A, 0xFFFF9AC1, 0xFFFFE680, 0xFFFF7A7A};
    private static final String[] TITLES = {"Home", "Modules", "Performance", "Settings"};
    private static final Object[] ICONS = {Draw.ICON_HOME, Draw.ICON_MODULES, Draw.ICON_PERFORMANCE, Draw.ICON_SETTINGS};
    private static final float[] UI_SCALES = {0.8f, 0.9f, 1f, 1.15f, 1.3f};
    private static final boolean FAST_RENDER = Video.FAST_RENDER;
    private static final String[] UI_NAMES = {"80%", "90%", "100%", "115%", "130%"};
    private static final Module.Category[] FILTERS = {null, Module.Category.INFO, Module.Category.PVP, Module.Category.GAME, Module.Category.VISUAL};
    private static int lastPage = 1;
    private static int filter;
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
    private KeyMapping listening;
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
    private float ui = 1f;
    private float vw;
    private float vh;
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
        listening = null;
        changed = System.nanoTime();
        scroll = scrollTarget = 0;
    }

    private void edit(Module m) {
        editing = m;
        listening = null;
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

    private float[] panel() {
        float pw = Math.max(340, Math.min(vw - 40, 580));
        float ph = Math.max(230, Math.min(vh - 30, 384));
        return new float[]{Math.round((vw - pw) / 2f + panelDX), Math.round((vh - ph) / 2f + panelDY), pw, ph};
    }

    @Override
    protected void draw(Canvas g, int rawX, int rawY) {
        long now = System.nanoTime();
        dt = lastFrame == 0 ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        ui = ZipClient.config().uiScale;
        vw = width / ui;
        vh = height / ui;
        mouseX = (int) (rawX / ui);
        mouseY = (int) (rawY / ui);
        hits.clear();
        sliders.clear();
        Theme t = Theme.current();
        float open = animated() ? ease((now - opened) / 2.2e8f) : 1f;
        g.push();
        g.scale(ui, ui);
        Draw.ui = ui;
        Draw.alpha = open;
        try {
            body(g, t, open, now);
        } finally {
            Draw.alpha = 1f;
            Draw.ui = 1f;
            g.pop();
        }
    }

    private void body(Canvas g, Theme t, float open, long now) {
        float[] p = panel();
        float px = p[0];
        float py = p[1] + (1 - open) * 10;
        float pw = p[2];
        float ph = p[3];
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

        if (editing != null) Draw.centered(g, Draw.ui(editing.name, Draw.BOLD, 1.5f), px + pw / 2f, py + 74, t.text(), 1.5f, t.glass());

        float cx = px + 18;
        float cw = pw - 36;
        float top = py + (editing != null ? 96 : 72);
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
        else if (page == 2) contentHeight = performance(g, t, cx, cy, cw);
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
        boolean handleHover = movingPanel || inside(mouseX, mouseY, hx - 6, hy - 6, 76, 16);
        Draw.rect(g, hx, hy, 64, 5, 2.5f, handleHover ? Draw.mix(t.track(), 0xFFFFFFFF, 0.3f) : t.track());
    }

    private void tabs(Canvas g, Theme t, float centerX, float y) {
        float bw = 30;
        float bh = 22;
        float gap = 3;
        float pad = 4;
        int n = TITLES.length;
        float[] open = new float[n];
        float[] ws = new float[n];
        Component[] names = new Component[n];
        float w = pad * 2 + gap * (n - 1);
        for (int i = 0; i < n; i++) {
            names[i] = Draw.ui(TITLES[i], Draw.SEMI);
            open[i] = anim("tabw" + i, i == page && editing == null, 14);
            ws[i] = bw + open[i] * (Draw.width(names[i]) + 6);
            w += ws[i];
        }
        float x = centerX - w / 2f;
        if (t.glass()) Draw.glass(g, x, y, w, bh + pad * 2, 11, t.pill(), t.cardEdge(), false);
        else Draw.rect(g, x, y, w, bh + pad * 2, 11, t.pill());
        float target = x + pad;
        for (int i = 0; i < page; i++) target += ws[i] + gap;
        if (Float.isNaN(tabX) || !animated()) tabX = target;
        else tabX += (target - tabX) * Math.min(1f, dt * 14f);
        Draw.rect(g, tabX, y + pad, ws[page], bh, 8, t.pillActive());
        float bx = x + pad;
        for (int i = 0; i < n; i++) {
            boolean hover = inside(mouseX, mouseY, bx, y + pad, ws[i], bh);
            float h = anim("tab" + i, hover && i != page, 18);
            if (h > 0) Draw.rect(g, bx, y + pad, ws[i], bh, 8, Draw.withAlpha(0xFFFFFF, 0.08f * h));
            int color = i == page ? 0xFFFFFFFF : Draw.mix(t.muted(), 0xFFFFFFFF, h);
            Draw.icon(g, ICONS[i], bx + 8.5f, y + pad + bh / 2f - 6.5f, 13, color);
            if (open[i] > 0.05f) Draw.string(g, names[i], bx + bw - 2, y + pad + bh / 2f - 4f, Draw.withAlpha(t.text(), open[i]), 1f, false);
            final int target2 = i;
            hit(bx, y + pad, ws[i], bh, () -> go(target2), false);
            bx += ws[i] + gap;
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
        Draw.string(g, Draw.ui("Welcome back, " + name, Draw.BOLD, 1.25f), x + 40, yy + 3, t.text(), 1.25f, t.glass());
        String where = mc.getCurrentServer() != null ? "Playing on " + mc.getCurrentServer().ip
                : mc.hasSingleplayerServer() ? "Playing in singleplayer" : "Not in a world";
        Draw.string(g, Draw.ui(where, Draw.BODY), x + 40, yy + 19, t.muted(), 1f, false);
        Component ver = Draw.ui("Zip Client " + ZipClient.version.split("\\+")[0], Draw.SMALL);
        Draw.string(g, ver, x + w - Draw.width(ver) - 2, yy + 5, t.faint(), 1f, false);
        yy += 42;

        int ping = 0;
        if (mc.getConnection() != null && mc.player != null) {
            var info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            if (info != null) ping = Math.max(0, info.getLatency());
        }
        long secs = ZipClient.joined == 0 ? 0 : (System.currentTimeMillis() - ZipClient.joined) / 1000;
        String session = secs >= 3600 ? secs / 3600 + "h " + secs % 3600 / 60 + "m" : secs / 60 + "m " + secs % 60 + "s";
        String[] labels = {"FPS", "Ping", "TPS", "Session"};
        String[] values = {Integer.toString(mc.getFps()), ping + " ms", mc.level == null ? "-" : String.format(java.util.Locale.ROOT, "%.1f", Auto.tps()), session};
        float gap = 8;
        float sw = (w - gap * 3) / 4f;
        for (int i = 0; i < 4; i++) {
            float sx = x + i * (sw + gap);
            card(g, t, sx, yy, sw, 46, null, false);
            Draw.string(g, Draw.ui(labels[i], Draw.SMALL_SEMI), sx + 10, yy + 8, t.faint(), 1f, false);
            int vc = i == 1 && mc.getConnection() != null ? Modules.color(ping) : i == 2 && mc.level != null ? Modules.health(tpsGrade(Auto.tps())) : t.text();
            Draw.string(g, Draw.ui(values[i], Draw.SEMI, 1.45f), sx + 10, yy + 21, vc, 1.45f, false);
        }
        yy += 58;

        float aw = (w - gap * 2) / 3f;
        action(g, t, x, yy, aw, Draw.ICON_MODULES, "Edit HUD layout", "Drag your modules anywhere on the screen.", () -> Gfx.open(new HudEditScreen(this)));
        action(g, t, x + aw + gap, yy, aw, Draw.ICON_LAYERS, "Modules", "Keystrokes, compass, motion blur and more.", () -> go(1));
        action(g, t, x + (aw + gap) * 2, yy, aw, Draw.ICON_PERFORMANCE, "Performance", "Live FPS, TPS and memory, plus every speed setting.", () -> go(2));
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
        String[] names = new String[FILTERS.length];
        for (int i = 0; i < FILTERS.length; i++) names[i] = FILTERS[i] == null ? "All" : FILTERS[i].label;
        segmentedLeft(g, t, x, y, names, filter, i -> {
            filter = i;
            scroll = scrollTarget = 0;
        }, "filter");
        float top = y + 28;
        List<Module> list = Modules.of(FILTERS[filter]);
        int cols = w < 420 ? 2 : 3;
        float gap = 10;
        float cardW = (w - gap * (cols - 1)) / cols;
        float cardH = 86;
        for (int i = 0; i < list.size(); i++) {
            Module m = list.get(i);
            float cx = x + (i % cols) * (cardW + gap);
            float cy = top + (i / cols) * (cardH + gap);
            moduleCard(g, t, m, cx, cy, cardW, cardH);
        }
        int rows = (list.size() + cols - 1) / cols;
        return top - y + rows * (cardH + gap) - gap;
    }

    private void moduleCard(Canvas g, Theme t, Module m, float x, float y, float w, float h) {
        if (y > clipBottom || y + h < clipTop) return;
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        card(g, t, x, y, w, h, m.id, hover);
        float on = anim("on" + m.id, m.enabled(), 14);
        if (on > 0) Draw.rect(g, x + w - 16, y + 12, 6, 6, 3, Draw.withAlpha(t.accent(), on));
        Draw.string(g, Draw.ui(m.name, Draw.SEMI, 1.1f), x + 11, y + 10, t.text(), 1.1f, false);
        lines(g, m.description, Draw.BODY, x + 11, y + 26, w - 22, t.muted(), 2, 1f);
        float by = y + h - 25;
        if (!m.available()) {
            Draw.string(g, Draw.ui(m.unavailable(), Draw.SMALL), x + 11, by + 4, t.faint(), 1f, false);
            return;
        }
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
        Module.Kind kind = m.kind();
        float yy = y;
        Component back = Draw.ui("‹  Modules", Draw.SEMI);
        button(g, t, back, x, yy, Draw.width(back) + 18, 16, false, "back", () -> edit(null));
        if (m.placeable()) {
            Component move = Draw.ui("Move on screen", Draw.SEMI);
            float mw = Draw.width(move) + 18;
            button(g, t, move, x + w - mw, yy, mw, 16, false, "move", () -> Gfx.open(new HudEditScreen(this)));
        }
        yy += 26;

        if (Hud.drawn(m)) {
            float[] b = Hud.box(m, Modules.ALL.indexOf(m), (int) vw, (int) vh);
            float bw = b[2], bh = b[3];
            float ph = Math.max(52, bh + 30);
            card(g, t, x, yy, w, ph, null, false);
            if (m.text().isEmpty()) m.refresh(minecraft);
            Draw.string(g, Draw.ui("Preview", Draw.SMALL_SEMI), x + 10, yy + 7, t.faint(), 1f, false);
            Hud.draw(g, m, Modules.ALL.indexOf(m), Draw.snap(x + w / 2f - bw / 2f), Draw.snap(yy + 18 + (ph - 18) / 2f - bh / 2f), bw, bh);
            yy += ph + 10;
        } else {
            float ph = 40;
            card(g, t, x, yy, w, ph, null, false);
            lines(g, m.description + (kind == Module.Kind.VANILLA ? " Turn it on, then use Move on screen." : ""), Draw.BODY, x + 12, yy + 10, w - 24, t.muted(), 2, 1f);
            yy += ph + 10;
        }

        float rowH = 34;
        float[] cursor = {yy};
        int[] index = {0};
        float rowsTop = yy;
        int count = 2 + m.flags.size() + m.ranges().size();
        if (kind == Module.Kind.TEXT || kind == Module.Kind.CUSTOM) count += 3;
        if (kind == Module.Kind.VANILLA) count += 1;
        card(g, t, x, rowsTop, w, count * rowH, null, false);

        row(g, t, x, cursor, w, index, "Enabled", "Turn this module on or off.");
        toggle(g, t, x + w - 36, cursor[0] - rowH / 2f - 6.5f, m.enabled(), "t-en", () -> m.setEnabled(!m.enabled()));
        if (kind == Module.Kind.TEXT || kind == Module.Kind.CUSTOM) {
            row(g, t, x, cursor, w, index, "Background", "Draw a box behind it.");
            toggle(g, t, x + w - 36, cursor[0] - rowH / 2f - 6.5f, c.background, "t-bg", () -> {
                c.background = !c.background;
                Hud.invalidate();
            });
        }
        if (kind != Module.Kind.EFFECT) {
            row(g, t, x, cursor, w, index, "Size", Math.round(c.scale * 100) + "%");
            slider(g, t, x + w - 132, cursor[0] - rowH / 2f - 7, 120, c.scale, 0.5f, 2.5f, v -> c.scale = Math.round(v * 20) / 20f);
        }
        if (kind == Module.Kind.TEXT || kind == Module.Kind.CUSTOM) {
            row(g, t, x, cursor, w, index, "Text color", null);
            swatches(g, t, x + w - 12 - COLORS.length * 17 + 5, cursor[0] - rowH / 2f - 6, c.color, v -> c.color = v);
        }
        for (Module.Flag f : m.flags) {
            row(g, t, x, cursor, w, index, f.label(), f.description());
            toggle(g, t, x + w - 36, cursor[0] - rowH / 2f - 6.5f, m.flag(f.key()), "f-" + f.key(), () -> {
                m.setFlag(f.key(), !m.flag(f.key()));
                Hud.invalidate();
            });
        }
        for (Module.Range r : m.ranges()) {
            row(g, t, x, cursor, w, index, r.label(), r.description());
            float[] vals = r.values();
            int sel = 0;
            for (int i = 0; i < vals.length; i++) if (Math.abs(vals[i] - m.value(r.key())) < 0.001f) sel = i;
            segmented(g, t, x + w - 12, cursor[0] - rowH / 2f - 9, r.names(), sel, i -> m.setValue(r.key(), vals[i]), "r-" + r.key());
        }
        row(g, t, x, cursor, w, index, "Toggle key", "Turn this module on and off in game.");
        keyButton(g, t, m.key, x + w - 12, cursor[0] - rowH / 2f - 8, "k-" + m.id);
        yy = cursor[0] + 10;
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

    private void row(Canvas g, Theme t, float x, float[] cursor, float w, int[] index, String label, String desc) {
        rowLabel(g, t, x, cursor[0], w, index[0]++, label, desc);
        cursor[0] += 34;
    }

    private void rowLabel(Canvas g, Theme t, float x, float y, float w, int index, String label, String desc) {
        if (y > clipBottom || y + 34 < clipTop) return;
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

        yy = section(g, t, x, yy, "Appearance");
        card(g, t, x, yy, w, rowH * 5, null, false);
        rowLabel(g, t, x, yy, w, 0, "UI style", "How Zip menus and the HUD look.");
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, new String[]{"Normal", "Liquid Glass"}, c.glass ? 1 : 0, i -> {
            c.glass = i == 1;
            c.save();
        }, "style");
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Menu size", "Make this menu bigger or smaller.");
        int uiIndex = 2;
        for (int i = 0; i < UI_SCALES.length; i++) if (Math.abs(UI_SCALES[i] - c.uiScale) < 0.01f) uiIndex = i;
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, UI_NAMES, uiIndex, i -> {
            c.uiScale = UI_SCALES[i];
            wraps.clear();
        }, "ui");
        yy += rowH;
        rowLabel(g, t, x, yy, w, 2, "Accent color", "Used for toggles, sliders and enabled buttons.");
        swatches(g, t, x + w - 12 - COLORS.length * 17 + 5, yy + rowH / 2f - 6, c.accent, v -> c.accent = v);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 3, "Background blur", "Blur the game behind the menu in Liquid Glass.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.blur, "s-blur", () -> c.blur = !c.blur);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 4, "Animations", "Smooth opening, hover and page changes.");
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

        yy = section(g, t, x, yy, "Controls");
        card(g, t, x, yy, w, rowH * 2, null, false);
        rowLabel(g, t, x, yy, w, 0, "Open menu", "Click, then press a key. Backspace clears it.");
        keyButton(g, t, ZipClient.menuKey, x + w - 12, yy + rowH / 2f - 8, "k-menu");
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Edit HUD layout", "Jump straight into moving your modules.");
        keyButton(g, t, ZipClient.hudKey, x + w - 12, yy + rowH / 2f - 8, "k-hud");
        yy += rowH;
        return yy - y;
    }

    private static int tpsGrade(double tps) {
        return tps >= 18 ? 0 : tps >= 12 ? 1 : 2;
    }

    private float performance(Canvas g, Theme t, float x, float y, float w) {
        Config c = ZipClient.config();
        float rowH = 34;
        float yy = y;
        boolean world = minecraft.level != null;
        float gap = 8;
        float vw3 = (w - gap * 2) / 3f;
        int fps = minecraft.getFps();
        double ram = Auto.ram();
        vital(g, t, x, yy, vw3, "FPS", Integer.toString(fps), fps >= 60 ? 0 : fps >= 30 ? 1 : 2, 0);
        vital(g, t, x + vw3 + gap, yy, vw3, minecraft.hasSingleplayerServer() ? "World TPS" : "Server TPS", world ? String.format(Locale.ROOT, "%.1f", Auto.tps()) : "-", world ? tpsGrade(Auto.tps()) : -1, 1);
        vital(g, t, x + (vw3 + gap) * 2, yy, vw3, "Memory", Math.round(ram * 100) + "%", ram < 0.7 ? 0 : ram < 0.85 ? 1 : 2, 2);
        yy += 68;
        int level = Auto.level();
        String status = !c.autoAdjust ? "Auto adjust is off. Turn it on below to react to lag and low memory."
                : !world ? "Auto adjust starts when you join a world."
                : level == 0 ? "Auto adjust is watching TPS and memory. Nothing needs to change."
                : "Auto adjust is easing off because " + Auto.reason() + ".";
        lines(g, status, Draw.SMALL, x + 2, yy, w - 4, level > 0 && c.autoAdjust ? Modules.health(level >= 2 ? 2 : 1) : t.muted(), 2, 1f);
        yy += 20;

        Perf.Tier tier = Perf.tier();
        int profile = Perf.profile();
        float profH = rowH + 44;
        card(g, t, x, yy, w, profH + rowH, null, false);
        rowLabel(g, t, x, yy, w, 0, "Profile", profile == 0 ? "Auto picked " + Perf.auto().label + " for this PC." : "Tuned for " + tier.label + " PCs.");
        segmentedLeft(g, t, x + 12, yy + rowH, Perf.PROFILES, profile, Perf::setProfile, "s-profile");
        lines(g, Perf.hardware(), Draw.SMALL, x + 12, yy + rowH + 24, w - 24, t.faint(), 1, 1f);
        yy += profH;
        rowLabel(g, t, x, yy, w, 1, "Video settings", Perf.applied() ? "Set for " + tier.label + ". Undo puts yours back." : "Uncapped FPS, render distance and graphics for " + tier.label + ".");
        Component label = Draw.ui(Perf.applied() ? "Undo" : "Apply", Draw.SEMI);
        float lw = Draw.width(label) + 22;
        button(g, t, label, x + w - 12 - lw, yy + rowH / 2f - 8, lw, 16, !Perf.applied(), "s-boost", () -> {
            if (Perf.applied()) Perf.undo();
            else Perf.apply();
        });
        yy += rowH + 12;

        yy = section(g, t, x, yy, "Rendering");
        int rows = FAST_RENDER ? 6 : 5;
        card(g, t, x, yy, w, rowH * rows, null, false);
        int r = 0;
        if (FAST_RENDER) {
            rowLabel(g, t, x, yy, w, r++, "Fast rendering", Perf.alone() ? "Skips extra GPU work each frame." : "Some parts stay off while other mods are loaded.");
            toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.fastRender, "s-fast", () -> c.fastRender = !c.fastRender);
            yy += rowH;
        }
        rowLabel(g, t, x, yy, w, r++, "Occlusion culling", Perf.ENTITY_CULLING ? "Entity Culling handles this." : "Skips mobs and chests hidden behind walls.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.occlusion, "s-occlusion", () -> c.occlusion = !c.occlusion);
        yy += rowH;
        int max = Perf.maxEntities();
        String crowd = !c.entityLimit ? "Draws every mob and item in view." : max <= 0 ? "No limit on " + tier.label + ". Players always show."
                : "Draws the nearest " + max + ". " + (Crowd.hiddenCount() > 0 ? Crowd.hiddenCount() + " far ones hidden now." : "Players always show.");
        rowLabel(g, t, x, yy, w, r++, "Entity limit", crowd);
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.entityLimit, "s-crowd", () -> c.entityLimit = !c.entityLimit);
        yy += rowH;
        rowLabel(g, t, x, yy, w, r++, "Block entity culling", tier.blockEntityDistance > 0 ? "Hides chests, signs and heads past " + tier.blockEntityDistance + " blocks." : "Off on " + tier.label + ". Pick Mid or lower to use it.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.blockCulling, "s-blocks", () -> c.blockCulling = !c.blockCulling);
        yy += rowH;
        rowLabel(g, t, x, yy, w, r++, "Particle limit", tier.particlesPerTick > 0 ? "Up to " + tier.particlesPerTick + " new particles a tick" + (tier.particleDistance > 0 ? ", none past " + tier.particleDistance + " blocks." : ".") : "No limit on " + tier.label + ".");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.particleLimit, "s-particles", () -> c.particleLimit = !c.particleLimit);
        yy += rowH;
        rowLabel(g, t, x, yy, w, r, "Fast math", "Quicker sine and cosine for animations. Movement stays exact.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.fastMath, "s-math", () -> c.fastMath = !c.fastMath);
        yy += rowH + 12;

        yy = section(g, t, x, yy, "Chunks");
        card(g, t, x, yy, w, rowH * 3, null, false);
        rowLabel(g, t, x, yy, w, 0, "Chunk optimizer", Perf.uploads ? "Builds chunks faster and spreads uploads over frames." : "Builds chunks faster and limits water and glass sorting.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.chunkOptimizer, "s-chunks", () -> c.chunkOptimizer = !c.chunkOptimizer);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Chunk loading", c.chunkOptimizer ? Math.round(Perf.chunkBudget() / 1e5) / 10.0 + " ms a tick for new chunks." : "Uses the Minecraft default.");
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, Perf.LOADING, c.chunkLoading, i -> c.chunkLoading = i, "s-loading");
        yy += rowH;
        int unloads = Perf.unloadLimit();
        rowLabel(g, t, x, yy, w, 2, "Unloads per tick", !c.chunkOptimizer || unloads == Integer.MAX_VALUE ? "No limit. Singleplayer worlds only." : "Up to " + unloads + " chunks. Singleplayer worlds only.");
        segmented(g, t, x + w - 12, yy + rowH / 2f - 9, Perf.UNLOADS, c.unloads, i -> c.unloads = i, "s-unloads");
        yy += rowH + 12;

        yy = section(g, t, x, yy, "Memory and threads");
        card(g, t, x, yy, w, rowH * 4, null, false);
        rowLabel(g, t, x, yy, w, 0, "Auto adjust", "Eases off when TPS drops or memory runs low.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.autoAdjust, "s-auto", () -> c.autoAdjust = !c.autoAdjust);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 1, "Smart cache", "Keeps lookups in memory and frees them when memory runs low.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.smartCache, "s-cache", () -> c.smartCache = !c.smartCache);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 2, "Thread priority", "Puts the game ahead of background work.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.threads, "s-threads", () -> c.threads = !c.threads);
        yy += rowH;
        rowLabel(g, t, x, yy, w, 3, "Background FPS", Perf.DYNAMIC_FPS ? "Dynamic FPS handles this." : "Caps FPS at " + tier.backgroundFps + " when you tab out.");
        toggle(g, t, x + w - 36, yy + rowH / 2f - 6.5f, c.backgroundFps, "s-bgfps", () -> c.backgroundFps = !c.backgroundFps);
        yy += rowH;
        List<String> found = Perf.detected();
        String mods = found.isEmpty() ? "No other optimization mods found. Zip turns off its own copy of a feature when one is." : "Working with " + String.join(", ", found) + ".";
        lines(g, mods, Draw.SMALL, x + 12, yy + 8, w - 24, t.muted(), 2, 1f);
        yy += 30;
        return yy - y;
    }

    private void vital(Canvas g, Theme t, float x, float y, float w, String label, String value, int grade, int kind) {
        float h = 60;
        card(g, t, x, y, w, h, null, false);
        if (!visible(y, h)) return;
        Draw.string(g, Draw.ui(label, Draw.SMALL_SEMI), x + 10, y + 8, t.faint(), 1f, false);
        Draw.string(g, Draw.ui(value, Draw.SEMI, 1.45f), x + 10, y + 19, grade < 0 ? t.text() : Modules.health(grade), 1.45f, false);
        int n = Auto.filled();
        float top = kind == 1 ? 20 : 1;
        if (kind == 0) {
            top = 0;
            for (int i = 0; i < n; i++) top = Math.max(top, Auto.fps(i));
        }
        if (n == 0 || top <= 0) return;
        float gx = x + 10;
        float gw = w - 20;
        float gh = 13;
        float gy = y + h - gh - 8;
        float bar = gw / Auto.SAMPLES;
        for (int i = 0; i < n; i++) {
            float v = kind == 0 ? Auto.fps(i) : kind == 1 ? Auto.tpsAt(i) : Auto.ramAt(i);
            float bh = Math.max(1, Math.min(1f, v / top) * gh);
            int color = i == n - 1 ? Modules.health(Math.max(grade, 0)) : t.track();
            Draw.rect(g, gx + gw - (n - i) * bar, gy + gh - bh, Math.max(0.5f, bar - 0.5f), bh, 0, color);
        }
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
        if (!visible(y, h)) return;
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        float a = anim("b" + key, hover, 18);
        float f = anim("f" + key, filled, 14);
        int base = Draw.mix(t.button(), t.buttonHover(), a);
        Draw.rect(g, x, y, w, h, 5, Draw.mix(base, t.accent(), f));
        if (f < 1) Draw.outline(g, x, y, w, h, 5, Draw.withAlpha(Draw.mix(t.buttonEdge(), 0xFFFFFFFF, a * 0.4f), ((t.buttonEdge() >>> 24) / 255f) * (1 - f)));
        int text = Draw.mix(t.text(), t.onAccent(), f);
        Draw.centered(g, label, x + w / 2f, y + h / 2f - 4f, text, 1f, false);
        hit(x, y, w, h, action, true);
    }

    private void keyButton(Canvas g, Theme t, KeyMapping mapping, float right, float y, String key) {
        if (mapping == null) return;
        boolean active = listening == mapping;
        String name = active ? "Press a key…" : mapping.isUnbound() ? "Not set" : mapping.getTranslatedKeyMessage().getString();
        Component label = Draw.ui(name, Draw.SEMI);
        float w = Math.max(64, Draw.width(label) + 20);
        button(g, t, label, right - w, y, w, 16, active, key, () -> listening = active ? null : mapping);
    }

    private void toggle(Canvas g, Theme t, float x, float y, boolean on, String key, Runnable flip) {
        if (!visible(y, 13)) return;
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
        float total = 4;
        for (String label : labels) total += Draw.width(Draw.ui(label, Draw.SEMI)) + 18;
        segmentedLeft(g, t, right - total, y, labels, selected, set, key);
    }

    private void segmentedLeft(Canvas g, Theme t, float x, float y, String[] labels, int selected, IntConsumer set, String key) {
        if (!visible(y, 18)) return;
        float[] ws = new float[labels.length];
        Component[] cs = new Component[labels.length];
        float total = 4;
        for (int i = 0; i < labels.length; i++) {
            cs[i] = Draw.ui(labels[i], Draw.SEMI);
            ws[i] = Draw.width(cs[i]) + 18;
            total += ws[i];
        }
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
        if (!visible(y, 12)) return;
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
        if (!visible(y, 14)) return;
        float f = (value - min) / (max - min);
        Draw.rect(g, x, y + 5, w, 4, 2, t.glass() ? 0x38FFFFFF : 0xFF4A4A4A);
        Draw.rect(g, x, y + 5, Math.max(4, w * f), 4, 2, t.accent());
        Draw.rect(g, x + w * f - 5, y + 2, 10, 10, 5, 0xFFFFFFFF);
        if (!t.glass()) Draw.outline(g, x + w * f - 5, y + 2, 10, 10, 5, 0x30000000);
        sliders.add(new Slider(x - 5, y, w + 10, 14, min, max, v -> {
            setter.set(v);
            Hud.invalidate();
        }));
    }

    private void lines(Canvas g, String text, String font, float x, float y, float w, int color, int max, float size) {
        if (y > clipBottom || y + max * 10 < clipTop) return;
        String variant = Draw.variant(font, size);
        String key = text + "|" + (int) w + "|" + size + "|" + variant;
        List<FormattedCharSequence> split = wraps.computeIfAbsent(key, k -> minecraft.font.split(Draw.ui(text, font, size), (int) (w / size)));
        for (int i = 0; i < Math.min(max, split.size()); i++) {
            Draw.sequence(g, split.get(i), x, y + i * 10 * size, color, size);
        }
    }

    private boolean visible(float y, float h) {
        return y + h > clipTop && y < clipBottom || clipTop == clipBottom;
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

    private void bind(Object key) {
        KeyMapping mapping = listening;
        listening = null;
        if (mapping == null) return;
        Gfx.bind(mapping, key);
    }

    @Override
    protected boolean onClick(double rawX, double rawY, int button) {
        double mx = rawX / ui;
        double my = rawY / ui;
        if (listening != null && button >= 3) {
            bind(Gfx.mouseKey(button));
            return true;
        }
        if (button != 0) return false;
        for (Slider s : sliders) {
            if (inside(mx, my, s.x, s.y, s.w, s.h)) {
                activeSlider = s;
                drag(mx);
                return true;
            }
        }
        KeyMapping before = listening;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (inside(mx, my, h.x, h.y, h.w, h.h)) {
                h.action.run();
                if (listening == before) listening = null;
                return true;
            }
        }
        listening = null;
        float[] p = panel();
        if (inside(mx, my, p[0] + p[2] / 2f - 38, p[1] + p[3] - 19, 76, 16)) {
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
    protected boolean onDrag(double rawX, double rawY, double dx, double dy) {
        if (activeSlider != null) {
            drag(rawX / ui);
            return true;
        }
        if (movingPanel) {
            panelDX = Math.max(-vw / 2f + 60, Math.min(vw / 2f - 60, panelDX + (float) (dx / ui)));
            panelDY = Math.max(-vh / 2f + 40, Math.min(vh / 2f - 40, panelDY + (float) (dy / ui)));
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
    protected boolean onKey(int key, int scancode, boolean escape, boolean menuKey) {
        if (listening != null) {
            if (escape) listening = null;
            else if (key == InputConstants.KEY_BACKSPACE || key == InputConstants.KEY_DELETE) bind(Gfx.unbound());
            else bind(Gfx.keyboardKey(key, scancode));
            return true;
        }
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
        Draw.ui = 1f;
        Gfx.open(parent);
    }
}
