package net.vulkanmod.mixin.compatibility.modernui;

import icyllis.modernui.mc.MinecraftDrawHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.ArrayList;

/** Render-thread list populated by ViewRootImpl.swapFrameTask(). */
@Pseudo
@Mixin(targets = "icyllis.modernui.mc.UIManager$ViewRootImpl", remap = false)
public interface ModernUiViewRootAccessor {
    @Accessor("mRawDrawHandlers")
    ArrayList<MinecraftDrawHandler> vulkanmod$getRawDrawHandlers();
}
