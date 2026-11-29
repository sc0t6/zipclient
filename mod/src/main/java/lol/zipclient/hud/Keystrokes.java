package lol.zipclient.hud;

import lol.zipclient.ZipClient;
import lol.zipclient.platform.Canvas;
import lol.zipclient.ui.Draw;
import lol.zipclient.ui.Theme;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class Keystrokes extends Module {
    private static final float KEY = 22;
    private static final float GAP = 2;
    private final float[] fade = new float[7];
    private final java.util.Map<String, String> names = new java.util.HashMap<>();
    private final String[] cps = new String[64];
    private long last;

    Keystrokes() {
        super("keystrokes", "Keystrokes", "Shows the keys and mouse buttons you press.", Category.PVP,
                new Flag("mouse", "Mouse buttons", "Show left and right click.", true),
                new Flag("cps", "CPS on mouse", "Write clicks per second under each button.", true),
                new Flag("space", "Space bar", "Show the jump key.", true));
    }

    @Override
    public Kind kind() {
        return Kind.CUSTOM;
    }

    @Override
    public float baseWidth() {
        return KEY * 3 + GAP * 2;
    }

    @Override
    public float baseHeight() {
        float h = KEY * 2 + GAP;
        if (flag("mouse")) h += GAP + KEY;
        if (flag("space")) h += GAP + 12;
        return h;
    }

    @Override
    public void render(Canvas g, float x, float y, float sc) {
        Minecraft mc = Minecraft.getInstance();
        var o = mc.options;
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1e9f);
        last = now;
        boolean[] down = {o.keyUp.isDown(), o.keyLeft.isDown(), o.keyDown.isDown(), o.keyRight.isDown(), o.keyAttack.isDown(), o.keyUse.isDown(), o.keyJump.isDown()};
        for (int i = 0; i < fade.length; i++) {
            float target = down[i] ? 1 : 0;
            fade[i] += (target - fade[i]) * Math.min(1, dt * (down[i] ? 30 : 10));
        }
        float k = KEY * sc;
        float gp = GAP * sc;
        key(g, x + k + gp, y, k, k, name(o.keyUp), null, fade[0], sc);
        float row = y + k + gp;
        key(g, x, row, k, k, name(o.keyLeft), null, fade[1], sc);
        key(g, x + k + gp, row, k, k, name(o.keyDown), null, fade[2], sc);
        key(g, x + (k + gp) * 2, row, k, k, name(o.keyRight), null, fade[3], sc);
        row += k + gp;
        float full = baseWidth() * sc;
        if (flag("mouse")) {
            float half = (full - gp) / 2f;
            boolean cps = flag("cps");
            key(g, x, row, half, k, "LMB", cps ? cps(Tracker.leftCps()) : null, fade[4], sc);
            key(g, x + half + gp, row, half, k, "RMB", cps ? cps(Tracker.rightCps()) : null, fade[5], sc);
            row += k + gp;
        }
        if (flag("space")) {
            float h = 12 * sc;
            key(g, x, row, full, h, null, null, fade[6], sc);
            int color = Draw.mix(config().color, Theme.current().onAccent(), fade[6]);
            Draw.rect(g, x + full / 2f - 12 * sc, row + h / 2f - 0.75f * sc, 24 * sc, 1.5f * sc, 0.75f * sc, color);
        }
    }

    private String name(KeyMapping mapping) {
        return names.computeIfAbsent(mapping.saveString(), k -> {
            String s = mapping.getTranslatedKeyMessage().getString();
            return s.length() > 3 ? s.substring(0, 3) : s;
        });
    }

    private String cps(int n) {
        if (n < 0 || n >= cps.length) return n + " CPS";
        if (cps[n] == null) cps[n] = n + " CPS";
        return cps[n];
    }

    private void key(Canvas g, float x, float y, float w, float h, String label, String sub, float pressed, float sc) {
        Theme t = Theme.current();
        boolean bg = config().background;
        if (bg) Hud.backdrop(g, t, x, y, w, h, sc);
        if (pressed > 0.01f) Draw.rect(g, x, y, w, h, 4 * sc, Draw.withAlpha(t.accent(), 0.85f * pressed));
        int color = Draw.mix(config().color, t.onAccent(), pressed);
        boolean shadow = ZipClient.config().textShadow && pressed < 0.5f;
        if (label != null) {
            Component c = Draw.text(label, Draw.SEMI, sc);
            float ty = sub == null ? y + h / 2f - 4 * sc : y + 4 * sc;
            Draw.string(g, c, x + w / 2f - Draw.width(c) * sc / 2f, ty, color, sc, shadow);
        }
        if (sub != null) {
            Component c = Draw.text(sub, Draw.SMALL, sc);
            Draw.string(g, c, x + w / 2f - Draw.width(c) * sc / 2f, y + 13 * sc, Draw.withAlpha(color, 0.8f), sc, shadow);
        }
    }
}
