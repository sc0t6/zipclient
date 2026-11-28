package lol.zipclient.hud;

public final class Tracker {
    private static final long[] LEFT = new long[64];
    private static final long[] RIGHT = new long[64];
    private static int leftIndex;
    private static int rightIndex;
    public static float reach = -1;
    public static long reachTime;

    private Tracker() {
    }

    public static void left() {
        LEFT[leftIndex] = System.currentTimeMillis();
        leftIndex = (leftIndex + 1) % LEFT.length;
    }

    public static void right() {
        RIGHT[rightIndex] = System.currentTimeMillis();
        rightIndex = (rightIndex + 1) % RIGHT.length;
    }

    private static int count(long[] times) {
        long cut = System.currentTimeMillis() - 1000;
        int n = 0;
        for (long t : times) if (t > cut) n++;
        return n;
    }

    public static int leftCps() {
        return count(LEFT);
    }

    public static int rightCps() {
        return count(RIGHT);
    }

    public static void hit(float distance) {
        reach = distance;
        reachTime = System.currentTimeMillis();
    }
}
