package lol.zipclient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lol.zipclient.platform.Video;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;

public final class Perf {
    public enum Tier {
        POTATO("Potato", 15, 40, 24, 16, 48, 6, 16, 1.5),
        LOW("Low", 20, 100, 32, 24, 96, 7, 24, 2),
        MID("Mid", 30, 250, 48, 0, 192, 9, 32, 3),
        HIGH("High", 30, 800, 0, 0, 384, 11, 64, 4),
        EXTREME("Extreme", 30, 0, 0, 0, 0, 14, 0, 6);

        public final String label;
        public final int backgroundFps;
        public final int particlesPerTick;
        public final int blockEntityDistance;
        public final int particleDistance;
        public final int maxEntities;
        public final double chunkMs;
        public final int unloads;
        public final double uploadMs;

        Tier(String label, int backgroundFps, int particlesPerTick, int blockEntityDistance, int particleDistance, int maxEntities, double chunkMs, int unloads, double uploadMs) {
            this.label = label;
            this.backgroundFps = backgroundFps;
            this.particlesPerTick = particlesPerTick;
            this.blockEntityDistance = blockEntityDistance;
            this.particleDistance = particleDistance;
            this.maxEntities = maxEntities;
            this.chunkMs = chunkMs;
            this.unloads = unloads;
            this.uploadMs = uploadMs;
        }
    }

    public static final String[] PROFILES = {"Auto", "Potato", "Low", "Mid", "High", "Extreme"};
    public static final String[] LOADING = {"Auto", "Smooth", "Balanced", "Fast"};
    public static final String[] UNLOADS = {"Auto", "16", "32", "64", "All"};
    private static final double[] LOADING_MS = {0, 5, 7, 12};
    private static final int[] UNLOAD_COUNTS = {0, 16, 32, 64, 0};
    private static final float[] EASE = {1f, 0.75f, 0.5f, 0.35f};
    public static boolean uploads;
    private static final String[] KNOWN = {
            "sodium", "lithium", "ferritecore", "immediatelyfast", "entityculling", "moreculling", "badoptimizations",
            "modernfix", "dynamic_fps", "c2me", "scalablelux", "krypton", "iris", "noisium", "asyncparticles", "threadtweak"
    };
    private static final Map<String, Object[]> VIDEO = new LinkedHashMap<>();

    static {
        VIDEO.put("fps", new Object[]{260, 260, 260, 260, 260});
        VIDEO.put("vsync", new Object[]{false, false, false, false, false});
        VIDEO.put("render", new Object[]{6, 8, 12, 16, 24});
        VIDEO.put("simulation", new Object[]{5, 6, 8, 10, 12});
        VIDEO.put("graphics", new Object[]{"FAST", "FAST", "FANCY", "FANCY", "FANCY"});
        VIDEO.put("clouds", new Object[]{"OFF", "OFF", "FAST", "FANCY", "FANCY"});
        VIDEO.put("cloudRange", new Object[]{32, 32, 64, 96, 128});
        VIDEO.put("particles", new Object[]{"MINIMAL", "DECREASED", "DECREASED", "ALL", "ALL"});
        VIDEO.put("shadows", new Object[]{false, false, true, true, true});
        VIDEO.put("smooth", new Object[]{false, false, true, true, true});
        VIDEO.put("blend", new Object[]{0, 1, 2, 3, 5});
        VIDEO.put("mipmaps", new Object[]{0, 2, 4, 4, 4});
        VIDEO.put("entities", new Object[]{0.5, 0.75, 1.0, 1.25, 1.5});
        VIDEO.put("blur", new Object[]{0, 0, 3, 5, 5});
        VIDEO.put("leaves", new Object[]{false, false, true, true, true});
        VIDEO.put("transparency", new Object[]{false, false, false, false, false});
        VIDEO.put("weather", new Object[]{3, 5, 8, 10, 10});
        VIDEO.put("chunks", new Object[]{"NONE", "NONE", "NONE", "NONE", "NONE"});
    }

