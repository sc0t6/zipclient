package lol.zipclient.mixin;

import java.util.Locale;
import lol.zipclient.ZipClient;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlDevice")
public abstract class BufferStorageMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/BufferStorage;create(Lorg/lwjgl/opengl/GLCapabilities;Ljava/util/Set;Z)Lcom/mojang/renderpearl/backend/opengl/BufferStorage;"), index = 2, require = 0)
    private boolean zipclient$fastUploads(boolean blocked) {
        if (!blocked || !ZipClient.config().fastRender) return blocked;
        String vendor = GL11.glGetString(GL11.GL_VENDOR);
        return vendor == null || !vendor.toUpperCase(Locale.ROOT).contains("NVIDIA");
    }
}
