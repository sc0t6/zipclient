package lol.zipclient.hud;

import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import lol.zipclient.platform.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class Modules {
    private static final int GOOD = 0xFF7CE38B;
    private static final int OKAY = 0xFFF2D35B;
    private static final int BAD = 0xFFF26B6B;

    public static final Module FPS = new Module("fps", "FPS Counter", "Counts how much fps you have ingame.",
            new Module.Flag("label", "Show label", "Write FPS after the number.", true),
            new Module.Flag("colors", "Color by FPS", "Green when smooth, red when low.", false)) {
        private int last = -1;

        @Override
        public boolean perFrame() {
            return true;
        }

        @Override
        protected String compute(Minecraft mc) {
            last = mc.getFps();
            return flag("label") ? last + " FPS" : Integer.toString(last);
        }

        @Override
        protected String sample() {
            return "144 FPS";
        }

        @Override
        public int tint(int base) {
            if (!flag("colors") || last < 0) return base;
            return last >= 60 ? GOOD : last >= 30 ? OKAY : BAD;
        }
    };

    public static final Module DAY = new Module("day", "Day Counter", "Shows you your days on screen.",
            new Module.Flag("label", "Show label", "Write Day before the number.", true)) {
        @Override
        protected String compute(Minecraft mc) {
            long day = mc.level == null ? 0 : Gfx.dayTime(mc.level) / 24000L;
            return flag("label") ? "Day " + day : Long.toString(day);
        }

        @Override
        protected String sample() {
            return "Day 12";
        }
    };

    public static final Module COORDS = new Module("coords", "Coordinates", "Shows coordinates on your screen.",
            new Module.Flag("facing", "Show direction", "Add the way you are facing.", true),
            new Module.Flag("decimals", "Decimals", "Show one decimal place.", false),
            new Module.Flag("other", "Other dimension", "Add matching Nether or Overworld coordinates.", false)) {
        @Override
        protected String compute(Minecraft mc) {
            var p = mc.player;
            boolean dec = flag("decimals");
            StringBuilder sb = new StringBuilder(48);
            sb.append("X ").append(num(p.getX(), dec)).append("  Y ").append(num(p.getY(), dec)).append("  Z ").append(num(p.getZ(), dec));
            if (flag("facing")) {
                String dir = p.getDirection().getSerializedName();
                sb.append("  ").append(Character.toUpperCase(dir.charAt(0))).append(dir, 1, dir.length());
            }
            if (flag("other") && mc.level != null) {
                if (mc.level.dimension() == Level.NETHER) {
                    sb.append("  (OW ").append((long) Math.floor(p.getX() * 8)).append(", ").append((long) Math.floor(p.getZ() * 8)).append(')');
                } else if (mc.level.dimension() == Level.OVERWORLD) {
                    sb.append("  (N ").append((long) Math.floor(p.getX() / 8)).append(", ").append((long) Math.floor(p.getZ() / 8)).append(')');
                }
            }
            return sb.toString();
        }

        private String num(double v, boolean dec) {
            return dec ? String.format(Locale.ROOT, "%.1f", v) : Long.toString((long) Math.floor(v));
        }

        @Override
        protected String sample() {
            return "X 120  Y 64  Z -38  North";
        }
    };

    public static final Module SPEED = new Module("speed", "Movement Speed", "Shows you what speed you are moving, in blocks.",
            new Module.Flag("vertical", "Count up and down", "Include falling and jumping in the speed.", false)) {
        private final double[] samples = new double[10];
        private int index;
        private Vec3 last;

        @Override
        protected String compute(Minecraft mc) {
            Vec3 now = mc.player.position();
            double moved = 0;
            if (last != null) {
                double dx = now.x - last.x;
                double dz = now.z - last.z;
                double dy = flag("vertical") ? now.y - last.y : 0;
                moved = Math.sqrt(dx * dx + dy * dy + dz * dz) * 20.0;
                if (moved > 200) moved = 0;
            }
            last = now;
            samples[index] = moved;
            index = (index + 1) % samples.length;
            double sum = 0;
            for (double s : samples) sum += s;
            return String.format(Locale.ROOT, "%.2f b/s", sum / samples.length);
        }

        @Override
        protected String sample() {
            return "4.32 b/s";
        }
    };

    public static final Module TIME = new Module("time", "Time", "Tells you what time is it now on your screen.",
            new Module.Flag("24h", "24-hour clock", "Show 14:05 instead of 2:05 PM.", true),
            new Module.Flag("seconds", "Seconds", "Show seconds too.", false)) {
        @Override
        protected String compute(Minecraft mc) {
            return format();
        }

        @Override
        protected String sample() {
            return format();
        }

        private String format() {
            LocalTime t = LocalTime.now();
            boolean sec = flag("seconds");
            if (flag("24h")) {
                return sec ? String.format(Locale.ROOT, "%02d:%02d:%02d", t.getHour(), t.getMinute(), t.getSecond())
                        : String.format(Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute());
            }
            int h = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
            String ampm = t.getHour() < 12 ? "AM" : "PM";
            return sec ? String.format(Locale.ROOT, "%d:%02d:%02d %s", h, t.getMinute(), t.getSecond(), ampm)
                    : String.format(Locale.ROOT, "%d:%02d %s", h, t.getMinute(), ampm);
        }
    };

    public static final Module PING = new Module("ping", "Ping", "Shows your ping and other players ping.",
            new Module.Flag("tab", "Numbers in tab list", "Show everyone's ping as numbers in the player list.", true),
            new Module.Flag("colors", "Color by ping", "Green when fast, red when slow.", true)) {
        private int last;

        @Override
        protected String compute(Minecraft mc) {
            PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(mc.player.getUUID());
            last = info == null ? 0 : Math.max(0, info.getLatency());
            return last + " ms";
        }

        @Override
        protected String sample() {
            return "42 ms";
        }

        @Override
        public int tint(int base) {
            if (!flag("colors")) return base;
            return color(last);
        }
    };

    public static final List<Module> ALL = List.of(FPS, DAY, COORDS, SPEED, TIME, PING);

    public static int color(int ping) {
        return ping < 80 ? GOOD : ping < 160 ? OKAY : BAD;
    }

    private Modules() {
    }
}
