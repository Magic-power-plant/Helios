package net.vulkanmod.vulkan.queue;

public abstract class Queue {
    public static int waitDeviceIdle(Object device) {
        return org.lwjgl.vulkan.VK10.vkDeviceWaitIdle(device);
    }
}
