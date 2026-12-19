package net.vulkanmod.vulkan;

import net.vulkanmod.Initializer;
import net.vulkanmod.integration.runtime.RenderIntegrations;
import net.vulkanmod.api.device.DeviceCapabilitySnapshot;
import net.vulkanmod.internal.device.DeviceRequirementRegistry;
import net.vulkanmod.internal.device.DeviceRequirementMetadataDiscovery;
import net.vulkanmod.vulkan.device.Device;
import net.vulkanmod.vulkan.device.DeviceManager;
import net.vulkanmod.vulkan.framebuffer.SwapChain;
import net.vulkanmod.vulkan.framebuffer.RenderPass;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.StagingBuffer;
import net.vulkanmod.internal.gpu.ManagedGpuResourceManager;
import net.vulkanmod.internal.gpu.RayTracingManager;
import net.vulkanmod.internal.gpu.WorldCompositorManager;
import net.vulkanmod.render.chunk.buffer.UploadManager;
import net.vulkanmod.render.RenderManager;
import net.vulkanmod.vulkan.queue.Queue;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.texture.SamplerManager;
import net.vulkanmod.vulkan.util.VkResult;
import net.vulkanmod.dev.DepthStencilFormatProbe;
import net.vulkanmod.dev.VulkanValidationProbe;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.system.FunctionProvider;
import org.lwjgl.system.JNI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.system.windows.WindowsLibrary;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.*;

import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.*;

import static java.util.stream.Collectors.toSet;
import static net.vulkanmod.vulkan.queue.Queue.getQueueFamilies;
import static net.vulkanmod.vulkan.util.VUtil.asPointerBuffer;
import static org.lwjgl.system.MemoryStack.*;
import static org.lwjgl.system.MemoryUtil.memAddress;
import static org.lwjgl.system.MemoryUtil.memPointerBufferSafe;
import static org.lwjgl.system.MemoryUtil.NULL;
import static org.lwjgl.util.vma.Vma.vmaCreateAllocator;
import static org.lwjgl.util.vma.Vma.vmaDestroyAllocator;
import static org.lwjgl.vulkan.EXTDebugUtils.*;
import static org.lwjgl.vulkan.KHRDynamicRendering.VK_KHR_DYNAMIC_RENDERING_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRSwapchain.VK_KHR_SWAPCHAIN_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRWin32Surface.vkCreateWin32SurfaceKHR;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK12.VK_API_VERSION_1_2;

@SuppressWarnings("all")
public class Vulkan {
    private static final sun.misc.Unsafe UNSAFE = getUnsafe();
    private static final long POINTER_ADDRESS_OFFSET = fieldOffset(org.lwjgl.system.Pointer.Default.class, "address");
    private static final long INSTANCE_CAPABILITIES_OFFSET = fieldOffset("org.lwjgl.vulkan.DispatchableHandleInstance", "capabilities");
    private static final long GLFW_GET_REQUIRED_INSTANCE_EXTENSIONS = glfwFunctionAddress("glfwGetRequiredInstanceExtensions");
    private static final long GLFW_CREATE_WINDOW_SURFACE = glfwFunctionAddress("glfwCreateWindowSurface");

    /** Development-only; normal launches remain validation-free by default. */
    public static final boolean ENABLE_VALIDATION_LAYERS =
            Boolean.getBoolean("vulkanmod.validation");
    public static final boolean SYNC_VALIDATION = ENABLE_VALIDATION_LAYERS
            && Boolean.getBoolean("vulkanmod.syncValidation");

    public static final boolean DYNAMIC_RENDERING = false;

    public enum ShutdownState {
        RUNNING,
        SHUTTING_DOWN,
        DESTROYED
    }

    private static volatile ShutdownState shutdownState = ShutdownState.RUNNING;

    public static final Set<String> VALIDATION_LAYERS;

    static {
        if (ENABLE_VALIDATION_LAYERS) {
            VALIDATION_LAYERS = new HashSet<>();
            VALIDATION_LAYERS.add("VK_LAYER_KHRONOS_validation");
//            VALIDATION_LAYERS.add("VK_LAYER_KHRONOS_synchronization2");

        } else {
            // We are not going to use it, so we don't create it
            VALIDATION_LAYERS = null;
        }
    }

    public static final Set<String> REQUIRED_EXTENSION = getRequiredExtensionSet();

