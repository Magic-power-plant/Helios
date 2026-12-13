package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.backend.BackendSelection;
import net.vulkanmod.Initializer;
import net.vulkanmod.integration.GlProviderActivationMode;
import net.vulkanmod.vulkan.VRenderSystem;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/** Process/render-runtime ownership for the semantic provider. */
public final class GlCompatRuntime {
    public static final String PROVIDER_PROPERTY = "vulkanmod.glCompatProvider";
    public static final String PROBE_PROPERTY = "vulkanmod.devGlProviderProbe";
    public static final GlProviderActivationMode DEFAULT_ACTIVATION_MODE = GlProviderActivationMode.AUTO;

    private static volatile SemanticGlFunctionProvider provider;
    private static volatile GLCapabilities capabilities;
    private static java.util.function.Supplier<String> diagnostics = () -> "";
    private static int installCount;
    private static long generation;
    private static GlProviderActivationMode activationMode = DEFAULT_ACTIVATION_MODE;

    private GlCompatRuntime() {
    }

    public static void setDiagnostics(java.util.function.Supplier<String> source) {
        diagnostics = source;
    }

    public static void prepareCapabilities() {
        // The Java path also needs device limits when native callbacks have been explicitly disabled.
        if (!GlCompatCapabilities.frozen()) {
            var catalog = new GlFunctionRegistry(new GlProviderDiagnostics());
            try {
                freezeCapabilities(catalog.freeze());
            } finally {
                catalog.shutdown();
            }
        }
    }

    public static void retainNativeProvider() {
        activationMode = GlProviderActivationMode.OFF;
    }

    public static void installAccordingToPolicy() {
        if (!BackendSelection.isVulkan() || isInstalled()) return;
        prepareCapabilities();
        String configured = System.getProperty(PROVIDER_PROPERTY);
        boolean developmentProbe = Boolean.getBoolean(PROBE_PROPERTY);
        try {
            activationMode = GlProviderActivationMode.parse(configured, DEFAULT_ACTIVATION_MODE);
            // Preserve Phase 4's development probe ergonomics when no explicit
            // mode was supplied. An explicit off/false always wins.
            if (configured == null && developmentProbe) {
                activationMode = GlProviderActivationMode.ON;
            }
        } catch (IllegalArgumentException invalidMode) {
            Initializer.LOGGER.error("Invalid {} value; semantic GL provider remains disabled: {}",
                    PROVIDER_PROPERTY, configured, invalidMode.getMessage());
            activationMode = GlProviderActivationMode.OFF;
            return;
        }

        if (activationMode == GlProviderActivationMode.OFF) {
            Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_ACTIVATION mode=OFF installed=false reason=explicit-off");
            return;
        }

        try {
            install();
        } catch (Throwable failure) {
            Initializer.LOGGER.error("VulkanMod semantic GL provider activation failed; disabling provider", failure);
            shutdown();
            return;
        }
        if (developmentProbe) {
            GlProviderRuntimeProbe.run();
        }
    }

    public static void install() {
        if (!BackendSelection.isVulkan()) return;
        if (provider != null) return;
        if (!RenderSystem.isOnRenderThread()) {
            throw new IllegalStateException("Semantic GL provider installation requires the render thread");
        }
        if (GlCapabilityPolicy.nativeOpenGlAvailable()) {
            throw new IllegalStateException("Native OpenGL availability policy was unexpectedly enabled");
        }
        long window = VRenderSystem.windowHandle();
        if (window == 0L || GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_CLIENT_API) != GLFW.GLFW_NO_API) {
            throw new IllegalStateException("Semantic GL provider requires a GLFW_NO_API window");
        }
        if (GLFW.glfwGetCurrentContext() != 0L) {
            throw new IllegalStateException("Semantic GL provider cannot install with a current OpenGL context");
        }

        GlCapabilityPolicy.markProviderAvailable();
        if (GL.getFunctionProvider() != null) {
            GL.setCapabilities(null);
            GL.destroy();
        }

