package lol.zipclient.hud;

import java.util.List;
import lol.zipclient.Config;
import lol.zipclient.ZipClient;
import net.minecraft.client.Minecraft;

public abstract class Module {
    public record Flag(String key, String label, String description, boolean fallback) {
    }

    public final String id;
    public final String name;
    public final String description;
    public final List<Flag> flags;
    String text = "";
    int width = -1;
    int color;

    protected Module(String id, String name, String description, Flag... flags) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.flags = List.of(flags);
    }

    public Config.ModuleConfig config() {
        return ZipClient.config().module(id);
    }

    public boolean enabled() {
        return config().enabled;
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

    public boolean perFrame() {
        return false;
    }

    public int tint(int base) {
        return base;
    }

    protected abstract String compute(Minecraft mc);

    public final void refresh(Minecraft mc) {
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
}