    private static Set<String> getRequiredExtensionSet() {
        ArrayList<String> extensions = new ArrayList<>(List.of(VK_KHR_SWAPCHAIN_EXTENSION_NAME));

        if (DYNAMIC_RENDERING) {
            extensions.add(VK_KHR_DYNAMIC_RENDERING_EXTENSION_NAME);
        }

        return new HashSet<>(extensions);
    }

    private static int debugCallback(int messageSeverity, int messageType, long pCallbackData, long pUserData) {

        VkDebugUtilsMessengerCallbackDataEXT callbackData = VkDebugUtilsMessengerCallbackDataEXT.create(pCallbackData);

        String s;
        if ((messageSeverity & VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT) != 0) {
            s = "\u001B[31m" + callbackData.pMessageString();

//            System.err.println("Stack dump:");
//            Thread.dumpStack();
        } else {
            s = callbackData.pMessageString();
        }

        String messageId = callbackData.pMessageIdNameString();
        VulkanValidationProbe.record(messageSeverity, messageId, callbackData.pMessageString());
        System.err.println(s);

        return VK_FALSE;
    }

    private static int createDebugUtilsMessengerEXT(VkInstance instance, VkDebugUtilsMessengerCreateInfoEXT createInfo,
                                                    VkAllocationCallbacks allocationCallbacks, LongBuffer pDebugMessenger) {

        if (vkGetInstanceProcAddr(instance, "vkCreateDebugUtilsMessengerEXT") != NULL) {
            return vkCreateDebugUtilsMessengerEXT(instance, createInfo, allocationCallbacks, pDebugMessenger);
        }

        return VK_ERROR_EXTENSION_NOT_PRESENT;
    }

    private static void destroyDebugUtilsMessengerEXT(VkInstance instance, long debugMessenger, VkAllocationCallbacks allocationCallbacks) {

        if (vkGetInstanceProcAddr(instance, "vkDestroyDebugUtilsMessengerEXT") != NULL) {
            vkDestroyDebugUtilsMessengerEXT(instance, debugMessenger, allocationCallbacks);
        }

    }

    public static VkDevice getVkDevice() {
        return DeviceManager.vkDevice;
    }

    public static long getAllocator() {
        return allocator;
    }

    public static boolean isCompatibilityInstanceMode() {
        return compatibilityInstanceMode;
    }

    public static long window;

    private static VkInstance instance;
    private static long debugMessenger;
    private static long surface;
    private static boolean compatibilityInstanceMode;

    private static long commandPool;

    private static long allocator;

    private static StagingBuffer[] stagingBuffers;

    public static boolean use24BitsDepthFormat = true;
    private static int DEFAULT_DEPTH_FORMAT = 0;

    public static void initVulkan(long window) {
        Initializer.LOGGER.info("Vulkan init: createInstance");
        createInstance();
        Initializer.LOGGER.info("Vulkan init: setupDebugMessenger");
        setupDebugMessenger();
        Initializer.LOGGER.info("Vulkan init: createSurface");
        createSurface(window);

        Initializer.LOGGER.info("Vulkan init: discoverDeviceRequirements");
        DeviceRequirementMetadataDiscovery.discover();
        Initializer.LOGGER.info("Vulkan init: initDeviceManager");
        DeviceManager.init(instance);

        if (Boolean.getBoolean("vulkanmod.devDepthStencilFormatProbe")) {
            DepthStencilFormatProbe.run();
        }

        Initializer.LOGGER.info("Vulkan init: createVma");
        createVma();
        Initializer.LOGGER.info("Vulkan init: createMemoryTypes");
        MemoryTypes.createMemoryTypes();

        Initializer.LOGGER.info("Vulkan init: createCommandPool");
        createCommandPool();

        Initializer.LOGGER.info("Vulkan init: setupDepthFormat");
        setupDepthFormat();
        Initializer.LOGGER.info("Vulkan init: complete");
    }

    static void createStagingBuffers() {
        if (stagingBuffers != null) {
            freeStagingBuffers();
        }

        stagingBuffers = new StagingBuffer[Renderer.getFramesNum()];

        for (int i = 0; i < stagingBuffers.length; ++i) {
            stagingBuffers[i] = new StagingBuffer();
        }
    }

