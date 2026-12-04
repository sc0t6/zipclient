package lol.zipclient;

import java.util.Arrays;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.player.Player;

public final class Crowd {
    private static float[] dist = new float[1024];
    private static int count;
    private static double cut = Double.MAX_VALUE;
    private static int seen;
    private static int hidden;
    private static int hiding;

    private Crowd() {
    }

    public static void frame() {
        int max = Perf.maxEntities();
        seen = count;
        hidden = hiding;
        hiding = 0;
        if (max <= 0 || count <= max) {
            cut = cut == Double.MAX_VALUE || max <= 0 ? Double.MAX_VALUE : cut * 1.05;
            if (cut > 1e7) cut = Double.MAX_VALUE;
        } else {
            Arrays.sort(dist, 0, count);
            double target = dist[max - 1];
            cut = cut == Double.MAX_VALUE ? target : cut + (target - cut) * 0.2;
        }
        count = 0;
    }

    public static boolean hidden(Entity e, double x, double y, double z) {
        if (!ZipClient.config().entityLimit || e instanceof Player || e instanceof EnderDragon || e instanceof WitherBoss) return false;
        if (e.isCurrentlyGlowing() || e.hasCustomName() || e.isVehicle()) return false;
        double d = e.distanceToSqr(x, y, z);
        if (count == dist.length) dist = Arrays.copyOf(dist, count * 2);
        dist[count++] = (float) d;
        if (d <= cut) return false;
        hiding++;
        return true;
    }

    public static int seen() {
        return seen;
    }

    public static int hiddenCount() {
        return hidden;
    }
}
