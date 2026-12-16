package net.vulkanmod.vulkan.framebuffer;

import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import net.vulkanmod.Initializer;
import net.vulkanmod.config.SharedRenderSettings;
import net.vulkanmod.dev.PerformanceProbe;
import net.vulkanmod.render.util.MathUtil;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.texture.VulkanImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static net.vulkanmod.vulkan.Vulkan.*;
import static org.lwjgl.glfw.GLFW.GLFW_CLIENT_API;
import static org.lwjgl.glfw.GLFW.GLFW_NO_API;
import static org.lwjgl.glfw.GLFW.glfwGetWindowAttrib;
import static net.vulkanmod.vulkan.device.DeviceManager.vkDevice;
import static net.vulkanmod.vulkan.util.VUtil.UINT32_MAX;
import static org.lwjgl.glfw.GLFW.glfwGetFramebufferSize;
import static org.lwjgl.system.MemoryStack.stackGet;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK10.*;

public class SwapChain extends Framebuffer {
    // Necessary until tearing-control-unstable-v1 is fully implemented on all GPU Drivers for Wayland
    // (As Immediate Mode (and by extension Screen tearing) doesn't exist on some Wayland installations currently)
    private static final int defUncappedMode = checkPresentMode(VK_PRESENT_MODE_IMMEDIATE_KHR, VK_PRESENT_MODE_MAILBOX_KHR);

    private final Long2ReferenceOpenHashMap<long[]> FBO_map = new Long2ReferenceOpenHashMap<>();

    private long swapChainId = VK_NULL_HANDLE;
    private int presentMode;
    private int requestedImages;
    private List<VulkanImage> swapChainImages;
    private VkExtent2D extent2D;
    private long generation;
    public boolean isBGRAformat;
    private boolean transferSourceUsageEnabled;
    /** Usage the swapchain images were created with; recorded on their VulkanImage wrappers. */
    private int imageUsage;
    private boolean vsync = false;

    public SwapChain() {
        this.attachmentCount = 2;
        this.depthFormat = Vulkan.getDefaultDepthFormat();

        this.hasColorAttachment = true;
        this.hasDepthAttachment = true;

        recreate();
    }

    public void recreate() {
        if (this.depthAttachment != null) {
            this.depthAttachment.free();
            this.depthAttachment = null;
        }

        if (!DYNAMIC_RENDERING) {
            this.FBO_map.forEach((pass, framebuffers) -> Arrays.stream(framebuffers).forEach(id -> vkDestroyFramebuffer(getVkDevice(), id, null)));
            this.FBO_map.clear();
        }

        if (PerformanceProbe.OFFSCREEN && swapChainImages != null)
            swapChainImages.forEach(VulkanImage::doFree);
        createSwapChain();
    }