    static void setupDepthFormat() {
        // RenderTarget allocates GL_DEPTH_COMPONENT. Vulkan depth copies require exactly
        // matching formats even when the optional GPU facade is disabled.
        var depth = net.vulkanmod.integration.opengl.FormatCapabilitySelector.selectForDevice(
                net.vulkanmod.integration.opengl.GlFormatTranslator.translate(org.lwjgl.opengl.GL11.GL_DEPTH_COMPONENT),
                net.vulkanmod.integration.opengl.FormatCapabilitySelector.COMPATIBILITY_DEPTH_STENCIL_FEATURES);
        DEFAULT_DEPTH_FORMAT = depth.supported() ? depth.format()
                : DeviceManager.findDepthFormat(use24BitsDepthFormat && !net.vulkanmod.render.PostGpuRouting.ENABLED);
    }

    public static synchronized void waitIdle() {
        if (DeviceManager.vkDevice == null || isShuttingDown()) return;
        Synchronization.checkResult(Queue.waitDeviceIdle(DeviceManager.vkDevice), "Device idle wait");
    }

    public static synchronized void cleanUp() {
        if (DeviceManager.vkDevice == null || isShuttingDown()) {
            return;
        }
        shutdownState = ShutdownState.SHUTTING_DOWN;

        RenderIntegrations.shutdown();

        if (UploadManager.INSTANCE != null) {
            UploadManager.INSTANCE.submitUploads();
        }
        try {
            RenderManager.getInstance().shutdown();
        } catch (RuntimeException | Error failure) {
            Initializer.LOGGER.warn("Render manager shutdown failed; continuing GPU cleanup", failure);
        }
        Synchronization.checkResult(Queue.waitDeviceIdle(DeviceManager.vkDevice), "Shutdown device idle wait");
        Synchronization.INSTANCE.waitFences();
        net.vulkanmod.gpu.GpuDevice.shutdown();
        RayTracingManager.shutdown();
        WorldCompositorManager.INSTANCE.shutdown();
        // Overlay-owned managed images/buffers must close before the managed
        // resource leak census.  Otherwise a normal addon shutdown is
        // reported as a leak and the resource is only closed one step later
        // by OverlayManager.
        net.vulkanmod.internal.overlay.OverlayManager.shutdownRuntime();
        ManagedGpuResourceManager.shutdownRuntime();

        if (Renderer.getInstance() != null) {
            Renderer.getInstance().cleanUpResources();
        }

        freeStagingBuffers();

        MemoryManager memoryManager = MemoryManager.getInstance();
        if (memoryManager != null) {
            memoryManager.finalDrainAfterDeviceIdle();
            int leakedRenderPasses = RenderPass.cleanUpLeakedAfterDeviceIdle();
            if (leakedRenderPasses > 0) {
                Initializer.LOGGER.warn("VULKANMOD_RENDERPASS_SHUTDOWN_RECOVERY destroyed={} after device idle",
                        leakedRenderPasses);
            }
            int leakedFramebuffers = net.vulkanmod.vulkan.framebuffer.Framebuffer.cleanUpLeakedAfterDeviceIdle();
            if (leakedFramebuffers > 0) {
                Initializer.LOGGER.warn("VULKANMOD_FRAMEBUFFER_SHUTDOWN_RECOVERY destroyed={} after device idle",
                        leakedFramebuffers);
            }
            Initializer.LOGGER.info("VULKANMOD_FINAL_VMA_CENSUS buffers={} images={}",
                    memoryManager.liveBufferCount(), memoryManager.liveImageCount());
        }

        if (commandPool != 0) vkDestroyCommandPool(DeviceManager.vkDevice, commandPool, null);
        if (Renderer.getInstance() != null) Pipeline.destroyPipelineCache();
        if (allocator != 0) vmaDestroyAllocator(allocator);

        SamplerManager.cleanUp();
        DeviceManager.destroy();
        Initializer.LOGGER.info("VULKANMOD_VALIDATION_FINAL {}", VulkanValidationProbe.summary());
        destroyDebugUtilsMessengerEXT(instance, debugMessenger, null);
        KHRSurface.vkDestroySurfaceKHR(instance, surface, null);
        vkDestroyInstance(instance, null);
        shutdownState = ShutdownState.DESTROYED;
        Renderer.clearInstance();
    }

    public static boolean isShuttingDown() {
        return shutdownState != ShutdownState.RUNNING;
    }

    public static ShutdownState shutdownState() {
        return shutdownState;
    }

