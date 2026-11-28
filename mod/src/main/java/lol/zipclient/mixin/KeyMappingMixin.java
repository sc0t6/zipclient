package lol.zipclient.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import lol.zipclient.hud.Tracker;
import lol.zipclient.platform.Platform;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
public abstract class KeyMappingMixin {
    @Inject(method = "click", at = @At("HEAD"), require = 0)
    private static void zipclient$count(InputConstants.Key key, CallbackInfo ci) {
        var options = Minecraft.getInstance().options;
        if (options == null) return;
        if (key.equals(Platform.boundKey(options.keyAttack))) Tracker.left();
        else if (key.equals(Platform.boundKey(options.keyUse))) Tracker.right();
    }
}
