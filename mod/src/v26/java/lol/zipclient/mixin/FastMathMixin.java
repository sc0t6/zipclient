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
    public static float sin(double value) {
        if (FastMath.active()) return FastMath.sin(value);
        return SIN[(int) ((long) (value * 10430.378350470453) & 65535L)];
    }

    @Overwrite
    public static float cos(double value) {
        if (FastMath.active()) return FastMath.cos(value);
        return SIN[(int) ((long) (value * 10430.378350470453 + 16384.0) & 65535L)];
    }
}