    private static void freeStagingBuffers() {
        if (stagingBuffers == null) return;
        for (StagingBuffer buffer : stagingBuffers) {
            if (buffer != null) buffer.scheduleFree();
        }
    }

    private static void createInstance() {
        if (ENABLE_VALIDATION_LAYERS) {
            if (!checkValidationLayerSupport()) {
                throw new RuntimeException("Validation requested but VK_LAYER_KHRONOS_validation is unavailable");
            }
            if (!checkDebugUtilsExtensionSupport()) {
                throw new RuntimeException("Validation requested but VK_EXT_debug_utils is unavailable");
            }
        }

        try (MemoryStack stack = stackPush()) {

            // Use calloc to initialize the structs with 0s. Otherwise, the program can crash due to random values

            VkApplicationInfo appInfo = VkApplicationInfo.calloc(stack);

            appInfo.sType(VK_STRUCTURE_TYPE_APPLICATION_INFO);
            appInfo.pApplicationName(stack.UTF8Safe("Helios"));
            appInfo.applicationVersion(VK_MAKE_VERSION(1, 0, 0));
            appInfo.pEngineName(stack.UTF8Safe("Helios Engine"));
            appInfo.engineVersion(VK_MAKE_VERSION(1, 0, 0));
            appInfo.apiVersion(VK_API_VERSION_1_2);

            VkInstanceCreateInfo createInfo = VkInstanceCreateInfo.calloc(stack);

            createInfo.sType(VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO);
            createInfo.pApplicationInfo(appInfo);
            createInfo.ppEnabledExtensionNames(getRequiredInstanceExtensions());

            if (ENABLE_VALIDATION_LAYERS) {

                createInfo.ppEnabledLayerNames(asPointerBuffer(VALIDATION_LAYERS));

                VkDebugUtilsMessengerCreateInfoEXT debugCreateInfo = VkDebugUtilsMessengerCreateInfoEXT.calloc(stack);
                populateDebugMessengerCreateInfo(debugCreateInfo);
                createInfo.pNext(debugCreateInfo.address());
                if (SYNC_VALIDATION) {
                    VkValidationFeaturesEXT features = VkValidationFeaturesEXT.calloc(stack).sType$Default()
                            .pEnabledValidationFeatures(stack.ints(EXTValidationFeatures.VK_VALIDATION_FEATURE_ENABLE_SYNCHRONIZATION_VALIDATION_EXT))
                            .pNext(debugCreateInfo.address());
                    createInfo.pNext(features.address());
                }
            }

            // We need to retrieve the pointer of the created instance
            PointerBuffer instancePtr = stack.mallocPointer(1);

            int result = vkCreateInstance(createInfo, null, instancePtr);
            checkResult(result, "Failed to create instance");

            try {
                instance = new VkInstance(instancePtr.get(0), createInfo);
                compatibilityInstanceMode = false;
            } catch (OutOfMemoryError error) {
                if (isInstanceCapabilityStackOverflow(error)) {
                    instance = createInstanceWithDeferredDeviceExtensionDiscovery(instancePtr.get(0), createInfo);
                    compatibilityInstanceMode = false;
                    Initializer.LOGGER.warn("Using deferred Vulkan instance capability discovery after LWJGL device-extension stack exhaustion");
                } else {
                    throw error;
                }
            }
        }
    }