    public static final boolean DYNAMIC_FPS = FabricLoader.getInstance().isModLoaded("dynamic_fps");
    public static final boolean ENTITY_CULLING = FabricLoader.getInstance().isModLoaded("entityculling");
    private static final boolean PURE = pure();
    private static List<String> detected;
    private static Tier auto;
    private static String hardware = "";
    private static int spawned;
    private static double px;
    private static double py;
    private static double pz;
    private static boolean inWorld;
    private static boolean probed;

    private Perf() {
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

    private static boolean pure() {
        for (ModContainer m : FabricLoader.getInstance().getAllMods()) {
            String id = m.getMetadata().getId();
            if (m.getContainingMod().isPresent() || id.equals("minecraft") || id.equals("java") || id.equals("fabricloader") || id.equals("mixinextras")) continue;
            if (id.equals("fabric-api") || id.startsWith("fabric-") || id.equals(ZipClient.ID) || id.equals("modmenu")) continue;
            return false;
        }
        return true;
    }

    public static boolean alone() {
        return PURE;
    }

    public static boolean keepFramebuffer() {
        return PURE && ZipClient.config().fastRender;
    }

    public static boolean occlusion() {
        return !ENTITY_CULLING && ZipClient.config().occlusion;
    }

    public static int profile() {
        String p = ZipClient.config().profile;
        for (int i = 1; i < PROFILES.length; i++) if (PROFILES[i].equalsIgnoreCase(p)) return i;
        return 0;
    }

    public static void setProfile(int index) {
        ZipClient.config().profile = PROFILES[Math.max(0, Math.min(index, PROFILES.length - 1))].toLowerCase(Locale.ROOT);
        if (applied()) apply();
    }

    public static Tier tier() {
        int p = profile();
        if (p > 0) return Tier.values()[p - 1];
        return auto == null ? Tier.MID : auto;
    }

    public static Tier auto() {
        detect();
        return auto == null ? Tier.MID : auto;
    }

    public static String hardware() {
        detect();
        return hardware;
    }

    private static void detect() {
        if (probed) return;
        probed = true;
        String gpu;
        try {
            gpu = Video.gpu();
        } catch (RuntimeException | LinkageError e) {
            gpu = null;
        }
        int cores = Runtime.getRuntime().availableProcessors();
        long heap = Runtime.getRuntime().maxMemory() >> 20;
        int g = gpu == null || gpu.isBlank() ? 2 : gpuScore(gpu.toLowerCase(Locale.ROOT));
        int c = cores <= 2 ? 0 : cores <= 4 ? 1 : cores <= 6 ? 2 : cores <= 10 ? 3 : 4;
        int m = heap < 1400 ? 0 : heap < 2000 ? 1 : heap < 3000 ? 2 : heap < 5000 ? 3 : 4;
        auto = Tier.values()[Math.min(g, Math.min(c, m))];
        String name = gpu == null || gpu.isBlank() ? "" : gpu.replaceAll("\\(R\\)|\\(TM\\)|\\(tm\\)|/PCIe/SSE2|/PCIe|NVIDIA |AMD |Intel ", "").replaceAll("\\s+", " ").trim() + ", ";
        hardware = name + cores + " threads, " + String.format(Locale.ROOT, "%.1f", heap / 1024.0) + " GB for Minecraft";
    }

    static int gpuScore(String g) {
        if (has(g, "llvmpipe", "softpipe", "swiftshader", "microsoft basic", "gdi generic", "software", "mali", "adreno", "powervr")) return 0;
        if (g.contains("rtx")) return has(g, "rtx 5", "rtx 40", "rtx 3080", "rtx 3090", "rtx 6000") ? 4 : 3;
        if (g.contains("gtx")) {
            if (has(g, "gtx 1080", "gtx 1070", "gtx titan")) return 3;
            if (has(g, "gtx 16", "gtx 10", "gtx 9")) return 2;
            return 1;
        }
        if (has(g, "titan", "quadro")) return 3;
        if (has(g, " mx", "geforce gt ", "geforce 9", "geforce 8", "geforce 7", "geforce 6")) return 1;
        if (g.contains("radeon") || g.contains("amd")) {
            if (has(g, "rx 9", "rx 7", "rx 68", "rx 69")) return 4;
            if (has(g, "rx 67", "rx 66", "rx 57", "rx 56", "vega 64", "vega 56", "radeon vii")) return 3;
            if (has(g, "rx 6", "rx 5", "rx 4", "880m", "890m", "780m", "760m", "680m", "660m")) return 2;
            if (has(g, "radeon(tm) graphics", "radeon graphics")) return 2;
            return 1;
        }
        if (g.contains("intel")) {
            if (has(g, "arc(tm) a7", "arc a7", "arc(tm) b", "arc b", "arc(tm) a5", "arc a5")) return 3;
            return has(g, "arc", "iris xe", "iris(r) xe") ? 2 : 1;
        }
        if (g.contains("apple")) return has(g, " max", " ultra", " pro") ? 4 : 3;
        return 2;
    }

    private static boolean has(String s, String... parts) {
        for (String p : parts) if (s.contains(p)) return true;
        return false;
    }

    public static void tick(Minecraft mc) {
        spawned = 0;
        Player p = mc.player;
        inWorld = p != null;
        if (p != null) {
            px = p.getX();
            py = p.getEyeY();
            pz = p.getZ();
        }
        if (!probed && mc.level != null) detect();
        Auto.tick(mc);
    }

    public static int maxEntities() {
        if (!ZipClient.config().entityLimit) return 0;
        int base = tier().maxEntities;
        int level = Auto.level();
        if (level == 0) return base;
        return Math.max(32, Math.round((base <= 0 ? 512 : base) * EASE[level]));
    }

    public static double chunkBudget() {
        Config c = ZipClient.config();
        if (!c.chunkOptimizer) return 7_000_000;
        int i = Math.max(0, Math.min(c.chunkLoading, LOADING_MS.length - 1));
        double ms = i == 0 ? tier().chunkMs : LOADING_MS[i];
        if (Auto.level() >= 2) ms = Math.min(ms, 5);
        return ms * 1_000_000;
    }

    public static int unloadLimit() {
        Config c = ZipClient.config();
        if (!c.chunkOptimizer || Auto.ram() > 0.8) return Integer.MAX_VALUE;
        int i = Math.max(0, Math.min(c.unloads, UNLOAD_COUNTS.length - 1));
        if (i == UNLOADS.length - 1) return Integer.MAX_VALUE;
        int n = i == 0 ? tier().unloads : UNLOAD_COUNTS[i];
        return n <= 0 ? Integer.MAX_VALUE : n;
    }

    public static int faceCache(int vanilla) {
        return ZipClient.config().chunkOptimizer ? 8192 : vanilla;
    }

    public static int resorts() {
        if (!ZipClient.config().chunkOptimizer) return 15;
        int level = Auto.level();
        int base = switch (tier()) {
            case POTATO -> 4;
            case LOW -> 6;
            case MID -> 10;
            default -> 15;
        };
        return Math.max(2, Math.round(base * EASE[level]));
    }

    public static long uploadBudget() {
        if (!ZipClient.config().chunkOptimizer) return 0;
        return (long) (tier().uploadMs * 1_000_000);
    }

    public static int fps(int limit) {
        if (DYNAMIC_FPS || !ZipClient.config().backgroundFps) return limit;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.isWindowActive()) return limit;
        return Math.min(limit, tier().backgroundFps);
    }

