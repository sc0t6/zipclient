package lol.zipclient.platform;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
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

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        Canvas.blurHook = () -> renderBlurredBackground(delta);
        background(Canvas.of(g));
        Canvas.blurHook = null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g, mouseX, mouseY, delta);
        draw(Canvas.of(g), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return onClick(x, y, button) || super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        return onDrag(x, y, dx, dy) || super.mouseDragged(x, y, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        onRelease();
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        return onScroll(x, y, sy);
    }

    @Override
    public boolean keyPressed(int code, int scancode, int modifiers) {
        KeyMapping key = menuKey();
        if (onKey(code, scancode, code == InputConstants.KEY_ESCAPE, key != null && key.matches(code, scancode))) return true;
        return super.keyPressed(code, scancode, modifiers);
    }
}
