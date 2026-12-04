package lol.zipclient;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lol.zipclient.platform.Video;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;

public final class Occlusion {
    private static final long STALE = 500_000_000L;
    private static final long FORGET = 2_000_000_000L;
    private static final double RANGE = 128 * 128;
    private static final Map<Object, Slot> SLOTS = new ConcurrentHashMap<>();
    private static final Long2ByteOpenHashMap OPAQUE = new Long2ByteOpenHashMap();
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static volatile double cx;
    private static volatile double cy;
    private static volatile double cz;
    private static Thread thread;
    private static Level last;
    private static long cleared;
    private static volatile boolean trim;

    private static final class Slot {
        volatile long seen;
        volatile long tested;
        volatile boolean hidden;

        Slot(long now) {
            seen = now;
        }
    }

    private Occlusion() {
    }

    public static void camera(double x, double y, double z) {
        cx = x;
        cy = y;
        cz = z;
    }

    public static boolean hidden(Entity e) {
        if (!Perf.occlusion() || e instanceof Player || e instanceof EnderDragon || e instanceof EndCrystal || e instanceof LightningBolt) return false;
        if (e.isCurrentlyGlowing() || e.hasCustomName() || e instanceof Leashable l && l.isLeashed()) return false;
        return check(e);
    }

    public static boolean hidden(BlockEntity be) {
        return Perf.occlusion() && check(be);
    }

    public static void trim() {
        trim = true;
    }

    private static boolean check(Object target) {
        long now = System.nanoTime();
        Slot s = SLOTS.get(target);
        if (s == null) {
            SLOTS.put(target, new Slot(now));
            if (thread == null) start();
            return false;
        }
        s.seen = now;
        return s.hidden && now - s.tested < STALE;
    }

    private static synchronized void start() {
        if (thread != null) return;
        thread = new Thread(Occlusion::loop, "Zip Occlusion");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    private static void loop() {
        while (true) {
            long wait = 10;
            try {
                long start = System.nanoTime();
                wait = cycle() ? Math.max(10, (System.nanoTime() - start) / 500_000) : 200;
            } catch (Throwable t) {
                OPAQUE.clear();
            }
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static boolean cycle() {
        Level level = Minecraft.getInstance().level;
        if (level != last) {
            SLOTS.clear();
            OPAQUE.clear();
            last = level;
        }
        if (level == null || !Perf.occlusion()) {
            SLOTS.clear();
            return false;
        }
        double x = cx, y = cy, z = cz;
        long now = System.nanoTime();
        if (trim || now - cleared > 500_000_000L || OPAQUE.size() > 200_000) {
            OPAQUE.clear();
            if (trim) OPAQUE.trim();
            trim = false;
            cleared = now;
        }
        boolean inside = opaque(level, Mth.floor(x), Mth.floor(y), Mth.floor(z));
        for (Iterator<Map.Entry<Object, Slot>> it = SLOTS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Object, Slot> e = it.next();
            Object target = e.getKey();
            Slot s = e.getValue();
            if (now - s.seen > FORGET || target instanceof Entity en && en.isRemoved() || target instanceof BlockEntity be && be.isRemoved()) {
                it.remove();
                continue;
            }
            s.hidden = !inside && !visible(level, target, x, y, z);
            s.tested = System.nanoTime();
        }
        return true;
    }

    private static boolean visible(Level level, Object target, double x, double y, double z) {
        double x0, y0, z0, x1, y1, z1;
        if (target instanceof Entity e) {
            AABB b = e.getBoundingBox();
            x0 = b.minX - 0.5;
            y0 = b.minY - 0.5;
            z0 = b.minZ - 0.5;
            x1 = b.maxX + 0.5;
            y1 = b.maxY + 0.5;
            z1 = b.maxZ + 0.5;
        } else {
            BlockPos p = ((BlockEntity) target).getBlockPos();
            x0 = p.getX() - 0.95;
            y0 = p.getY() - 0.95;
            z0 = p.getZ() - 0.95;
            x1 = p.getX() + 1.95;
            y1 = p.getY() + 1.95;
            z1 = p.getZ() + 1.95;
        }
        double mx = (x0 + x1) / 2 - x, my = (y0 + y1) / 2 - y, mz = (z0 + z1) / 2 - z;
        if (mx * mx + my * my + mz * mz > RANGE) return true;
        if (x >= x0 && x <= x1 && y >= y0 && y <= y1 && z >= z0 && z <= z1) return true;
        if (ray(level, x, y, z, (x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2)) return true;
        int nx = steps(x1 - x0), ny = steps(y1 - y0), nz = steps(z1 - z0);
        for (int i = 0; i < nx; i++) {
            double tx = x0 + (x1 - x0) * i / (nx - 1);
            for (int j = 0; j < ny; j++) {
                double ty = y0 + (y1 - y0) * j / (ny - 1);
                for (int k = 0; k < nz; k++) {
                    if (ray(level, x, y, z, tx, ty, z0 + (z1 - z0) * k / (nz - 1))) return true;
                }
            }
        }
        return false;
    }

    private static int steps(double size) {
        return size <= 1.6 ? 2 : size <= 3.2 ? 3 : 4;
    }

    private static boolean ray(Level level, double sx, double sy, double sz, double tx, double ty, double tz) {
        int x = Mth.floor(sx), y = Mth.floor(sy), z = Mth.floor(sz);
        int ex = Mth.floor(tx), ey = Mth.floor(ty), ez = Mth.floor(tz);
        double dx = tx - sx, dy = ty - sy, dz = tz - sz;
        int stepX = dx > 0 ? 1 : -1, stepY = dy > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
        double deltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx);
        double deltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1 / dy);
        double deltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double maxX = dx == 0 ? Double.MAX_VALUE : (dx > 0 ? x + 1 - sx : sx - x) * deltaX;
        double maxY = dy == 0 ? Double.MAX_VALUE : (dy > 0 ? y + 1 - sy : sy - y) * deltaY;
        double maxZ = dz == 0 ? Double.MAX_VALUE : (dz > 0 ? z + 1 - sz : sz - z) * deltaZ;
        int n = Math.abs(ex - x) + Math.abs(ey - y) + Math.abs(ez - z);
        for (int i = 0; i < n; i++) {
            if (maxX < maxY && maxX < maxZ) {
                x += stepX;
                maxX += deltaX;
            } else if (maxY < maxZ) {
                y += stepY;
                maxY += deltaY;
            } else {
                z += stepZ;
                maxZ += deltaZ;
            }
            if (x == ex && y == ey && z == ez) return true;
            if (opaque(level, x, y, z)) return false;
        }
        return true;
    }

    private static boolean opaque(Level level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        byte cached = OPAQUE.get(key);
        if (cached != 0) return cached == 1;
        POS.set(x, y, z);
        boolean solid = Video.opaque(level.getBlockState(POS), level, POS);
        OPAQUE.put(key, solid ? (byte) 1 : (byte) 2);
        return solid;
    }
}