    private void createSwapChain() {
        generation++;
        try (MemoryStack stack = stackPush()) {
            VkDevice device = Vulkan.getVkDevice();
            int clientApi = glfwGetWindowAttrib(window, GLFW_CLIENT_API);
            Initializer.LOGGER.info(
                    "SwapChain: create start windowClientApi={} compatibilityInstanceMode={}",
                    clientApi == GLFW_NO_API ? "GLFW_NO_API" : Integer.toString(clientApi),
                    Vulkan.isCompatibilityInstanceMode()
            );
            DeviceManager.SurfaceProperties surfaceProperties = DeviceManager.querySurfaceProperties(device.getPhysicalDevice(), stack);

            VkSurfaceFormatKHR surfaceFormat = getFormat(surfaceProperties.formats);
            int presentMode = getPresentMode(surfaceProperties.presentModes);
            VkExtent2D extent = getExtent(surfaceProperties.capabilities);

            if (extent.width() == 0 && extent.height() == 0) {
                if (this.swapChainId != VK_NULL_HANDLE) {
                    this.swapChainImages.forEach(VulkanImage::destroyViews);
                    vkDestroySwapchainKHR(device, this.swapChainId, null);
                    this.swapChainId = VK_NULL_HANDLE;
                }

                this.width = 0;
                this.height = 0;
                this.requestedImages = 0;
                this.transferSourceUsageEnabled = false;
                this.swapChainImages = new ArrayList<>();
                return;
            }

            this.format = surfaceFormat.format();
            this.extent2D = VkExtent2D.create().set(extent);
            this.width = extent.width();
            this.height = extent.height();
            if (PerformanceProbe.OFFSCREEN) {
                createOffscreenImages();
                createDepthResources();
                return;
            }

            var capabilities = surfaceProperties.capabilities;
            requestedImages = Math.max(capabilities.minImageCount() + 1, Initializer.CONFIG.swapchainImages);
            if (capabilities.maxImageCount() > 0)
                requestedImages = Math.min(requestedImages, capabilities.maxImageCount());

            IntBuffer imageCount = stack.ints(requestedImages);

            VkSwapchainCreateInfoKHR createInfo = VkSwapchainCreateInfoKHR.calloc(stack);

            createInfo.sType(VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR);
            createInfo.surface(Vulkan.getSurface());

            // Image settings
            createInfo.minImageCount(requestedImages);
            createInfo.imageFormat(this.format);
            createInfo.imageColorSpace(surfaceFormat.colorSpace());
            createInfo.imageExtent(extent);
            createInfo.imageArrayLayers(1);
            int imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
            boolean captureRequested = Boolean.getBoolean("vulkanmod.devMode")
                    && (Boolean.getBoolean("vulkanmod.devScreenCapture")
                    || Boolean.getBoolean("vulkanmod.devCameraSequence"));
            boolean transferSourceSupported = (surfaceProperties.capabilities.supportedUsageFlags()
                    & VK_IMAGE_USAGE_TRANSFER_SRC_BIT) != 0;
            this.transferSourceUsageEnabled = transferSourceSupported;
            if (this.transferSourceUsageEnabled) {
                imageUsage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
            } else if (captureRequested) {
                Initializer.LOGGER.warn("VULKANMOD_SAFE_CAPTURE_BLOCKED reason=surface_transfer_src_unsupported supportedUsageFlags={}",
                        surfaceProperties.capabilities.supportedUsageFlags());
            }
            createInfo.imageUsage(imageUsage);
            this.imageUsage = imageUsage;

            Queue.QueueFamilyIndices indices = Queue.getQueueFamilies();

            if (indices.graphicsFamily != indices.presentFamily) {
                createInfo.imageSharingMode(VK_SHARING_MODE_CONCURRENT);
                createInfo.pQueueFamilyIndices(stack.ints(indices.graphicsFamily, indices.presentFamily));
            } else {
                createInfo.imageSharingMode(VK_SHARING_MODE_EXCLUSIVE);
            }

            createInfo.preTransform(surfaceProperties.capabilities.currentTransform());
            createInfo.compositeAlpha(VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR);
            createInfo.presentMode(presentMode);
            createInfo.clipped(true);

            if (this.swapChainId != VK_NULL_HANDLE) {
                this.swapChainImages.forEach(VulkanImage::destroyViews);
                vkDestroySwapchainKHR(device, this.swapChainId, null);
            }

            LongBuffer pSwapChain = stack.longs(VK_NULL_HANDLE);

            int result = vkCreateSwapchainKHR(device, createInfo, null, pSwapChain);
            Initializer.LOGGER.info("SwapChain: vkCreateSwapchainKHR result={}", net.vulkanmod.vulkan.util.VkResult.decode(result));
            Vulkan.checkResult(result, "Failed to create swap chain");

            this.swapChainId = pSwapChain.get(0);
            this.presentMode = presentMode;

            Vulkan.checkResult(vkGetSwapchainImagesKHR(device, this.swapChainId, imageCount, null),
                    "Failed to query swapchain image count");

            LongBuffer pSwapchainImages = stack.mallocLong(imageCount.get(0));

            Vulkan.checkResult(vkGetSwapchainImagesKHR(device, this.swapChainId, imageCount, pSwapchainImages),
                    "Failed to enumerate swapchain images");
            Initializer.LOGGER.info("SwapChain: requestedImages={} actualImages={} presentMode={}",
                    requestedImages, imageCount.get(0), getPresentModeName());

            this.swapChainImages = new ArrayList<>(imageCount.get(0));

            for (int i = 0; i < imageCount.get(0); i++) {
                long imageId = pSwapchainImages.get(i);
                long imageView = VulkanImage.createImageView(imageId, this.format, VK_IMAGE_ASPECT_COLOR_BIT, 1, 1);

                VulkanImage image = new VulkanImage("Swapchain", imageId, this.format, 1, this.width, this.height, 4, this.imageUsage, imageView);
                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_IMAGE, imageId,
                        "SwapchainImage[generation=" + this.generation + ",index=" + i + "]");
                Vulkan.setDebugLabel(stack, VK_OBJECT_TYPE_IMAGE_VIEW, imageView,
                        "SwapchainImageView[generation=" + this.generation + ",index=" + i + "]");
                long samplerId = SamplerManager.getSampler(true, true, 0);
                image.setSampler(samplerId);
                this.swapChainImages.add(image);
            }
        }

