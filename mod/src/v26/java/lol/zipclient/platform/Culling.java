package lol.zipclient.platform;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import lol.zipclient.ZipClient;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class Culling {
    private static final Class<?> TYPE;
    private static final MethodHandle CULLED;
    private static final MethodHandle FORCED;
    private static final MethodHandle GLOW;

    static {
        Class<?> type = null;
        MethodHandle culled = null;
        MethodHandle forced = null;
        MethodHandle glow = null;
        try {
            type = Class.forName("dev.tr7zw.entityculling.access.Cullable", false, Culling.class.getClassLoader());
            MethodType bool = MethodType.methodType(boolean.class, Object.class);
            culled = MethodHandles.publicLookup().findVirtual(type, "isCulled", MethodType.methodType(boolean.class)).asType(bool);
            forced = MethodHandles.publicLookup().findVirtual(type, "isForcedVisible", MethodType.methodType(boolean.class)).asType(bool);
            glow = MethodHandles.publicLookup().findVirtual(type, "isShouldEntityAppearGlowing", MethodType.methodType(boolean.class)).asType(bool);
        } catch (ReflectiveOperationException | LinkageError e) {
            type = null;
        }
        TYPE = type;
        CULLED = culled;
        FORCED = forced;
        GLOW = glow;
    }

    private Culling() {
    }

    public static boolean hidden(Entity entity) {
        if (TYPE == null || !TYPE.isInstance(entity) || entity instanceof Player || entity.hasCustomName() || !ZipClient.config().fastRender) return false;
        try {
            return (boolean) CULLED.invokeExact((Object) entity) && !(boolean) FORCED.invokeExact((Object) entity) && !(boolean) GLOW.invokeExact((Object) entity);
        } catch (Throwable t) {
            return false;
        }
    }
}
