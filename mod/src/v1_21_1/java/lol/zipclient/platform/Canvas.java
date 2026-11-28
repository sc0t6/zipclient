package lol.zipclient.platform;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

public final class Canvas {
    private static final Canvas SHARED = new Canvas();
    static Runnable blurHook;
    private GuiGraphics g;

    public static Canvas of(GuiGraphics g) {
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
        float u = lol.zipclient.ui.Draw.ui;
        g.enableScissor(Math.round(x0 * u), Math.round(y0 * u), Math.round(x1 * u), Math.round(y1 * u));
    }

    public void unscissor() {
        g.disableScissor();
    }

    public void push() {
        g.pose().pushPose();
    }

    public void pop() {
        g.pose().popPose();
    }

    public void translate(float x, float y) {
        g.pose().translate(x, y, 0);
    }

    public void scale(float x, float y) {
        g.pose().scale(x, y, 1);
    }

    public void blit(Object tex, int x, int y, float u, float v, int w, int h, int rw, int rh, int tw, int th, int color) {
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24) / 255f);
        g.blit((ResourceLocation) tex, x, y, w, h, u, v, rw, rh, tw, th);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
    }

    public void text(Component c, int x, int y, int color, boolean shadow) {
        g.drawString(font(), c, x, y, color, shadow);
    }

    public void text(FormattedCharSequence c, int x, int y, int color, boolean shadow) {
        g.drawString(font(), c, x, y, color, shadow);
    }

    public void text(String s, int x, int y, int color, boolean shadow) {
        g.drawString(font(), s, x, y, color, shadow);
    }

    public void face(int x, int y, int size) {
        var player = Minecraft.getInstance().player;
        if (player != null) PlayerFaceRenderer.draw(g, player.getSkin(), x, y, size);
    }

    public void blur() {
        if (blurHook != null) blurHook.run();
    }
}
