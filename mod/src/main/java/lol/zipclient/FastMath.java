package lol.zipclient;

public final class FastMath {
    private static final float[] SIN = new float[4096];
    private static final double SCALE = 4096 / (Math.PI * 2);
    private static boolean on;
    private static Thread render;

    static {
        for (int i = 0; i < SIN.length; i++) SIN[i] = (float) Math.sin(i / SCALE);
    }

    private FastMath() {
    }

    public static boolean active() {
        return on && Thread.currentThread() == render;
    }

    public static float sin(double x) {
        return SIN[(int) (x * SCALE) & 4095];
    }

    public static float cos(double x) {
        return SIN[(int) (x * SCALE + 1024) & 4095];
    }

    public static void begin() {
        render = Thread.currentThread();
        on = ZipClient.config().fastMath;
    }

    public static void end() {
        on = false;
    }
}
