package lol.zipclient;

import java.util.Locale;
import lol.zipclient.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;

public final class Auto {
    public static final int SAMPLES = 60;
    private static final float[] FPS = new float[SAMPLES];
    private static final float[] TPS = new float[SAMPLES];
    private static final float[] RAM = new float[SAMPLES];
    private static final long[] USED = new long[10];
    private static int head;
    private static int slot;
    private static int filled;
    private static int ticks;
    private static long lastTime;
    private static double tps = 20;
    private static boolean timed;
    private static double ram;
    private static int level;
    private static long calm;
    private static long trimmed;
    private static String reason = "";
    private static int priority;

    private Auto() {
    }

    public static void timePacket() {
        long now = System.nanoTime();
        if (lastTime != 0) {
            double gap = (now - lastTime) / 1e9;
            if (gap > 0.25 && gap < 15) {
                double inst = Math.min(20, 20 / gap);
                tps = timed ? tps * 0.6 + inst * 0.4 : inst;
                timed = true;
            }
        }
        lastTime = now;
    }

    public static void reset() {
        lastTime = 0;
        timed = false;
        tps = 20;
        level = 0;
        reason = "";
    }

    public static void tick(Minecraft mc) {
        if (++ticks < 20) return;
        ticks = 0;
        Runtime rt = Runtime.getRuntime();
        slot = (slot + 1) % USED.length;
        USED[slot] = rt.totalMemory() - rt.freeMemory();
        long low = Long.MAX_VALUE;
        for (long u : USED) if (u > 0) low = Math.min(low, u);
        ram = low == Long.MAX_VALUE ? 0 : (double) low / rt.maxMemory();
        IntegratedServer server = mc.getSingleplayerServer();
        boolean online = mc.level != null && server == null;
        if (server != null) {
            long nanos = server.getAverageTickTimeNanos();
            tps = nanos <= 0 ? 20 : Math.min(20, 1e9 / Math.max(nanos, 50_000_000L));
        } else if (online && lastTime != 0) {
            double gap = (System.nanoTime() - lastTime) / 1e9;
            if (gap > 3) tps = Math.min(tps, 20 / gap);
        } else if (mc.level == null) {
            reset();
        }
        FPS[head] = mc.getFps();
        TPS[head] = (float) tps;
        RAM[head] = (float) ram;
        head = (head + 1) % SAMPLES;
        filled = Math.min(SAMPLES, filled + 1);
        adjust(mc, online, server != null);
    }

    private static void adjust(Minecraft mc, boolean online, boolean local) {
        Config c = ZipClient.config();
        int want = 0;
        String why = "";
        if (c.autoAdjust && mc.level != null) {
            if (ram > 0.9) want = 3;
            else if (ram > 0.8) want = 2;
            else if (ram > 0.7) want = 1;
            if (want > 0) why = "memory is at " + Math.round(ram * 100) + "%";
            int t = tps < 8 ? (online && ram > 0.55 ? 3 : 2) : tps < 15 ? 1 : 0;
            if (t > want) {
                want = t;
                why = (online ? "the server is at " : "the world is at ") + String.format(Locale.ROOT, "%.1f", tps) + " TPS";
            }
        }
        long now = System.nanoTime();
        if (want >= level) {
            level = want;
            reason = why;
            calm = now;
        } else if (now - calm > 8_000_000_000L) {
            level--;
            calm = now;
            if (level == 0) reason = "";
        }
        boolean starved = online && tps < 8;
        if (c.smartCache && (ram > 0.8 || starved || level >= 2) && now - trimmed > 10_000_000_000L) {
            trimmed = now;
            Occlusion.trim();
            Draw.clearCaches();
        }
        int want2 = c.threads && !(local && tps < 15) ? 8 : Thread.NORM_PRIORITY;
        if (want2 != priority) {
            priority = want2;
            Thread.currentThread().setPriority(want2);
        }
    }

    public static int level() {
        return level;
    }

    public static String reason() {
        return reason;
    }

    public static double tps() {
        return tps;
    }

    public static double ram() {
        return ram;
    }

    public static int filled() {
        return filled;
    }

    public static float fps(int i) {
        return FPS[(head - filled + i + SAMPLES) % SAMPLES];
    }

    public static float tpsAt(int i) {
        return TPS[(head - filled + i + SAMPLES) % SAMPLES];
    }

    public static float ramAt(int i) {
        return RAM[(head - filled + i + SAMPLES) % SAMPLES];
    }
}
