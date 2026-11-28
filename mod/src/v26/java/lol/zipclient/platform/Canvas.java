package lol.zipclient.platform;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

public final class Canvas {
    private static final Canvas SHARED = new Canvas();
    private GuiGraphicsExtractor g;

    public static Canvas of(GuiGraphicsExtractor g) {
        SHARED.g = g;
        return SHARED;
    }

    private Font font() {
        return Minecraft.getInstance().font;
    }

    public int width() {
        return g.guiWidth();
    }

    public int height() {
        return g.guiHeight();
    }

    public void fill(int x0, int y0, int x1, int y1, int color) {
        g.fill(x0, y0, x1, y1, color);
    }

    public void gradient(int x0, int y0, int x1, int y1, int top, int bottom) {
        g.fillGradient(x0, y0, x1, y1, top, bottom);
    }

    public void scissor(int x0, int y0, int x1, int y1) {
        g.enableScissor(x0, y0, x1, y1);
    }

    public void unscissor() {
        g.disableScissor();
    }

    public void push() {
        g.pose().pushMatrix();
    }

    public void pop() {
        g.pose().popMatrix();
    }

    public void translate(float x, float y) {
        g.pose().translate(x, y);
    }

    public void scale(float x, float y) {
        g.pose().scale(x, y);
    }

    public void blit(Object tex, int x, int y, float u, float v, int w, int h, int rw, int rh, int tw, int th, int color) {
        g.blit(RenderPipelines.GUI_TEXTURED, (Identifier) tex, x, y, u, v, w, h, rw, rh, tw, th, color);
    }

    public void text(Component c, int x, int y, int color, boolean shadow) {
        g.text(font(), c, x, y, color, shadow);
    }

    public void text(FormattedCharSequence c, int x, int y, int color, boolean shadow) {
        g.text(font(), c, x, y, color, shadow);
    }

    public void text(String s, int x, int y, int color, boolean shadow) {
        g.text(font(), s, x, y, color, shadow);
    }

    public void face(int x, int y, int size) {
        var player = Minecraft.getInstance().player;
        if (player != null) PlayerFaceExtractor.extractRenderState(g, player.getSkin(), x, y, size);
    }

    public void blur() {
        try {
            g.blurBeforeThisStratum();
        } catch (IllegalStateException ignored) {
        }
    }
}
