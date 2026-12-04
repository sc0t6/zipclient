package lol.zipclient.ui;

import lol.zipclient.platform.Canvas;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import lol.zipclient.ZipClient;
import lol.zipclient.platform.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

public final class Draw {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final Map<Integer, Object> CIRCLES = new HashMap<>();
    private static final Map<Slice, Object> SLICES = new HashMap<>();
    private static final LinkedHashMap<Box, Object> BOXES = new LinkedHashMap<>(64, 0.75f, true);
    private static final Map<String, Component> TEXTS = new HashMap<>();
    private static final Map<Component, Integer> WIDTHS = new IdentityHashMap<>();
    public static final String BODY = "inter";
    public static final String SEMI = "inter_semibold";
    public static final String BOLD = "inter_bold";
    public static final String SMALL = "inter_small";
    public static final String SMALL_SEMI = "inter_small_semibold";
    public static final Object ICON_HOME = icon("home");
    public static final Object ICON_MODULES = icon("modules");
    public static final Object ICON_SETTINGS = icon("settings");
    public static final Object ICON_LAYERS = icon("layers");
    public static final Object ICON_PERFORMANCE = icon("performance");
    private static final String[] LOGO = {
            ".......##..........",
            "...................",
            "######.##.#####....",
            "...##..##.##..##...",
            "..##...##.##..##...",
            ".##....##.#####..##",
            "######.##.##.....##",
            "..........##.......",
            "..........##......."
    };
    private static final float[] SHARPNESS = {2, 2.5f, 3, 3.5f, 4, 4.5f, 5, 5.5f, 6, 7, 8};
    private static final String[] TAGS = {"2", "2p5", "3", "3p5", "4", "4p5", "5", "5p5", "6", "7", "8"};
    public static float alpha = 1f;
    public static float ui = 1f;
    public static boolean cache;
    private static int boxes;

    private record Slice(int r, int fill, int edge, int light) {
    }

    private record Box(int w, int h, int r, int fill, int edge, int light) {
    }

    private Draw() {
    }

    public static void clearCaches() {
        TEXTS.clear();
        WIDTHS.clear();
    }

    private static Object icon(String name) {
        return Gfx.texture(ZipClient.ID, "textures/gui/" + name + ".png");
    }

    public static float scale() {
        return Gfx.guiScale() * ui;
    }

    public static String variant(String font, float size) {
        float want = scale() * size;
        int best = 0;
        for (int i = 1; i < SHARPNESS.length; i++) {
            if (Math.abs(SHARPNESS[i] - want) < Math.abs(SHARPNESS[best] - want)) best = i;
        }
        return font + "_" + TAGS[best];
    }

    public static float snap(float v) {
        float s = scale();
        return Math.round(v * s) / s;
    }

    public static void push(Canvas g) {
        g.push();
    }

    public static void pop(Canvas g) {
        g.pop();
    }

    public static void move(Canvas g, float x, float y, float size) {
        g.translate(x, y);
        if (size != 1f) g.scale(size, size);
    }

    private static void real(Canvas g) {
        float s = scale();
        g.push();
        g.scale(1f / s, 1f / s);
    }

    public static int fade(int c) {
        if (alpha >= 1f) return c;
        int a = Math.round((c >>> 24) * alpha);
        return (a << 24) | (c & 0xFFFFFF);
    }

    public static int withAlpha(int c, float a) {
        return (Math.round(Math.max(0, Math.min(1, a)) * 255) << 24) | (c & 0xFFFFFF);
    }

