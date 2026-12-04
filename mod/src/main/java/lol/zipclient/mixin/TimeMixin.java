package lol.zipclient.mixin;

import lol.zipclient.Auto;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class TimeMixin {
    @Inject(method = "handleSetTime", at = @At("RETURN"), require = 0)
    private void zipclient$time(CallbackInfo ci) {
        Auto.timePacket();
    }
}
