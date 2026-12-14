package net.vulkanmod.mixin.debug;

import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.memory.MemoryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Mixin(DebugScreenOverlay.class)
public class DebugScreenOverlayM {

    @Inject(method = "getSystemInformation", at = @At("RETURN"), cancellable = true)
    private void addVulkanSystemInfo(CallbackInfoReturnable<List<String>> cir) {
        List<String> lines = cir.getReturnValue();
        if (lines == null) {
            return;
        }

        lines = new ArrayList<>(lines);
        cir.setReturnValue(lines);

        lines.add("");
        lines.add(String.format(Locale.ROOT, "Helios %s", Initializer.getVersion()));
        lines.add(String.format(Locale.ROOT, "Off-heap: %dMB", this.getOffHeapMemoryMb()));

        MemoryManager memoryManager = MemoryManager.getInstance();
        if (memoryManager != null) {
            lines.add(String.format(Locale.ROOT, "NativeMemory: %dMB", memoryManager.getNativeMemoryMB()));
            lines.add(String.format(Locale.ROOT, "DeviceMemory: %dMB", memoryManager.getAllocatedDeviceMemoryMB()));
        }
    }

    private long getOffHeapMemoryMb() {
        return ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage().getUsed() / 1024L / 1024L;
    }
}
