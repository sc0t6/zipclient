package lol.zipclient.hud;

import java.util.List;
import lol.zipclient.Config;
import lol.zipclient.ZipClient;
import lol.zipclient.platform.Canvas;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

public abstract class Module {
    public enum Kind { TEXT, CUSTOM, VANILLA, EFFECT }

    public enum Category {
        INFO("Info"), PVP("PvP"), GAME("Game HUD"), VISUAL("Visual");

        public final String label;

        Category(String label) {
            this.label = label;
        }
    }

    public record Flag(String key, String label, String description, boolean fallback) {
    }

    public record Range(String key, String label, String description, float fallback, float[] values, String[] names) {
    }

    public final String id;
    public final String name;
    public final String description;
    public final Category category;
    public final List<Flag> flags;
    public KeyMapping key;
    String text = "";
    int width = -1;

    protected Module(String id, String name, String description, Category category, Flag... flags) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.category = category;
        this.flags = List.of(flags);
    }

    public Kind kind() {
        return Kind.TEXT;
    }

    public List<Range> ranges() {
        return List.of();
    }

    public boolean available() {
        return true;
    }

    public String unavailable() {
        return "";
    }

    public boolean placeable() {
        return kind() != Kind.EFFECT;
    }

    public Config.ModuleConfig config() {
        return ZipClient.config().module(id);
    }

    public boolean enabled() {
        return available() && config().enabled;
    }

    public void setEnabled(boolean on) {
        config().enabled = on;
        if (on) refresh(Minecraft.getInstance());
    }

    public boolean flag(String key) {
        for (Flag f : flags) {
            if (f.key.equals(key)) return config().flags.getOrDefault(key, f.fallback);
        }
        return false;
    }

    public void setFlag(String key, boolean value) {
        config().flags.put(key, value);
        refresh(Minecraft.getInstance());
    }

    public float value(String key) {
        for (Range r : ranges()) {
            if (r.key().equals(key)) return config().values.getOrDefault(key, r.fallback());
        }
        return 0;
    }

    public void setValue(String key, float value) {
        config().values.put(key, value);
    }

    public boolean perFrame() {
        return false;
    }

    public int tint(int base) {
        return base;
    }

    protected String compute(Minecraft mc) {
        return "";
    }

    public final void refresh(Minecraft mc) {
        if (kind() != Kind.TEXT) return;
        String next = mc.player == null ? sample() : compute(mc);
        if (!next.equals(text)) {
            text = next;
            width = -1;
        }
    }

    protected String sample() {
        return name;
    }

    public String text() {
        return text;
    }

    public float baseWidth() {
        return 0;
    }

    public float baseHeight() {
        return 0;
    }

    public void render(Canvas g, float x, float y, float scale) {
    }

    public float[] natural(int sw, int sh) {
        return null;
    }
}
