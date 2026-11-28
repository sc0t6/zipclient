package lol.zipclient.platform;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

public abstract class BaseScreen extends Screen {
    protected BaseScreen(Component title) {
        super(title);
    }

    protected abstract void background(Canvas g);

    protected abstract void draw(Canvas g, int mouseX, int mouseY);

    protected boolean onClick(double x, double y, int button) {
        return false;
    }

    protected boolean onDrag(double x, double y, double dx, double dy) {
        return false;
    }

    protected void onRelease() {
    }

    protected boolean onScroll(double x, double y, double amount) {
        return false;
    }

    protected boolean onKey(int key, int scancode, boolean escape, boolean menuKey) {
        return false;
    }

    protected KeyMapping menuKey() {
        return null;
    }

    private static int button(int b) {
        if (b == InputConstants.MOUSE_BUTTON_LEFT) return 0;
        if (b == InputConstants.MOUSE_BUTTON_RIGHT) return 1;
        if (b == InputConstants.MOUSE_BUTTON_MIDDLE) return 2;
        return b;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        background(Canvas.of(g));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        draw(Canvas.of(g), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        return onClick(event.x(), event.y(), button(event.button())) || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return onDrag(event.x(), event.y(), dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        onRelease();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        return onScroll(x, y, sy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        KeyMapping key = menuKey();
        if (onKey(event.key(), event.scancode(), event.isEscape(), key != null && key.matches(event))) return true;
        return super.keyPressed(event);
    }
}