    public static boolean particle(double x, double y, double z) {
        if (!ZipClient.config().particleLimit || !inWorld) return true;
        Tier t = tier();
        if (t.particleDistance > 0) {
            double dx = x - px, dy = y - py, dz = z - pz;
            if (dx * dx + dy * dy + dz * dz > t.particleDistance * t.particleDistance) return false;
        }
        int cap = t.particlesPerTick;
        int level = Auto.level();
        if (level > 0) cap = Math.round((cap <= 0 ? 1000 : cap) * EASE[level]);
        return cap <= 0 || ++spawned <= cap;
    }

    public static boolean hidden(BlockEntity be) {
        if (!inWorld || be instanceof BeaconBlockEntity || be instanceof TheEndPortalBlockEntity) return false;
        int d = tier().blockEntityDistance;
        if (d > 0 && ZipClient.config().blockCulling) {
            BlockPos pos = be.getBlockPos();
            double dx = pos.getX() + 0.5 - px, dy = pos.getY() + 0.5 - py, dz = pos.getZ() + 0.5 - pz;
            if (dx * dx + dy * dy + dz * dz > d * d) return true;
        }
        return Occlusion.hidden(be);
    }

    public static boolean applied() {
        return ZipClient.config().boostBackup != null;
    }

    private static Map<String, OptionInstance<?>> options(Options o) {
        Map<String, OptionInstance<?>> map = new LinkedHashMap<>();
        map.put("fps", o.framerateLimit());
        map.put("vsync", o.enableVsync());
        map.put("render", o.renderDistance());
        map.put("simulation", o.simulationDistance());
        map.put("clouds", o.cloudStatus());
        map.put("particles", o.particles());
        map.put("shadows", o.entityShadows());
        map.put("smooth", o.ambientOcclusion());
        map.put("blend", o.biomeBlendRadius());
        map.put("mipmaps", o.mipmapLevels());
        map.put("entities", o.entityDistanceScaling());
        map.put("blur", o.menuBackgroundBlurriness());
        map.put("chunks", o.prioritizeChunkUpdates());
        Video.options(o, map);
        return map;
    }