        createDepthResources();
    }

    /** The timing control reuses each private color target only after its slot fence. */
    private void createOffscreenImages() {
        int slots = SharedRenderSettings.frameQueueSize();
        swapChainImages = new ArrayList<>(slots);
        transferSourceUsageEnabled = true;
        imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        for (int slot = 0; slot < slots; slot++) {
            swapChainImages.add(VulkanImage.builder(width, height)
                    .setName("Offscreen[" + slot + "]").setFormat(format).setUsage(imageUsage)
                    .setClamp(true).setLinearFiltering(true).createVulkanImage());
        }
    }

    private long[] createFramebuffers(RenderPass renderPass) {

        try (MemoryStack stack = MemoryStack.stackPush()) {

            long[] framebuffers = new long[this.swapChainImages.size()];

            for (int i = 0; i < this.swapChainImages.size(); ++i) {
                LongBuffer attachments = stack.longs(this.swapChainImages.get(i).getImageView(), this.depthAttachment.getImageView());

                LongBuffer pFramebuffer = stack.mallocLong(1);

                VkFramebufferCreateInfo framebufferInfo = VkFramebufferCreateInfo.calloc(stack);
                framebufferInfo.sType(VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO);
                framebufferInfo.renderPass(renderPass.getId());
                framebufferInfo.width(this.width);
                framebufferInfo.height(this.height);
                framebufferInfo.layers(1);
                framebufferInfo.pAttachments(attachments);

                if (vkCreateFramebuffer(Vulkan.getVkDevice(), framebufferInfo, null, pFramebuffer) != VK_SUCCESS) {
                    throw new RuntimeException("Failed to create framebuffer");
                }

                framebuffers[i] = pFramebuffer.get(0);
            }

            return framebuffers;
        }
    }

    private void createDepthResources() {
        int usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT
                | VK_IMAGE_USAGE_TRANSFER_SRC_BIT; // GL depth picking reads the actual default depth image.
        if (net.vulkanmod.render.PostGpuRouting.supportsTransparency()
                || (net.vulkanmod.render.TargetGpuRouting.ENABLED && depthFormat == VK_FORMAT_D32_SFLOAT)) {
            usage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        }
        this.depthAttachment = VulkanImage.createDepthImage(depthFormat, this.width, this.height, usage, false, false);
    }

    @Override
    protected long getFramebufferId(RenderPass renderPass) {
        if (Vulkan.ENABLE_VALIDATION_LAYERS && !Renderer.hasAcquiredSwapchainImage()) {
            throw new IllegalStateException("swapchain framebuffer requested without an acquired image");
        }
        long[] framebuffers = this.FBO_map.computeIfAbsent(renderPass.id, renderPass1 -> createFramebuffers(renderPass));
        return framebuffers[Renderer.getCurrentImage()];
    }

    public void cleanUp() {
        VkDevice device = Vulkan.getVkDevice();

        if (!DYNAMIC_RENDERING) {
            this.FBO_map.forEach((pass, framebuffers) -> Arrays.stream(framebuffers).forEach(id -> vkDestroyFramebuffer(getVkDevice(), id, null)));
            this.FBO_map.clear();
        }

        if (PerformanceProbe.OFFSCREEN) {
            swapChainImages.forEach(VulkanImage::doFree);
        } else {
            swapChainImages.forEach(VulkanImage::destroyViews);
            vkDestroySwapchainKHR(device, this.swapChainId, null);
        }
        if (depthAttachment != null) depthAttachment.free();
    }

    public long getId() {
        return this.swapChainId;
    }

    public List<VulkanImage> getImages() {
        return this.swapChainImages;
    }

    public long getImageId(int i) {
        return this.swapChainImages.get(i).getId();
    }

    public VkExtent2D getExtent() {
        return this.extent2D;
    }

    public VulkanImage getColorAttachment() {
        if (Vulkan.ENABLE_VALIDATION_LAYERS && Renderer.getInstance().getMainPass() != null
                && !Renderer.hasAcquiredSwapchainImage()) {
            throw new IllegalStateException("swapchain color attachment requested without an acquired image");
        }
        int index = Renderer.hasAcquiredSwapchainImage() ? Renderer.getCurrentImage() : 0;
        return this.swapChainImages.get(index);
    }

    @Override
    public VulkanImage getColorAttachment(int index) {
        if (index != 0) {
            throw new IndexOutOfBoundsException(index);
        }
        return getColorAttachment();
    }

    @Override
    public VulkanImage[] getColorAttachments() {
        return new VulkanImage[] { getColorAttachment() };
    }

    @Override
    public int getColorAttachmentCount() {
        return 1;
    }

    public long getImageView(int i) {
        return this.swapChainImages.get(i).getImageView();
    }

    private VkSurfaceFormatKHR getFormat(VkSurfaceFormatKHR.Buffer availableFormats) {
        List<VkSurfaceFormatKHR> list = availableFormats.stream().toList();

        VkSurfaceFormatKHR format = list.get(0);

        for (VkSurfaceFormatKHR availableFormat : list) {
            if (availableFormat.format() == VK_FORMAT_R8G8B8A8_UNORM && availableFormat.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR)
                return availableFormat;

            if (availableFormat.format() == VK_FORMAT_B8G8R8A8_UNORM && availableFormat.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                format = availableFormat;
            }
        }

        if (format.format() == VK_FORMAT_B8G8R8A8_UNORM)
            isBGRAformat = true;
        return format;
    }

    private int getPresentMode(IntBuffer availablePresentModes) {
        int requestedMode = vsync ? VK_PRESENT_MODE_FIFO_KHR : defUncappedMode;
        if (net.vulkanmod.dev.PerformanceProbe.ENABLED) {
            requestedMode = switch (System.getProperty("vulkanmod.performance.presentMode", "auto")) {
                case "immediate" -> VK_PRESENT_MODE_IMMEDIATE_KHR;
                case "mailbox" -> VK_PRESENT_MODE_MAILBOX_KHR;
                case "fifo" -> VK_PRESENT_MODE_FIFO_KHR;
                default -> requestedMode;
            };
        }

        // FIFO mode is the only mode that has to be supported
        if (requestedMode == VK_PRESENT_MODE_FIFO_KHR)
            return VK_PRESENT_MODE_FIFO_KHR;

        for (int i = 0; i < availablePresentModes.capacity(); i++) {
            if (availablePresentModes.get(i) == requestedMode) {
                return requestedMode;
            }
        }

        Initializer.LOGGER.warn("Requested mode not supported: " + getDisplayModeString(requestedMode) + ": using FIFO present mode");
        return VK_PRESENT_MODE_FIFO_KHR;
    }

    public int getRequestedImages() {
        return requestedImages;
    }

    public String getPresentModeName() {
        return PerformanceProbe.OFFSCREEN ? "offscreen" : getDisplayModeString(presentMode);
    }

    private String getDisplayModeString(int mode) {
        return switch (mode) {
            case VK_PRESENT_MODE_IMMEDIATE_KHR -> "immediate";
            case VK_PRESENT_MODE_MAILBOX_KHR -> "mailbox";
            case VK_PRESENT_MODE_FIFO_RELAXED_KHR -> "fifo_relaxed";
            default -> "fifo";
        };
    }

    private static VkExtent2D getExtent(VkSurfaceCapabilitiesKHR capabilities) {

        if (capabilities.currentExtent().width() != UINT32_MAX) {
            return capabilities.currentExtent();
        }

        // Fallback
        IntBuffer width = stackGet().ints(0);
        IntBuffer height = stackGet().ints(0);

        glfwGetFramebufferSize(window, width, height);

        VkExtent2D actualExtent = VkExtent2D.malloc(stackGet()).set(width.get(0), height.get(0));

        VkExtent2D minExtent = capabilities.minImageExtent();
        VkExtent2D maxExtent = capabilities.maxImageExtent();

        actualExtent.width(MathUtil.clamp(minExtent.width(), maxExtent.width(), actualExtent.width()));
        actualExtent.height(MathUtil.clamp(minExtent.height(), maxExtent.height(), actualExtent.height()));

        return actualExtent;
    }

    private static int checkPresentMode(int... requestedModes) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var a = DeviceManager.querySurfaceProperties(vkDevice.getPhysicalDevice(), stack).presentModes;
            for (int dMode : requestedModes) {
                for (int i = 0; i < a.capacity(); i++) {
                    if (a.get(i) == dMode) {
                        return dMode;
                    }
                }
            }
            return VK_PRESENT_MODE_FIFO_KHR; // If None of the request modes exist/are supported by Driver
        }
    }

    public boolean isVsync() {
        return this.vsync;
    }

    public void setVsync(boolean vsync) {
        this.vsync = vsync;
    }

    public int getImagesNum() {
        return this.swapChainImages.size();
    }

    public long getGeneration() {
        return this.generation;
    }

    public boolean isTransferSourceUsageEnabled() {
        return this.transferSourceUsageEnabled;
    }
}