        SemanticGlFunctionProvider candidate = new SemanticGlFunctionProvider();
        try {
            var functions = candidate.registry().freeze();
            if (!GlCompatCapabilities.frozen()) freezeCapabilities(functions);
            if (!GlCompatCapabilities.current().functions().equals(functions)) {
                throw new IllegalStateException("GL registry differs from the device snapshot");
            }
            GL.create(candidate);
            // Resolve the core table first. Seed only our verified legacy slots, independently of
            // LWJGL's all-or-nothing check for a complete compatibility profile.
            var table = GL.createCapabilities(true, count -> addressBuffer(candidate, count));
            verifyCapabilities(candidate, table);
            capabilities = table;
            provider = candidate;
            installCount++;
            generation++;
            GlCapabilityPolicy.markProviderInstalled();
            Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_INSTALLED generation={} advertised={} version={}",
                    generation, provider.registry().advertisedCount(), GlProviderRuntimeProbe.versionString(capabilities));
            lifecycleCheckpoint("post-install");
        } catch (Throwable throwable) {
            GL.setCapabilities(null);
            GL.destroy();
            candidate.free();
            capabilities = null;
            provider = null;
            GlCapabilityPolicy.markProviderUnavailable();
            throw new IllegalStateException("Semantic GL provider installation failed", throwable);
        }
    }

    private static void freezeCapabilities(java.util.Set<String> functions) {
        var state = VRenderSystem.getCompatState();
        var device = net.vulkanmod.vulkan.device.DeviceManager.deviceProperties.limits();
        int sampled = (int) Math.min(state.samplers().unitCount(), Math.min(
                Integer.toUnsignedLong(device.maxPerStageDescriptorSampledImages()),
                Integer.toUnsignedLong(device.maxPerStageDescriptorSamplers())));
        var limits = java.util.Map.of(
                0x0D33, device.maxImageDimension2D(), 0x8073, device.maxImageDimension3D(),
                0x851C, device.maxImageDimensionCube(), 0x88FF, device.maxImageArrayLayers(),
                0x8872, sampled, 0x8B4C, sampled, 0x8B4D, state.samplers().unitCount(),
                0x8824, state.maxDrawBuffers(),
                0x88FC, Math.min(1, net.vulkanmod.vulkan.device.DeviceManager.dualSourceDrawBuffers));
        GlCompatCapabilities.freeze(functions, limits, GlCoreRequirements.FUNCTIONS);
        var snapshot = GlCompatCapabilities.current();
        Initializer.LOGGER.info("VULKANMOD_GL_CAPABILITIES version={} limits={} excluded={}",
                snapshot.version(), snapshot.limits(), snapshot.exclusions());
    }

    /**
     * LWJGL skips entire version blocks above GL_VERSION. Seed their supported core slots before
     * construction so raw GLxxC calls, public address fields and the provider agree. Read the slot
     * from the actual constructor's PointerBuffer.get(index) rather than assuming reflection order.
     */
    private static org.lwjgl.PointerBuffer addressBuffer(SemanticGlFunctionProvider candidate, int count) {
        var addresses = org.lwjgl.BufferUtils.createPointerBuffer(count);
        var type = new org.objectweb.asm.tree.ClassNode();
        try (var stream = GLCapabilities.class.getResourceAsStream("GLCapabilities.class")) {
            if (stream == null) throw new IllegalStateException("Missing LWJGL capabilities bytecode");
            new org.objectweb.asm.ClassReader(stream).accept(type,
                    org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Cannot read LWJGL capability slots", failure);
        }
        var additional = new java.util.HashSet<String>();
        GlCoreRequirements.FUNCTIONS.forEach((version, names) -> {
            if (!GlCompatCapabilities.isSupported("OpenGL" + version)) additional.addAll(names);
        });
        additional.addAll(legacyFunctions());
        additional.retainAll(GlCompatCapabilities.current().functions());
        for (var method : type.methods) {
            if (!method.name.equals("<init>")) continue;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof org.objectweb.asm.tree.FieldInsnNode field)
                        || field.getOpcode() != org.objectweb.asm.Opcodes.PUTFIELD || !additional.contains(field.name)) continue;
                if (!(field.getPrevious() instanceof org.objectweb.asm.tree.MethodInsnNode get)
                        || !get.owner.equals("org/lwjgl/PointerBuffer") || !get.name.equals("get") || !get.desc.equals("(I)J")
                        ) {
                    throw new IllegalStateException("Unknown LWJGL slot for " + field.name);
                }
                int slot = get.getPrevious() instanceof org.objectweb.asm.tree.IntInsnNode constant
                        ? constant.operand : get.getPrevious().getOpcode() - org.objectweb.asm.Opcodes.ICONST_0;
                if (slot < 0 || slot >= count) throw new IllegalStateException("Invalid GL slot for " + field.name);
                addresses.put(slot, candidate.getFunctionAddress(field.name));
                additional.remove(field.name);
            }
        }
        if (!additional.isEmpty()) throw new IllegalStateException("Missing LWJGL slots " + additional);
        return addresses;
    }

    private static java.util.Set<String> legacyFunctions() {
        var legacy = new java.util.HashSet<String>();
        for (var method : org.lwjgl.opengl.GL11.class.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isNative(method.getModifiers())) {
                legacy.add(method.getName().replaceFirst("^ngl", "gl"));
            }
        }
        GlCoreRequirements.FUNCTIONS.values().forEach(legacy::removeAll);
        legacy.retainAll(GlCompatCapabilities.current().functions());
        return legacy;
    }

    private static void verifyCapabilities(SemanticGlFunctionProvider candidate, GLCapabilities table)
            throws IllegalAccessException {
        var functions = GlCompatCapabilities.current().functions();
        var core = legacyFunctions();
        GlCoreRequirements.FUNCTIONS.values().forEach(core::addAll);
        var mismatches = new java.util.ArrayList<String>();
        for (var field : GLCapabilities.class.getFields()) {
            String name = field.getName();
            if (field.getType() == long.class && core.contains(name)
                    && field.getLong(table) != (functions.contains(name) ? candidate.getFunctionAddress(name) : 0L)) {
                mismatches.add(name);
            }
            if (field.getType() == boolean.class && (name.startsWith("OpenGL") || name.startsWith("GL_"))
                    && field.getBoolean(table) != GlCompatCapabilities.isSupported(name)) {
                throw new IllegalStateException("LWJGL capability mismatch: " + field.getName());
            }
        }
        if (!mismatches.isEmpty()) throw new IllegalStateException("LWJGL address mismatch: " + mismatches);
    }

    public static void shutdown() {
        if (RenderSystem.isOnRenderThread()) GlProgramRuntime.shutdown();
        if (provider == null) return;
        if (!RenderSystem.isOnRenderThread()) {
            Initializer.LOGGER.warn("Semantic GL provider shutdown requested off render thread; deferring cleanup");
            return;
        }
        SemanticGlFunctionProvider closingProvider = provider;
        lifecycleCheckpoint("pre-shutdown");
        GL.setCapabilities(null);
        GL.destroy();
        provider = null;
        capabilities = null;
        GlCapabilityPolicy.markProviderUninstalled();
        Initializer.LOGGER.info("VULKANMOD_GL_PROVIDER_SHUTDOWN liveTrampolines={} livePinnedStrings={} callbackFaults={}",
                closingProvider.registry().liveTrampolineCount(), closingProvider.pinnedStringCount(),
                closingProvider.diagnostics().callbackFaults());
    }

    /** Development lifecycle evidence without coupling the harness to provider internals. */
    public static void lifecycleCheckpoint(String stage) {
        if (provider == null && activationMode == GlProviderActivationMode.OFF) {
            return;
        }
        Initializer.LOGGER.info(
                "VULKANMOD_GL_PROVIDER_CHECKPOINT stage={} installed={} installCount={} generation={} nativeOpenGlAvailable={} capabilitiesPresent={} advertised={} providerMode={} {}",
                stage, isInstalled(), installCount, generation, GlCapabilityPolicy.nativeOpenGlAvailable(),
                capabilities != null, provider == null ? 0 : provider.registry().advertisedCount(), activationMode,
                diagnostics.get());
    }

    public static java.util.Set<String> missingFunctions(java.util.Set<String> names, GLCapabilities table) {
        var missing = new java.util.TreeSet<String>();
        if (!isInstalled() || !GlCompatCapabilities.frozen() || table == null) return names;
        var available = GlCompatCapabilities.current().functions();
        for (String name : names) {
            try {
                long address = GLCapabilities.class.getField(name).getLong(table);
                if (!available.contains(name) || address == 0 || address != provider.getFunctionAddress(name))
                    missing.add(name);
            } catch (ReflectiveOperationException | IllegalArgumentException failure) {
                missing.add(name);
            }
        }
        return java.util.Set.copyOf(missing);
    }

    public static boolean isInstalled() {
        return provider != null && capabilities != null && GlCapabilityPolicy.semanticGlProviderInstalled();
    }

    public static SemanticGlFunctionProvider provider() {
        return provider;
    }

    public static GLCapabilities capabilities() {
        return capabilities;
    }

    public static int installCount() {
        return installCount;
    }

    public static long generation() {
        return generation;
    }

    public static GlProviderActivationMode activationMode() {
        return activationMode;
    }
}
