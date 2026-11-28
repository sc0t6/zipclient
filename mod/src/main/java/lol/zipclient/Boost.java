package lol.zipclient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

public final class Boost {
    private static final String[] KNOWN = {
            "sodium", "lithium", "ferritecore", "immediatelyfast", "entityculling", "moreculling", "badoptimizations",
            "modernfix", "dynamic_fps", "c2me", "scalablelux", "krypton", "iris", "noisium", "asyncparticles", "threadtweak"
    };
    private static List<String> detected;

    private Boost() {
    }

    public static List<String> detected() {
        if (detected == null) {
            List<String> out = new ArrayList<>();
            for (String id : KNOWN) {
                FabricLoader.getInstance().getModContainer(id).ifPresent(c -> out.add(c.getMetadata().getName()));
            }
            detected = out;
        }
        return detected;
    }

    public static boolean active() {
        return ZipClient.config().boostBackup != null;
    }

    public static void apply() {
        Options o = Minecraft.getInstance().options;
        Map<String, String> backup = new LinkedHashMap<>();
        backup.put("shadows", o.entityShadows().get().toString());
        backup.put("particles", o.particles().get().name());
        backup.put("clouds", o.cloudStatus().get().name());
        backup.put("blend", o.biomeBlendRadius().get().toString());
        o.entityShadows().set(false);
        if (o.particles().get().name().equals("ALL")) named(o.particles(), "DECREASED");
        if (o.cloudStatus().get().name().equals("FANCY")) named(o.cloudStatus(), "FAST");
        if (o.biomeBlendRadius().get() > 2) o.biomeBlendRadius().set(2);
        o.save();
        ZipClient.config().boostBackup = backup;
        ZipClient.config().save();
    }

    private static <T extends Enum<T>> void named(OptionInstance<T> option, String name) {
        option.set(Enum.valueOf(option.get().getDeclaringClass(), name));
    }

    public static void undo() {
        Map<String, String> b = ZipClient.config().boostBackup;
        if (b == null) return;
        Options o = Minecraft.getInstance().options;
        try {
            o.entityShadows().set(Boolean.parseBoolean(b.getOrDefault("shadows", "true")));
            named(o.particles(), b.getOrDefault("particles", "ALL"));
            named(o.cloudStatus(), b.getOrDefault("clouds", "FANCY"));
            o.biomeBlendRadius().set(Integer.parseInt(b.getOrDefault("blend", "2")));
        } catch (RuntimeException e) {
            ZipClient.LOG.warn("Could not restore video settings", e);
        }
        o.save();
        ZipClient.config().boostBackup = null;
        ZipClient.config().save();
    }
}
