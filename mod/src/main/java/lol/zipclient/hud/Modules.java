package lol.zipclient.hud;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import lol.zipclient.platform.Gfx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;

public final class Modules {
    private static final int GOOD = 0xFF7CE38B;
    private static final int OKAY = 0xFFF2D35B;
    private static final int BAD = 0xFFF26B6B;

    public static final Module FPS = new Module("fps", "FPS Counter", "Counts how much fps you have ingame.", Module.Category.INFO,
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

    public static final Module DAY = new Module("day", "Day Counter", "Shows you your days on screen.", Module.Category.INFO,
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

    public static final Module COORDS = new Module("coords", "Coordinates", "Shows coordinates on your screen.", Module.Category.INFO,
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

    public static final Module SPEED = new Module("speed", "Movement Speed", "Shows you what speed you are moving, in blocks.", Module.Category.INFO,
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

    public static final Module TIME = new Module("time", "Time", "Tells you what time is it now on your screen.", Module.Category.INFO,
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

    public static final Module PING = new Module("ping", "Ping", "Shows your ping and other players ping.", Module.Category.INFO,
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

    public static final Module LIGHT = new Module("light", "Light Level", "Shows the light level where you stand.", Module.Category.INFO,
            new Module.Flag("detail", "Block and sky", "Also show block light and sky light.", false),
            new Module.Flag("warn", "Spawn warning", "Turn red where mobs can spawn.", true)) {
        private boolean danger;

        @Override
        protected String compute(Minecraft mc) {
            var pos = mc.player.blockPosition();
            int block = mc.level.getBrightness(LightLayer.BLOCK, pos);
            int total = mc.level.getMaxLocalRawBrightness(pos);
            danger = block == 0 && total <= 7;
            if (!flag("detail")) return "Light " + total;
            return "Light " + total + "  (Block " + block + ", Sky " + mc.level.getBrightness(LightLayer.SKY, pos) + ")";
        }

        @Override
        protected String sample() {
            return "Light 12";
        }

        @Override
        public int tint(int base) {
            return flag("warn") && danger ? BAD : base;
        }
    };

    public static final Module COMPASS = new Compass();

    public static final Module KEYSTROKES = new Keystrokes();

    public static final Module CPS = new Module("cps", "CPS", "Counts your clicks per second.", Module.Category.PVP,
            new Module.Flag("right", "Right clicks", "Show right clicks next to left clicks.", false)) {
        @Override
        public boolean perFrame() {
            return true;
        }

        @Override
        protected String compute(Minecraft mc) {
            return flag("right") ? Tracker.leftCps() + " | " + Tracker.rightCps() + " CPS" : Tracker.leftCps() + " CPS";
        }

        @Override
        protected String sample() {
            return "9 CPS";
        }
    };

    public static final Module REACH = new Module("reach", "Reach Display", "Shows how far away you hit someone.", Module.Category.PVP,
            new Module.Flag("hold", "Keep last hit", "Keep showing the last reach instead of resetting.", false)) {
        @Override
        public boolean perFrame() {
            return true;
        }

        @Override
        protected String compute(Minecraft mc) {
            boolean old = System.currentTimeMillis() - Tracker.reachTime > 3000;
            if (Tracker.reach < 0 || (old && !flag("hold"))) return "0.00 blocks";
            return String.format(Locale.ROOT, "%.2f blocks", Tracker.reach);
        }

        @Override
        protected String sample() {
            return "2.94 blocks";
        }
    };

    public static final Module SCOREBOARD = new Vanilla("scoreboard", "Scoreboard", "Move and resize the server scoreboard.") {
        @Override
        public float[] natural(int sw, int sh) {
            return scoreboard(sw, sh);
        }
    };

    public static final Module BOSSBAR = new Vanilla("bossbar", "Boss Bar", "Move and resize boss and event bars.") {
        @Override
        public float[] natural(int sw, int sh) {
            return new float[]{sw / 2f - 92, 2, 184, 18};
        }
    };

    public static final Module TITLE = new Vanilla("title", "Title", "Move and resize big titles and subtitles.") {
        @Override
        public float[] natural(int sw, int sh) {
            return new float[]{sw / 2f - 110, sh / 2f - 44, 220, 64};
        }
    };

    public static final Module CHAT = new Vanilla("chat", "Chat", "Move and resize the chat box.") {
        @Override
        public float[] natural(int sw, int sh) {
            return new float[]{0, sh - 132, 328, 92};
        }
    };

    public static final Module MOTION_BLUR = new Module("motionblur", "Motion Blur", "Smooth trails when you turn and move.", Module.Category.VISUAL) {
        private final List<Range> ranges = List.of(new Range("strength", "Strength", "How long the trail lasts.", 1, new float[]{0, 1, 2, 3}, new String[]{"Low", "Medium", "High", "Max"}));

        @Override
        public Kind kind() {
            return Kind.EFFECT;
        }

        @Override
        public List<Range> ranges() {
            return ranges;
        }

        @Override
        public boolean available() {
            return Gfx.motionBlur();
        }

        @Override
        public String unavailable() {
            return "Not on this Minecraft version";
        }
    };

    public static final Module NAMETAGS = new Module("nametags", "Nametags", "Change how player names show above heads.", Module.Category.VISUAL,
            new Module.Flag("own", "Show your own", "See your name in third person.", true),
            new Module.Flag("hide", "Hide other players", "Hide everyone else's nametag.", false)) {
        @Override
        public Kind kind() {
            return Kind.EFFECT;
        }
    };

    public static final List<Module> ALL = List.of(FPS, PING, COORDS, SPEED, DAY, TIME, LIGHT, COMPASS, KEYSTROKES, CPS, REACH, SCOREBOARD, BOSSBAR, TITLE, CHAT, MOTION_BLUR, NAMETAGS);

    private static float[] scoreboard(int sw, int sh) {
        Minecraft mc = Minecraft.getInstance();
        int lines = 0;
        int width = 0;
        if (mc.level != null) {
            Scoreboard board = mc.level.getScoreboard();
            Objective objective = board.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (objective != null) {
                width = mc.font.width(objective.getDisplayName());
                for (PlayerScoreEntry e : board.listPlayerScores(objective)) {
                    if (e.isHidden()) continue;
                    width = Math.max(width, mc.font.width(e.ownerName()) + 12 + mc.font.width(Integer.toString(e.value())));
                    if (++lines >= 15) break;
                }
            }
        }
        if (lines == 0) return new float[]{sw - 86, sh / 2f - 50, 84, 100};
        int k = lines * 9;
        int bottom = sh / 2 + k / 3;
        return new float[]{sw - width - 5, bottom - k - 10, width + 4, k + 10};
    }

    public static int health(int grade) {
        return grade <= 0 ? GOOD : grade == 1 ? OKAY : BAD;
    }

    public static int color(int ping) {
        return ping < 80 ? GOOD : ping < 160 ? OKAY : BAD;
    }

    public static List<Module> of(Module.Category category) {
        List<Module> out = new ArrayList<>();
        for (Module m : ALL) if (category == null || m.category == category) out.add(m);
        return out;
    }

    private static class Vanilla extends Module {
        Vanilla(String id, String name, String description) {
            super(id, name, description, Category.GAME);
        }

        @Override
        public Kind kind() {
            return Kind.VANILLA;
        }
    }

    private Modules() {
    }
}