    public static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int aa = a >>> 24, ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int ba = b >>> 24, br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    private static Object circle(int r, int ring) {
        int key = r << 8 | ring;
        Object cached = CIRCLES.get(key);
        if (cached != null) return cached;
        int d = r * 2;
        int[] img = new int[d * d];
        float inner = ring > 0 ? r - ring : -1;
        for (int y = 0; y < d; y++) {
            for (int x = 0; x < d; x++) {
                int hits = 0;
                for (int sy = 0; sy < 4; sy++) {
                    for (int sx = 0; sx < 4; sx++) {
                        float px = x + (sx + 0.5f) / 4f - r;
                        float py = y + (sy + 0.5f) / 4f - r;
                        float dist = (float) Math.sqrt(px * px + py * py);
                        if (dist <= r && dist >= inner) hits++;
                    }
                }
                img[y * d + x] = (hits * 255 / 16) << 24 | 0xFFFFFF;
            }
        }
        Object id = Gfx.dynamic(ZipClient.ID, "dyn/circle_" + r + "_" + ring, d, d, img);
        CIRCLES.put(key, id);
        return id;
    }

    private static int over(int dst, int src, float cover) {
        float sa = (src >>> 24) / 255f * cover;
        if (sa <= 0) return dst;
        float da = (dst >>> 24) / 255f;
        float oa = sa + da * (1 - sa);
        if (oa <= 0) return 0;
        int r = Math.round(((src >> 16 & 255) * sa + (dst >> 16 & 255) * da * (1 - sa)) / oa);
        int gr = Math.round(((src >> 8 & 255) * sa + (dst >> 8 & 255) * da * (1 - sa)) / oa);
        int b = Math.round(((src & 255) * sa + (dst & 255) * da * (1 - sa)) / oa);
        return Math.round(oa * 255) << 24 | r << 16 | gr << 8 | b;
    }

    private static Object slice(int r, int fill, int edge, int light) {
        Slice key = new Slice(r, fill, edge, light);
        Object cached = SLICES.get(key);
        if (cached != null || SLICES.size() > 256) return cached;
        int d = r * 2 + 1;
        Object id = Gfx.dynamic(ZipClient.ID, "dyn/slice_" + SLICES.size(), d, d, shape(d, d, r, fill, edge, light));
        SLICES.put(key, id);
        return id;
    }

    private static Object box(int w, int h, int r, int fill, int edge, int light) {
        if (w * h > 65536) return null;
        Box key = new Box(w, h, r, fill, edge, light);
        Object cached = BOXES.get(key);
        if (cached != null) return cached;
        if (BOXES.size() >= 64) {
            Iterator<Object> it = BOXES.values().iterator();
            Gfx.release(it.next());
            it.remove();
        }
        Object id = Gfx.dynamic(ZipClient.ID, "dyn/box_" + boxes++, w, h, shape(w, h, r, fill, edge, light));
        BOXES.put(key, id);
        return id;
    }