    public static void apply() {
        Minecraft mc = Minecraft.getInstance();
        Options o = mc.options;
        Config c = ZipClient.config();
        Map<String, String> backup = c.boostBackup == null ? new LinkedHashMap<>() : c.boostBackup;
        int level = tier().ordinal();
        Map<String, OptionInstance<?>> map = options(o);
        for (Map.Entry<String, OptionInstance<?>> e : map.entrySet()) {
            Object current = e.getValue().get();
            backup.putIfAbsent(e.getKey(), current instanceof Enum<?> en ? en.name() : String.valueOf(current));
        }
        for (Map.Entry<String, OptionInstance<?>> e : map.entrySet()) {
            Object[] values = VIDEO.get(e.getKey());
            if (values != null) set(e.getValue(), values[level]);
        }
        o.save();
        c.boostBackup = backup;
        c.save();
    }

    public static void undo() {
        Config c = ZipClient.config();
        Map<String, String> b = c.boostBackup;
        if (b == null) return;
        Options o = Minecraft.getInstance().options;
        Map<String, OptionInstance<?>> map = options(o);
        for (Map.Entry<String, OptionInstance<?>> e : map.entrySet()) {
            String value = b.get(e.getKey());
            if (value != null) set(e.getValue(), value);
        }
        o.save();
        c.boostBackup = null;
        c.save();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(OptionInstance option, Object value) {
        try {
            Object current = option.get();
            Object v = value;
            if (current instanceof Enum<?> en) v = Enum.valueOf((Class) en.getDeclaringClass(), String.valueOf(value));
            else if (value instanceof String s && current instanceof Integer) v = Integer.valueOf(s);
            else if (value instanceof String s && current instanceof Double) v = Double.valueOf(s);
            else if (value instanceof String s && current instanceof Boolean) v = Boolean.valueOf(s);
            else if (value instanceof Number n && current instanceof Double) v = n.doubleValue();
            else if (value instanceof Number n && current instanceof Integer) v = n.intValue();
            if (v.getClass() != current.getClass() && !(current instanceof Enum<?>)) return;
            option.set(v);
        } catch (RuntimeException e) {
            ZipClient.LOG.warn("Could not set video option", e);
        }
    }
}
