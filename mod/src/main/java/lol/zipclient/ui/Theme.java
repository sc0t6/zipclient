package lol.zipclient.ui;

import lol.zipclient.ZipClient;

public record Theme(
        boolean glass,
        int panel,
        int panelEdge,
        int card,
        int cardHover,
        int cardEdge,
        int text,
        int muted,
        int faint,
        int button,
        int buttonHover,
        int buttonEdge,
        int pill,
        int pillActive,
        int track,
        int hudBack,
        int hudEdge) {

    public static final Theme NORMAL = new Theme(false,
            0xF7303030, 0xFF3D3D3D,
            0xFF282828, 0xFF2D2D2D, 0xFF363636,
            0xFFFFFFFF, 0xFFA3A3A3, 0xFF6E6E6E,
            0x00000000, 0xFF383838, 0xFF5C5C5C,
            0xFF262626, 0xFF3C3C3C,
            0xFF464646,
            0xA0181818, 0x00000000);

    public static final Theme GLASS = new Theme(true,
            0x30FFFFFF, 0x5CFFFFFF,
            0x14FFFFFF, 0x24FFFFFF, 0x30FFFFFF,
            0xFFFFFFFF, 0xFFDADADA, 0xFFB4B4B4,
            0x12FFFFFF, 0x2AFFFFFF, 0x55FFFFFF,
            0x1CFFFFFF, 0x45FFFFFF,
            0x40FFFFFF,
            0x2EFFFFFF, 0x4DFFFFFF);

    public static Theme current() {
        return ZipClient.config().glass ? GLASS : NORMAL;
    }

    public int accent() {
        return ZipClient.config().accent;
    }

    public int onAccent() {
        int a = accent();
        int lum = ((a >> 16 & 255) * 3 + (a >> 8 & 255) * 6 + (a & 255)) / 10;
        return lum > 150 ? 0xFF1C1C1C : 0xFFFFFFFF;
    }
}