    private static int[] shape(int w, int h, int r, int fill, int edge, int light) {
        float hw = w / 2f, hh = h / 2f;
        int[] img = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int in = 0;
                int ring = 0;
                for (int sy = 0; sy < 4; sy++) {
                    for (int sx = 0; sx < 4; sx++) {
                        float qx = Math.abs(x + (sx + 0.5f) / 4f - hw) - (hw - r);
                        float qy = Math.abs(y + (sy + 0.5f) / 4f - hh) - (hh - r);
                        float ox = Math.max(qx, 0), oy = Math.max(qy, 0);
                        float dist = (float) Math.sqrt(ox * ox + oy * oy) + Math.min(Math.max(qx, qy), 0) - r;
                        if (dist <= 0) {
                            in++;
                            if (dist >= -1) ring++;
                        }
                    }
                }
                int c = over(0, fill, in / 16f);
                if (edge != 0) c = over(c, edge, ring / 16f);
                if (light != 0 && y == 0 && x >= r && x < w - r) c = over(c, light, 1);
                img[y * w + x] = c;
            }
        }
        return img;
    }

    private static void nine(Canvas g, Object tex, int x0, int y0, int x1, int y1, int r, int color) {
        int d = r * 2 + 1;
        int iw = x1 - x0 - r * 2;
        int ih = y1 - y0 - r * 2;
        g.blit(tex, x0, y0, 0, 0, r, r, r, r, d, d, color);
        g.blit(tex, x1 - r, y0, r + 1, 0, r, r, r, r, d, d, color);
        g.blit(tex, x0, y1 - r, 0, r + 1, r, r, r, r, d, d, color);
        g.blit(tex, x1 - r, y1 - r, r + 1, r + 1, r, r, r, r, d, d, color);
        if (iw > 0) {
            g.blit(tex, x0 + r, y0, r, 0, iw, r, 1, r, d, d, color);
            g.blit(tex, x0 + r, y1 - r, r, r + 1, iw, r, 1, r, d, d, color);
        }
        if (ih > 0) {
            g.blit(tex, x0, y0 + r, 0, r, r, ih, r, 1, d, d, color);
            g.blit(tex, x1 - r, y0 + r, r + 1, r, r, ih, r, 1, d, d, color);
        }
        if (iw > 0 && ih > 0) g.blit(tex, x0 + r, y0 + r, r, r, iw, ih, 1, 1, d, d, color);
    }

    private static void quad(Canvas g, Object tex, int x, int y, int u, int v, int r, int color) {
        int d = r * 2;
        g.blit(tex, x, y, u, v, r, r, r, r, d, d, color);
    }

    private static void corners(Canvas g, Object tex, int x0, int y0, int x1, int y1, int r, int color) {
        quad(g, tex, x0, y0, 0, 0, r, color);
        quad(g, tex, x1 - r, y0, r, 0, r, color);
        quad(g, tex, x0, y1 - r, 0, r, r, color);
        quad(g, tex, x1 - r, y1 - r, r, r, r, color);
    }

    public static void rect(Canvas g, float x, float y, float w, float h, float r, int color) {
        color = fade(color);
        if ((color >>> 24) == 0 || w <= 0 || h <= 0) return;
        float s = scale();
        int x0 = Math.round(x * s), y0 = Math.round(y * s), x1 = Math.round((x + w) * s), y1 = Math.round((y + h) * s);
        int rr = Math.min(Math.round(r * s), Math.min(x1 - x0, y1 - y0) / 2);
        real(g);
        Object whole = cache && rr > 0 ? box(x1 - x0, y1 - y0, rr, 0xFFFFFFFF, 0, 0) : null;
        Object tex = rr > 0 && whole == null ? slice(rr, 0xFFFFFFFF, 0, 0) : null;
        if (whole != null) {
            g.blit(whole, x0, y0, 0, 0, x1 - x0, y1 - y0, x1 - x0, y1 - y0, x1 - x0, y1 - y0, color);
        } else if (rr <= 0) {
            g.fill(x0, y0, x1, y1, color);
        } else if (tex != null) {
            nine(g, tex, x0, y0, x1, y1, rr, color);
        } else {
            corners(g, circle(rr, 0), x0, y0, x1, y1, rr, color);
            g.fill(x0 + rr, y0, x1 - rr, y1, color);
            g.fill(x0, y0 + rr, x0 + rr, y1 - rr, color);
            g.fill(x1 - rr, y0 + rr, x1, y1 - rr, color);
        }
        pop(g);
    }

    public static void outline(Canvas g, float x, float y, float w, float h, float r, int color) {
        color = fade(color);
        if ((color >>> 24) == 0 || w <= 0 || h <= 0) return;
        float s = scale();
        int x0 = Math.round(x * s), y0 = Math.round(y * s), x1 = Math.round((x + w) * s), y1 = Math.round((y + h) * s);
        int rr = Math.max(1, Math.min(Math.round(r * s), Math.min(x1 - x0, y1 - y0) / 2));
        real(g);
        corners(g, circle(rr, 1), x0, y0, x1, y1, rr, color);
        g.fill(x0 + rr, y0, x1 - rr, y0 + 1, color);
        g.fill(x0 + rr, y1 - 1, x1 - rr, y1, color);
        g.fill(x0, y0 + rr, x0 + 1, y1 - rr, color);
        g.fill(x1 - 1, y0 + rr, x1, y1 - rr, color);
        pop(g);
    }

    public static void topLight(Canvas g, float x, float y, float w, float r, int color) {
        color = fade(color);
        if ((color >>> 24) == 0) return;
        float s = scale();
        int x0 = Math.round((x + r * 0.8f) * s), x1 = Math.round((x + w - r * 0.8f) * s), y0 = Math.round(y * s);
        if (x1 <= x0) return;
        real(g);
        int quarter = (x1 - x0) / 4;
        int clear = color & 0xFFFFFF;
        horizontal(g, x0, y0, x0 + quarter, y0 + 1, clear, color);
        g.fill(x0 + quarter, y0, x1 - quarter, y0 + 1, color);
        horizontal(g, x1 - quarter, y0, x1, y0 + 1, color, clear);
        pop(g);
    }

    private static void horizontal(Canvas g, int x0, int y0, int x1, int y1, int from, int to) {
        int steps = Math.max(1, Math.min(8, x1 - x0));
        for (int i = 0; i < steps; i++) {
            int a = x0 + (x1 - x0) * i / steps;
            int b = x0 + (x1 - x0) * (i + 1) / steps;
            g.fill(a, y0, b, y1, mix(from, to, (i + 0.5f) / steps));
        }
    }

    public static void shadow(Canvas g, float x, float y, float w, float h, float r, int strength) {
        for (int i = 1; i <= 4; i++) {
            float grow = i * 2.5f;
            rect(g, x - grow, y - grow + 3, w + grow * 2, h + grow * 2, r + grow, (strength / i) << 24);
        }
    }

    public static void sheen(Canvas g, float x, float y, float w, float h, float r, int color) {
        color = fade(color);
        if ((color >>> 24) == 0) return;
        float s = scale();
        int x0 = Math.round(x * s), y0 = Math.round(y * s), x1 = Math.round((x + w) * s), y1 = Math.round((y + h) * s);
        int rr = Math.min(Math.round(r * s), (x1 - x0) / 2);
        if (y1 - y0 <= rr) return;
        real(g);
        if (rr > 0) {
            Object tex = circle(rr, 0);
            quad(g, tex, x0, y0, 0, 0, rr, color);
            quad(g, tex, x1 - rr, y0, rr, 0, rr, color);
            g.fill(x0 + rr, y0, x1 - rr, y0 + rr, color);
        }
        g.gradient(x0, y0 + rr, x1, y1, color, color & 0xFFFFFF);
        pop(g);
    }

    public static void glass(Canvas g, float x, float y, float w, float h, float r, int tint, int edge, boolean sheen) {
        if (!sheen && w > 0 && h > 0) {
            float s = scale();
            int x0 = Math.round(x * s), y0 = Math.round(y * s), x1 = Math.round((x + w) * s), y1 = Math.round((y + h) * s);
            int rr = Math.min(Math.round(r * s), Math.min(x1 - x0, y1 - y0) / 2);
            int light = mix(edge, 0xFFFFFFFF, 0.45f);
            Object whole = cache && rr > 0 ? box(x1 - x0, y1 - y0, rr, tint, edge, light) : null;
            if (whole != null) {
                real(g);
                g.blit(whole, x0, y0, 0, 0, x1 - x0, y1 - y0, x1 - x0, y1 - y0, x1 - x0, y1 - y0, fade(0xFFFFFFFF));
                pop(g);
                return;
            }
            Object tex = rr > 0 ? slice(rr, tint, edge, light) : null;
            if (tex != null) {
                real(g);
                nine(g, tex, x0, y0, x1, y1, rr, fade(0xFFFFFFFF));
                pop(g);
                return;
            }
        }
        rect(g, x, y, w, h, r, tint);
        if (sheen) sheen(g, x + 1, y + 1, w - 2, Math.max(r * 2, h * 0.5f), Math.max(1, r - 1), 0x12FFFFFF);
        outline(g, x, y, w, h, r, edge);
        topLight(g, x, y, w, r, mix(edge, 0xFFFFFFFF, 0.45f));
    }

    public static Component text(String s, String font) {
        return text(s, font, 1f);
    }

    public static Component text(String s, String font, float size) {
        return cached(s, ZipClient.config().zipFont ? variant(font, size) : null);
    }

    public static Component ui(String s, String font) {
        return ui(s, font, 1f);
    }

    public static Component ui(String s, String font, float size) {
        return cached(s, variant(font, size));
    }

    private static Component cached(String s, String font) {
        String key = font == null ? s : font + '\u0000' + s;
        Component c = TEXTS.get(key);
        if (c == null) {
            if (TEXTS.size() > 2048) clearCaches();
            c = font == null ? Component.literal(s) : Gfx.text(s, ZipClient.ID, font);
            TEXTS.put(key, c);
        }
        return c;
    }

    public static int width(Component c) {
        Integer w = WIDTHS.get(c);
        if (w == null) {
            if (WIDTHS.size() > 2048) WIDTHS.clear();
            w = MC.font.width(c);
            WIDTHS.put(c, w);
        }
        return w;
    }

    public static void string(Canvas g, Component c, float x, float y, int color, float size, boolean shadow) {
        color = fade(color);
        if ((color >>> 24) < 8) return;
        x = snap(x);
        y = snap(y);
        if (size == 1f && x == (int) x && y == (int) y) {
            g.text(c, (int) x, (int) y, color, shadow);
            return;
        }
        push(g);
        move(g, x, y, size);
        g.text(c, 0, 0, color, shadow);
        pop(g);
    }

    public static void sequence(Canvas g, FormattedCharSequence c, float x, float y, int color, float size) {
        color = fade(color);
        if ((color >>> 24) < 8) return;
        x = snap(x);
        y = snap(y);
        push(g);
        move(g, x, y, size);
        g.text(c, 0, 0, color, false);
        pop(g);
    }

    public static void plain(Canvas g, String text, float x, float y, int color, float size) {
        push(g);
        move(g, x, y, size);
        g.text(text, 0, 0, color, true);
        pop(g);
    }

    public static void centered(Canvas g, Component c, float cx, float y, int color, float size, boolean shadow) {
        string(g, c, cx - width(c) * size / 2f, y, color, size, shadow);
    }

    public static void face(Canvas g, float x, float y, float size) {
        float s = scale();
        real(g);
        g.face(Math.round(x * s), Math.round(y * s), Math.round(size * s));
        pop(g);
    }

    public static void icon(Canvas g, Object tex, float x, float y, float size, int color) {
        color = fade(color);
        if ((color >>> 24) == 0) return;
        float s = scale();
        int px = Math.round(size * s);
        real(g);
        g.blit(tex, Math.round(x * s), Math.round(y * s), 0, 0, px, px, 64, 64, 64, 64, color);
        pop(g);
    }

    public static float logoWidth(float pixel) {
        return LOGO[0].length() * pixel;
    }

    public static void logo(Canvas g, float x, float y, float pixel, int color) {
        color = fade(color);
        float s = scale();
        int p = Math.max(1, Math.round(pixel * s));
        int ox = Math.round(x * s), oy = Math.round(y * s);
        real(g);
        for (int row = 0; row < LOGO.length; row++) {
            String line = LOGO[row];
            int start = -1;
            for (int col = 0; col <= line.length(); col++) {
                boolean on = col < line.length() && line.charAt(col) == '#';
                if (on && start < 0) start = col;
                if (!on && start >= 0) {
                    g.fill(ox + start * p, oy + row * p, ox + col * p, oy + (row + 1) * p, color);
                    start = -1;
                }
            }
        }
        pop(g);
    }
}
