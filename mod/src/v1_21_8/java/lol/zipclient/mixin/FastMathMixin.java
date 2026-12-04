package lol.zipclient.mixin;

import lol.zipclient.FastMath;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Mth.class)
public abstract class FastMathMixin {
    @Shadow
    @Final
    private static float[] SIN;

    @Overwrite
    public static float sin(float value) {
        if (FastMath.active()) return FastMath.sin(value);
        return SIN[(int) (value * 10430.378F) & 65535];
    }

    @Overwrite
    public static float cos(float value) {
        if (FastMath.active()) return FastMath.cos(value);
        return SIN[(int) (value * 10430.378F + 16384.0F) & 65535];
    }
}