    private static VkInstance createInstanceWithDeferredDeviceExtensionDiscovery(long handle, VkInstanceCreateInfo createInfo) {
        try {
            VKCapabilitiesInstance capabilities = createInstanceCapabilitiesWithoutDeviceExtensionEnumeration(handle, createInfo);

            VkInstance compatibilityInstance = (VkInstance) UNSAFE.allocateInstance(VkInstance.class);
            UNSAFE.putLong(compatibilityInstance, POINTER_ADDRESS_OFFSET, handle);
            UNSAFE.putObject(compatibilityInstance, INSTANCE_CAPABILITIES_OFFSET, capabilities);
            return compatibilityInstance;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(buildInstanceLayerErrorMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    private static VKCapabilitiesInstance createInstanceCapabilitiesWithoutDeviceExtensionEnumeration(long handle, VkInstanceCreateInfo createInfo) throws ReflectiveOperationException {
        Constructor<VKCapabilitiesInstance> constructor = (Constructor<VKCapabilitiesInstance>) VKCapabilitiesInstance.class
                .getDeclaredConstructor(FunctionProvider.class, int.class, Set.class, Set.class);
        constructor.setAccessible(true);

        return constructor.newInstance(
                createInstanceFunctionProvider(handle),
                getRequestedApiVersion(createInfo),
                getEnabledInstanceExtensions(createInfo),
                Set.of()
        );
    }

    static boolean isInstanceCapabilityStackOverflow(OutOfMemoryError error) {
        String message = error.getMessage();
        return message != null && message.toLowerCase(Locale.ROOT).contains("stack");
    }

    private static String buildInstanceLayerErrorMessage() {
        return "Failed to initialize Vulkan instance capabilities. " +
                "The mod will try its compatibility path while preserving the normal Vulkan capability contract. " +
                "If the compatibility path also fails, the injected graphics environment is incompatible with this Vulkan runtime.";
    }

    private static FunctionProvider createInstanceFunctionProvider(long handle) {
        return functionName -> nvkGetInstanceProcAddr(handle, org.lwjgl.system.MemoryUtil.memAddress(functionName));
    }

    private static int getRequestedApiVersion(VkInstanceCreateInfo createInfo) {
        VkApplicationInfo appInfo = createInfo.pApplicationInfo();
        return appInfo != null && appInfo.apiVersion() != 0 ? appInfo.apiVersion() : VK_API_VERSION_1_0;
    }

    private static Set<String> getEnabledInstanceExtensions(VkInstanceCreateInfo createInfo) {
        Set<String> extensions = new HashSet<>();
        int apiVersion = getRequestedApiVersion(createInfo);

        extensions.add("Vulkan10");
        if (VK_API_VERSION_MAJOR(apiVersion) > 1 || (VK_API_VERSION_MAJOR(apiVersion) == 1 && VK_API_VERSION_MINOR(apiVersion) >= 1)) {
            extensions.add("Vulkan11");
        }
        if (VK_API_VERSION_MAJOR(apiVersion) > 1 || (VK_API_VERSION_MAJOR(apiVersion) == 1 && VK_API_VERSION_MINOR(apiVersion) >= 2)) {
            extensions.add("Vulkan12");
        }
        if (VK_API_VERSION_MAJOR(apiVersion) > 1 || (VK_API_VERSION_MAJOR(apiVersion) == 1 && VK_API_VERSION_MINOR(apiVersion) >= 3)) {
            extensions.add("Vulkan13");
        }

        PointerBuffer enabledExtensions = createInfo.ppEnabledExtensionNames();
        if (enabledExtensions != null) {
            for (int i = enabledExtensions.position(); i < enabledExtensions.limit(); i++) {
                extensions.add(org.lwjgl.system.MemoryUtil.memUTF8(enabledExtensions.get(i)));
            }
        }

        return extensions;
    }

    private static sun.misc.Unsafe getUnsafe() {
        try {
            Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (sun.misc.Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static long fieldOffset(Class<?> owner, String fieldName) {
        try {
            return UNSAFE.objectFieldOffset(owner.getDeclaredField(fieldName));
        } catch (NoSuchFieldException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static long fieldOffset(String ownerClassName, String fieldName) {
        try {
            return fieldOffset(Class.forName(ownerClassName), fieldName);
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static boolean checkValidationLayerSupport() {

        try (MemoryStack stack = stackPush()) {

            IntBuffer layerCount = stack.ints(0);

            vkEnumerateInstanceLayerProperties(layerCount, null);

            VkLayerProperties.Buffer availableLayers = VkLayerProperties.malloc(layerCount.get(0), stack);

            vkEnumerateInstanceLayerProperties(layerCount, availableLayers);

            Set<String> availableLayerNames = availableLayers.stream()
                    .map(VkLayerProperties::layerNameString)
                    .collect(toSet());

            return availableLayerNames.containsAll(Vulkan.VALIDATION_LAYERS);
        }
    }

    static boolean checkDebugUtilsExtensionSupport() {
        try (MemoryStack stack = stackPush()) {
            IntBuffer extensionCount = stack.ints(0);
            int countResult = vkEnumerateInstanceExtensionProperties((java.nio.ByteBuffer) null, extensionCount, null);
            if (countResult != VK_SUCCESS) {
                return false;
            }

            VkExtensionProperties.Buffer availableExtensions =
                    VkExtensionProperties.malloc(extensionCount.get(0), stack);
            int enumerateResult = vkEnumerateInstanceExtensionProperties(
                    (java.nio.ByteBuffer) null, extensionCount, availableExtensions);
            if (enumerateResult != VK_SUCCESS) {
                return false;
            }

            for (VkExtensionProperties extension : availableExtensions) {
                if (VK_EXT_DEBUG_UTILS_EXTENSION_NAME.equals(extension.extensionNameString())) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void populateDebugMessengerCreateInfo(VkDebugUtilsMessengerCreateInfoEXT debugCreateInfo) {
        debugCreateInfo.sType(VK_STRUCTURE_TYPE_DEBUG_UTILS_MESSENGER_CREATE_INFO_EXT);
//        debugCreateInfo.messageSeverity(VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_INFO_BIT_EXT);
        debugCreateInfo.messageSeverity(VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT);
        debugCreateInfo.messageType(VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_PERFORMANCE_BIT_EXT);
//        debugCreateInfo.messageType(VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT);
        debugCreateInfo.pfnUserCallback(Vulkan::debugCallback);
    }

    private static void setupDebugMessenger() {

        if (!ENABLE_VALIDATION_LAYERS) {
            return;
        }

        try (MemoryStack stack = stackPush()) {

            VkDebugUtilsMessengerCreateInfoEXT createInfo = VkDebugUtilsMessengerCreateInfoEXT.calloc(stack);

            populateDebugMessengerCreateInfo(createInfo);

            LongBuffer pDebugMessenger = stack.longs(VK_NULL_HANDLE);

            checkResult(createDebugUtilsMessengerEXT(instance, createInfo, null, pDebugMessenger),
                    "Failed to set up debug messenger");

            debugMessenger = pDebugMessenger.get(0);
        }
    }

    public static void setDebugLabel(MemoryStack stack, int objectType, long handle, String label) {
        if (ENABLE_VALIDATION_LAYERS) {
            VkDebugUtilsObjectNameInfoEXT nameInfo = VkDebugUtilsObjectNameInfoEXT.calloc(stack);
            nameInfo.sType$Default();
            nameInfo.objectType(objectType);
            nameInfo.objectHandle(handle);
            nameInfo.pObjectName(stackUTF8(label));
            EXTDebugUtils.vkSetDebugUtilsObjectNameEXT(Vulkan.getVkDevice(), nameInfo);
        }
    }

    private static void createSurface(long handle) {
        window = handle;

        try (MemoryStack stack = stackPush()) {

            LongBuffer pSurface = stack.longs(VK_NULL_HANDLE);

            int result;
            if (Platform.get() == Platform.WINDOWS) {
                VkWin32SurfaceCreateInfoKHR createInfo = VkWin32SurfaceCreateInfoKHR.calloc(stack);
                createInfo.sType$Default();
                createInfo.hwnd(GLFWNativeWin32.glfwGetWin32Window(window));
                createInfo.hinstance(WindowsLibrary.HINSTANCE);
                result = vkCreateWin32SurfaceKHR(instance, createInfo, null, pSurface);
            } else {
                result = glfwCreateWindowSurfaceRaw(instance.address(), window, NULL, memAddress(pSurface));
            }

            checkResult(result, "Failed to create window surface");

            surface = pSurface.get(0);
        }
    }

    private static void createVma() {
        try (MemoryStack stack = stackPush()) {

            VmaVulkanFunctions vulkanFunctions = VmaVulkanFunctions.calloc(stack);
            vulkanFunctions.set(instance, DeviceManager.vkDevice);

            VmaAllocatorCreateInfo allocatorCreateInfo = VmaAllocatorCreateInfo.calloc(stack);
            allocatorCreateInfo.physicalDevice(DeviceManager.physicalDevice);
            allocatorCreateInfo.device(DeviceManager.vkDevice);
            allocatorCreateInfo.pVulkanFunctions(vulkanFunctions);
            allocatorCreateInfo.instance(instance);
            allocatorCreateInfo.vulkanApiVersion(VK_API_VERSION_1_2);
            DeviceCapabilitySnapshot capabilitySnapshot = DeviceRequirementRegistry.INSTANCE.snapshot();
            int allocatorFlags = VmaAllocatorConfiguration.flagsFor(capabilitySnapshot);
            allocatorCreateInfo.flags(allocatorFlags);
            Initializer.LOGGER.info("VMA allocator buffer-device-address flag enabled={} phase={} state={}",
                    allocatorFlags != 0, capabilitySnapshot.phase(),
                    capabilitySnapshot.state(net.vulkanmod.api.device.DeviceCapability.BUFFER_DEVICE_ADDRESS));

            PointerBuffer pAllocator = stack.pointers(VK_NULL_HANDLE);

            checkResult(vmaCreateAllocator(allocatorCreateInfo, pAllocator),
                    "Failed to create Allocator");

            allocator = pAllocator.get(0);
        }
    }

    private static void createCommandPool() {

        try (MemoryStack stack = stackPush()) {

            Queue.QueueFamilyIndices queueFamilyIndices = getQueueFamilies();

            VkCommandPoolCreateInfo poolInfo = VkCommandPoolCreateInfo.calloc(stack);
            poolInfo.sType(VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO);
            poolInfo.queueFamilyIndex(queueFamilyIndices.graphicsFamily);
            poolInfo.flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);

            LongBuffer pCommandPool = stack.mallocLong(1);

            checkResult(vkCreateCommandPool(DeviceManager.vkDevice, poolInfo, null, pCommandPool),
                    "Failed to create command pool");

            commandPool = pCommandPool.get(0);
        }
    }

    private static PointerBuffer getRequiredInstanceExtensions() {

        PointerBuffer glfwExtensions = glfwGetRequiredInstanceExtensionsRaw();

        if (checkDebugUtilsExtensionSupport()) {

            MemoryStack stack = stackGet();

            PointerBuffer extensions = stack.mallocPointer(glfwExtensions.capacity() + (SYNC_VALIDATION ? 2 : 1));

            extensions.put(glfwExtensions);
            extensions.put(stack.UTF8(VK_EXT_DEBUG_UTILS_EXTENSION_NAME));
            if (SYNC_VALIDATION) {
                extensions.put(stack.UTF8(EXTValidationFeatures.VK_EXT_VALIDATION_FEATURES_EXTENSION_NAME));
            }

            // Rewind the buffer before returning it to reset its position back to 0
            return extensions.rewind();
        }

        return glfwExtensions;
    }

    private static PointerBuffer glfwGetRequiredInstanceExtensionsRaw() {
        MemoryStack stack = stackGet();
        int pointer = stack.getPointer();

        IntBuffer count = stack.callocInt(1);
        long extensions = JNI.invokePP(memAddress(count), GLFW_GET_REQUIRED_INSTANCE_EXTENSIONS);
        PointerBuffer result = memPointerBufferSafe(extensions, count.get(0));

        stack.setPointer(pointer);
        return result;
    }

    private static int glfwCreateWindowSurfaceRaw(long vkInstance, long window, long allocator, long surface) {
        return JNI.invokePPPPI(vkInstance, window, allocator, surface, GLFW_CREATE_WINDOW_SURFACE);
    }

    private static long glfwFunctionAddress(String functionName) {
        long address = GLFW.getLibrary().getFunctionAddress(functionName);
        if (address == NULL) {
            throw new IllegalStateException("Unable to resolve GLFW Vulkan function: " + functionName);
        }
        return address;
    }

    public static void checkResult(int result, String errorMessage) {
        if (result != VK_SUCCESS) {
            if (result == net.vulkanmod.vulkan.util.VkResult.VK_ERROR_NATIVE_WINDOW_IN_USE_KHR) {
                String detail = "The native window is already in use by another graphics API or injected overlay/capture hook. " +
                        "The normal Vulkan path cannot claim a window already owned by another graphics API or hook.";
                throw new RuntimeException(String.format("%s: %s. %s", errorMessage, VkResult.decode(result), detail));
            }
            throw new RuntimeException(String.format("%s: %s", errorMessage, VkResult.decode(result)));
        }
    }

    public static void setVsync(boolean b) {
        SwapChain swapChain = Renderer.getInstance().getSwapChain();
        if (swapChain.isVsync() != b) {
            Renderer.scheduleSwapChainUpdate();
            swapChain.setVsync(b);
        }
    }

    public static int getDefaultDepthFormat() {
        return DEFAULT_DEPTH_FORMAT;
    }

    public static long getSurface() {
        return surface;
    }

    public static long getCommandPool() {
        return commandPool;
    }

    public static StagingBuffer getStagingBuffer() {
        return stagingBuffers[Renderer.getCurrentFrame()];
    }

    public static Device getDevice() {
        return DeviceManager.device;
    }
}
