package lol.zipclient.hud;

import lol.zipclient.ZipClient;
import lol.zipclient.platform.Canvas;
import lol.zipclient.ui.Draw;
import lol.zipclient.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class Compass extends Module {
    private static final String[] NAMES = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    Compass() {
        super("compass", "Compass", "A heading bar that shows where you face.", Category.INFO,
                new Flag("degrees", "Show degrees", "Write your exact heading under the bar.", true));
    }

    @Override
    public Kind kind() {
        return Kind.CUSTOM;
    }

    @Override
    public float baseWidth() {
        return 150;
    }

    @Override
    public float baseHeight() {
        return flag("degrees") ? 27 : 16;
    }

    @Override
    public void render(Canvas g, float x, float y, float sc) {
        Minecraft mc = Minecraft.getInstance();
        Theme t = Theme.current();
        float w = baseWidth() * sc;
        float h = baseHeight() * sc;
        if (config().background) Hud.backdrop(g, t, x, y, w, h, sc);
        float yaw = mc.player == null ? 0 : mc.player.getYRot();
        float bearing = ((yaw + 180) % 360 + 360) % 360;
        float half = w / 2f - 8 * sc;
        float per = half / 90f;
        float cx = x + w / 2f;
        int color = config().color;
        boolean shadow = ZipClient.config().textShadow;
        int start = (int) Math.floor((bearing - 90) / 15f) * 15;
        for (int d = start; d <= bearing + 90; d += 15) {
            float dx = (d - bearing) * per;
            if (Math.abs(dx) > half) continue;
            float fade = 1 - (dx * dx) / (half * half) * 0.85f;
            int a = Draw.withAlpha(color, ((color >>> 24) / 255f) * fade);
            int deg = ((d % 360) + 360) % 360;
            if (deg % 45 == 0) {
                Component label = Draw.text(NAMES[deg / 45], deg % 90 == 0 ? Draw.SEMI : Draw.BODY, sc);
                Draw.string(g, label, cx + dx - Draw.width(label) * sc / 2f, y + 4 * sc, a, sc, shadow);
            } else {
                Draw.rect(g, cx + dx - 0.5f * sc, y + 6 * sc, Math.max(1f / Draw.scale(), sc), 4 * sc, 0, a);
            }
        }
        Draw.rect(g, cx - 1 * sc, y + 1.5f * sc, 2 * sc, 2 * sc, sc, t.accent());
        if (flag("degrees")) {
            int deg = Math.round(bearing) % 360;
            Component text = Draw.text(NAMES[Math.round(deg / 45f) % 8] + "  " + deg + "°", Draw.BODY, sc);
            Draw.string(g, text, cx - Draw.width(text) * sc / 2f, y + 15.5f * sc, color, sc, shadow);
        }
    }
}
