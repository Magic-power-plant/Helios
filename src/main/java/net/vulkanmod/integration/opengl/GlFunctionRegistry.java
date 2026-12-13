package net.vulkanmod.integration.opengl;

import net.vulkanmod.Initializer;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.gl.VkGlTexture;
import net.vulkanmod.gl.VkGlFramebuffer;
import net.vulkanmod.gl.VkGlRenderbuffer;
import net.vulkanmod.gl.VkGlVertexArray;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit whitelist and lazy address cache for the semantic provider. */
public final class GlFunctionRegistry {
    private final Map<String, GlFunctionContract> contracts = new LinkedHashMap<>();
    private final Map<String, Long> addresses = new LinkedHashMap<>();
    private final GlProviderDiagnostics diagnostics;
    private final GlNativeTrampolineManager trampolines;
    private final GlProviderStrings strings;
    private boolean shutdown;
    private boolean frozen;

    public GlFunctionRegistry(GlProviderDiagnostics diagnostics) {
        this(diagnostics, GlProviderStrings.EMPTY);
    }

    public GlFunctionRegistry(GlProviderDiagnostics diagnostics, GlProviderStrings strings) {
        this.diagnostics = diagnostics;
        this.strings = strings;
        this.trampolines = new GlNativeTrampolineManager(diagnostics);
        registerDefaults();
    }

    synchronized java.util.Set<String> freeze() {
        frozen = true;
        return contracts.values().stream().filter(GlFunctionContract::advertised)
                .map(GlFunctionContract::name).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public synchronized void register(GlFunctionContract contract) {
        if (frozen || shutdown) throw new IllegalStateException("GL registry is closed for registration");
        if (contracts.putIfAbsent(contract.name(), contract) != null) {
            throw new IllegalArgumentException("Duplicate GL contract: " + contract.name());
        }
        addresses.remove(contract.name());
    }

    public long getFunctionAddress(CharSequence functionName) {
        return resolve(functionName == null ? "" : functionName.toString());
    }

    public long getFunctionAddress(ByteBuffer functionName) {
        if (functionName == null) return 0L;
        ByteBuffer copy = functionName.duplicate();
        StringBuilder name = new StringBuilder(copy.remaining());
        while (copy.hasRemaining()) {
            byte value = copy.get();
            if (value == 0) break;
            name.append((char) (value & 0xFF));
        }
        return resolve(name.toString());
    }

    public GlFunctionContract contract(String name) {
        return contracts.get(name);
    }

    public Map<String, GlFunctionContract> contracts() {
        return Collections.unmodifiableMap(contracts);
    }

    public long advertisedCount() {
        return contracts.values().stream().filter(GlFunctionContract::advertised).count();
    }

    public int liveTrampolineCount() {
        return trampolines.liveCount();
    }

    public synchronized void shutdown() {
        if (shutdown) return;
        shutdown = true;
        trampolines.free();
        addresses.clear();
    }

    private synchronized long resolve(String name) {
        diagnostics.addressRequest();
        if (shutdown) return 0L;
        Long cached = addresses.get(name);
        if (cached != null) return cached;

        GlFunctionContract contract = contracts.get(name);
        if (contract == null || !contract.advertised()) {
            if (diagnostics.missingRequest(name)) {
                Initializer.LOGGER.debug("VulkanMod semantic GL provider did not advertise {}", name);
            }
            addresses.put(name, 0L);
            return 0L;
        }

        long address = trampolines.resolve(contract);
        diagnostics.advertisedHit();
        addresses.put(name, address);
        return address;
    }

    private void registerDefaults() {
        GlEntryContracts.register(this, strings);
        GlNativeSignature voidInt = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32);
        GlNativeSignature voidTwoInt = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature voidThreeInt = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature voidFourInt = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature voidFiveInt = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature voidFourFloat = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT,
                GlNativeKind.FLOAT, GlNativeKind.FLOAT);
        GlNativeSignature voidTwoFloat = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT);
        GlNativeSignature voidDouble = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE);
        GlNativeSignature voidIntPointer = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER);
        GlNativeSignature voidTwoIntPointer = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.POINTER);
        GlNativeSignature voidThreeIntPointer = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER);
        GlNativeSignature pointerInt = GlNativeSignature.of(GlNativeKind.POINTER, GlNativeKind.SINT32);
        GlNativeSignature pointerTwoInt = GlNativeSignature.of(GlNativeKind.POINTER, GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature intInt = GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32);
        GlNativeSignature booleanInt = GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32);

        add("glGetBooleanv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetBooleanv(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetFloatv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetFloatv(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetDoublev", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetDoublev(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetPointerv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.nglGetPointerv(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetBooleani_v", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetBooleani_v(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetIntegeri_v", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetIntegeri_v(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetInteger64v", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetInteger64v(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetInteger64i_v", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatQueries.glGetInteger64i_v(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));

        add("glEnable", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.enable(GlNativeCall.intArg(args, 0)));
        add("glIsEnabled", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlCompatFunctions.isEnabled(GlNativeCall.intArg(args, 0))));
        add("glScissor", voidFourInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.scissor(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glDepthMask", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.UINT8), GlContractStatus.VULKAN_TRANSLATED,
                GlThreadPolicy.RENDER_THREAD_ONLY, (context, args, ret) -> GlCompatFunctions.depthMask(GlNativeCall.booleanArg(args, 0)));
        add("glDepthFunc", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.depthFunc(GlNativeCall.intArg(args, 0)));
        add("glColorMask", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.UINT8, GlNativeKind.UINT8,
                        GlNativeKind.UINT8, GlNativeKind.UINT8), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.colorMask(GlNativeCall.booleanArg(args, 0), GlNativeCall.booleanArg(args, 1),
                        GlNativeCall.booleanArg(args, 2), GlNativeCall.booleanArg(args, 3)));
        add("glCullFace", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.cullFace(GlNativeCall.intArg(args, 0)));
        add("glFrontFace", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.frontFace(GlNativeCall.intArg(args, 0)));
        add("glPolygonOffset", voidTwoFloat, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.polygonOffset(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glClearDepth", voidDouble, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.clearDepth(GlNativeCall.doubleArg(args, 0)));
        add("glClearStencil", voidInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.clearStencil(GlNativeCall.intArg(args, 0)));
        add("glBlendFunc", voidTwoInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.blendFunc(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glBlendFuncSeparate", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.blendFuncSeparate(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glBlendEquation", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.blendEquation(GlNativeCall.intArg(args, 0)));
        add("glBlendEquationSeparate", voidTwoInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.blendEquationSeparate(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glStencilFunc", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.SINT32), GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.stencilFunc(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glStencilMask", voidInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.stencilMask(GlNativeCall.intArg(args, 0)));
        add("glStencilOp", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.SINT32), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.stencilOp(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));

        add("glBlendColor", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.blendColor(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)));
        add("glDepthRange", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.depthRange(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1)));
        add("glPolygonMode", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.polygonMode(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glPointSize", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.pointSize(GlNativeCall.floatArg(args, 0)));
        add("glSampleCoverage", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.UINT8), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.sampleCoverage(GlNativeCall.floatArg(args, 0), GlNativeCall.booleanArg(args, 1)));
        add("glSampleMaski", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.sampleMaski(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glProvokingVertex", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.provokingVertex(GlNativeCall.intArg(args, 0)));
        add("glPrimitiveRestartIndex", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.primitiveRestartIndex(GlNativeCall.intArg(args, 0)));
        add("glClampColor", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.clampColor(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));

        add("glDeleteTextures", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.deleteTextures(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsTexture", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, VkGlTexture.isTexture(GlNativeCall.intArg(args, 0))));
        add("glPixelStorei", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.pixelStore(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glPixelStoref", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.pixelStore(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glGenerateMipmap", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.generateTextureMipmap(GlNativeCall.intArg(args, 0)));
        add("glTexImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.texImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), 1, 1, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.pointerArg(args, 7), 1));
        add("glTexSubImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.texSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), 0, 0, GlNativeCall.intArg(args, 3), 1, 1, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.pointerArg(args, 6), 1));
        add("glCopyTexImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.copyTexImage1D(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6)));
        add("glCopyTexSubImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.copyTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), 0, 0, GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), 1, 1));
        add("glCompressedTexImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), 1, 1, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.pointerArg(args, 6), 1));
        add("glCompressedTexSubImage1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), 0, 0, GlNativeCall.intArg(args, 3), 1, 1, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.pointerArg(args, 6), 1));
        add("glFramebufferTexture1D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlFramebuffer.framebufferTexture1D(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glTexSubImage2D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.texSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), 0, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), 1, GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.pointerArg(args, 8), false));
        add("glCopyTexSubImage2D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.copyTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), 0, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), false));
        add("glCompressedTexImage2D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), 1, GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.pointerArg(args, 7), false));
        add("glCompressedTexSubImage2D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), 0, GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), 1, GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.pointerArg(args, 8), false));
        add("glTexImage3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.texImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.intArg(args, 8), GlNativeCall.pointerArg(args, 9), true));
        add("glTexSubImage3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.texSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.intArg(args, 8), GlNativeCall.intArg(args, 9), GlNativeCall.pointerArg(args, 10), true));
        add("glCopyTexSubImage3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.copyTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.intArg(args, 8), true));
        add("glCompressedTexImage3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.pointerArg(args, 8), true));
        add("glCompressedTexSubImage3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.compressedTexSubImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.intArg(args, 8), GlNativeCall.intArg(args, 9), GlNativeCall.pointerArg(args, 10), true));
        add("glCopyTexImage2D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.copyTexImage2D(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7)));
        add("glGetTexImage", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.getTextureImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.pointerArg(args, 4)));
        add("glGetCompressedTexImage", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.getCompressedTexImage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glTexParameterf", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlTexture.textureParameter(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glTexParameteriv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.parameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 0));
        add("glGetTexParameteriv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getParameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 0));
        add("glTexParameterIiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.parameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 1));
        add("glGetTexParameterIiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getParameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 1));
        add("glTexParameterIuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.parameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 2));
        add("glGetTexParameterIuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getParameterInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 2));
        add("glTexParameterfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.parameterFloats(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetTexParameterfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getParameterFloats(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetTexLevelParameteriv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getLevelInts(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetTexLevelParameterfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlTextureFunctions.getLevelFloats(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3)));

        add("glGenSamplers", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.gen(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glDeleteSamplers", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.delete(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsSampler", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret,
                        net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers().isSampler(GlNativeCall.intArg(args, 0))));
        add("glBindSampler", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers().bind(
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glSamplerParameteri", voidThreeInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers().parameteri(
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glSamplerParameterf", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers().parameterf(
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glSamplerParameteriv", voidTwoIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.setInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 0));
        add("glSamplerParameterIiv", voidTwoIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.setInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 1));
        add("glSamplerParameterIuiv", voidTwoIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.setInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 2));
        add("glSamplerParameterfv", voidTwoIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.setFloats(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetSamplerParameteriv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.getInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 0));
        add("glGetSamplerParameterIiv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.getInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 1));
        add("glGetSamplerParameterIuiv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.getInts(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), 2));
        add("glGetSamplerParameterfv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSamplerFunctions.getFloats(net.vulkanmod.vulkan.VRenderSystem.getCompatState().samplers(),
                        GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));

        add("glDeleteBuffers", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCompatFunctions.deleteBuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));

        // Pointer-sized offsets/sizes follow the native GL ABI, not fixed-width GLuint64.
        GlNativeSignature transfer = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER);
        add("glBufferSubData", transfer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glBufferSubData(GlNativeCall.intArg(args, 0),
                        GlNativeCall.pointerSizedArg(args, 1), GlNativeCall.pointerSizedArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetBufferSubData", transfer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glGetBufferSubData(GlNativeCall.intArg(args, 0),
                        GlNativeCall.pointerSizedArg(args, 1), GlNativeCall.pointerSizedArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glIsBuffer", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, net.vulkanmod.gl.VkGlBuffer.glIsBuffer(GlNativeCall.intArg(args, 0))));
        add("glMapBuffer", GlNativeSignature.of(GlNativeKind.POINTER, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnPointer(ret, org.lwjgl.system.MemoryUtil.memAddressSafe(
                        net.vulkanmod.gl.VkGlBuffer.glMapBuffer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)))));
        add("glMapBufferRange", GlNativeSignature.of(GlNativeKind.POINTER, GlNativeKind.SINT32,
                        GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnPointer(ret, org.lwjgl.system.MemoryUtil.memAddressSafe(
                        net.vulkanmod.gl.VkGlBuffer.glMapBufferRange(GlNativeCall.intArg(args, 0),
                                GlNativeCall.pointerSizedArg(args, 1), GlNativeCall.pointerSizedArg(args, 2), GlNativeCall.intArg(args, 3)))));
        add("glFlushMappedBufferRange", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                        GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glFlushMappedBufferRange(GlNativeCall.intArg(args, 0),
                        GlNativeCall.pointerSizedArg(args, 1), GlNativeCall.pointerSizedArg(args, 2)));
        add("glUnmapBuffer", booleanInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, net.vulkanmod.gl.VkGlBuffer.glUnmapBuffer(GlNativeCall.intArg(args, 0))));
        add("glCopyBufferSubData", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glCopyBufferSubData(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerSizedArg(args, 2),
                        GlNativeCall.pointerSizedArg(args, 3), GlNativeCall.pointerSizedArg(args, 4)));
        add("glGetBufferParameteriv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glGetBufferParameteriv(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetBufferParameteri64v", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glGetBufferParameteri64v(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetBufferPointerv", voidTwoIntPointer, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glGetBufferPointerv(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glBindBufferBase", voidThreeInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glBindBufferBase(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glBindBufferRange", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.SINT32, GlNativeKind.POINTER_SIZED, GlNativeKind.POINTER_SIZED),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlBuffer.glBindBufferRange(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2),
                        GlNativeCall.pointerSizedArg(args, 3), GlNativeCall.pointerSizedArg(args, 4)));

        add("glDeleteFramebuffers", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.deleteFramebuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsFramebuffer", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, VkGlFramebuffer.isFramebuffer(GlNativeCall.intArg(args, 0))));
        add("glGenRenderbuffers", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.genRenderbuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glDeleteRenderbuffers", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.deleteRenderbuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsRenderbuffer", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, VkGlRenderbuffer.isRenderbuffer(GlNativeCall.intArg(args, 0))));
        add("glFramebufferTexture3D", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.framebufferTexture3D(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5)));
        add("glFramebufferTextureLayer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.framebufferTextureLayer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glFramebufferTexture", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.framebufferTexture(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glFramebufferRenderbuffer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.framebufferRenderbuffer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glBlitFramebuffer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.glBlitFramebuffer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5), GlNativeCall.intArg(args, 6), GlNativeCall.intArg(args, 7), GlNativeCall.intArg(args, 8), GlNativeCall.intArg(args, 9)));
        add("glBindRenderbuffer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.bindRenderbuffer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glRenderbufferStorage", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.renderbufferStorage(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glRenderbufferStorageMultisample", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.renderbufferStorageMultisample(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glClearBufferiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.clearBufferiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glClearBufferuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.clearBufferuiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glClearBufferfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.clearBufferfv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glClearBufferfi", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.clearBufferfi(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glDrawBuffers", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.drawBuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glDrawBuffer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.drawBuffer(GlNativeCall.intArg(args, 0)));
        add("glReadBuffer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.readBuffer(GlNativeCall.intArg(args, 0)));
        add("glColorMaski", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.UINT8, GlNativeKind.UINT8, GlNativeKind.UINT8), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.colorMaskIndexed(GlNativeCall.intArg(args, 0), GlNativeCall.booleanArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.booleanArg(args, 3), GlNativeCall.booleanArg(args, 4)));
        add("glEnablei", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.enableCapabilityIndexed(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glDisablei", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.disableCapabilityIndexed(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glIsEnabledi", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, VRenderSystem.getCompatState().isEnabledIndexed(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1))));
        add("glGetFramebufferAttachmentParameteriv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlFramebuffer.getFramebufferAttachmentParameteriv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetRenderbufferParameteriv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlRenderbuffer.getRenderbufferParameteriv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glBindFragDataLocation", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlFramebufferFunctions.bindFragDataLocation(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetFragDataLocation", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlFramebufferFunctions.getFragDataLocation(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1))));
        add("glBindFragDataLocationIndexed", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlFramebufferFunctions.bindFragDataLocationIndexed(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetFragDataIndex", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlFramebufferFunctions.getFragDataIndex(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1))));

        // Current generic attributes share the context store with Java adapters.
        add("glVertexAttrib1f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glVertexAttrib1s", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT16), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.shortArg(args, 1)));
        add("glVertexAttrib1d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.DOUBLE), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.doubleArg(args, 1)));
        add("glVertexAttrib2f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glVertexAttrib2s", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT16, GlNativeKind.SINT16), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.shortArg(args, 1), GlNativeCall.shortArg(args, 2)));
        add("glVertexAttrib2d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2)));
        add("glVertexAttrib3f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)));
        add("glVertexAttrib3s", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT16, GlNativeKind.SINT16, GlNativeKind.SINT16), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.shortArg(args, 1), GlNativeCall.shortArg(args, 2), GlNativeCall.shortArg(args, 3)));
        add("glVertexAttrib3d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2), GlNativeCall.doubleArg(args, 3)));
        add("glVertexAttrib4f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3), GlNativeCall.floatArg(args, 4)));
        add("glVertexAttrib4s", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT16, GlNativeKind.SINT16, GlNativeKind.SINT16, GlNativeKind.SINT16), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.shortArg(args, 1), GlNativeCall.shortArg(args, 2), GlNativeCall.shortArg(args, 3), GlNativeCall.shortArg(args, 4)));
        add("glVertexAttrib4d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().set(GlNativeCall.intArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2), GlNativeCall.doubleArg(args, 3), GlNativeCall.doubleArg(args, 4)));
        add("glVertexAttrib4Nub", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.UINT8, GlNativeKind.UINT8, GlNativeKind.UINT8), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlVertexAttributeFunctions.normalizedBytes(GlNativeCall.intArg(args, 0), GlNativeCall.unsignedByteArg(args, 1), GlNativeCall.unsignedByteArg(args, 2), GlNativeCall.unsignedByteArg(args, 3), GlNativeCall.unsignedByteArg(args, 4)));
        add("glVertexAttrib1fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 1, 0x1406, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib1sv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 1, 0x1402, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib1dv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 1, 0x140a, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib2fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 2, 0x1406, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib2sv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 2, 0x1402, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib2dv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 2, 0x140a, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib3fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 3, 0x1406, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib3sv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 3, 0x1402, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib3dv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 3, 0x140a, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1406, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4sv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1402, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4dv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x140a, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1404, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4bv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1400, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4ubv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1401, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4usv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1403, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1405, false, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Nbv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1400, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Nsv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1402, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Niv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1404, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Nubv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1401, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Nusv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1403, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttrib4Nuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1405, true, false, GlNativeCall.pointerArg(args, 1)));
        add("glGetVertexAttribiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.query(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), 2, GlNativeCall.pointerArg(args, 2)));
        add("glGetVertexAttribfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.query(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), 0, GlNativeCall.pointerArg(args, 2)));
        add("glGetVertexAttribdv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.query(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), 1, GlNativeCall.pointerArg(args, 2)));
        add("glGetVertexAttribPointerv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.queryPointer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glVertexAttribI1i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), false, GlNativeCall.intArg(args, 1)));
        add("glVertexAttribI2i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), false, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glVertexAttribI3i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), false, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribI4i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), false, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glVertexAttribI1ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), true, GlNativeCall.intArg(args, 1)));
        add("glVertexAttribI2ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), true, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glVertexAttribI3ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), true, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribI4ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setInteger(GlNativeCall.intArg(args, 0), true, GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glVertexAttribI1iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 1, 0x1404, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI2iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 2, 0x1404, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI3iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 3, 0x1404, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1404, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI1uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 1, 0x1405, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI2uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 2, 0x1405, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI3uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 3, 0x1405, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1405, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4bv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1400, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4sv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1402, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4ubv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1401, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glVertexAttribI4usv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setVector(GlNativeCall.intArg(args, 0), 4, 0x1403, false, true, GlNativeCall.pointerArg(args, 1)));
        add("glGetVertexAttribIiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.query(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), 3, GlNativeCall.pointerArg(args, 2)));
        add("glGetVertexAttribIuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VkGlVertexArray.query(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), 4, GlNativeCall.pointerArg(args, 2)));
        add("glVertexAttribP1ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPacked(GlNativeCall.intArg(args, 0), 1, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribP2ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPacked(GlNativeCall.intArg(args, 0), 2, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribP3ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPacked(GlNativeCall.intArg(args, 0), 3, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribP4ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPacked(GlNativeCall.intArg(args, 0), 4, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glVertexAttribP1uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(GlNativeCall.intArg(args, 0), 1, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glVertexAttribP2uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(GlNativeCall.intArg(args, 0), 2, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glVertexAttribP3uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(GlNativeCall.intArg(args, 0), 3, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glVertexAttribP4uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.getCompatState().vertexAttributes().setPackedPointer(GlNativeCall.intArg(args, 0), 4, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));

        add("glDeleteVertexArrays", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlVertexArray.delete(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsVertexArray", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, net.vulkanmod.gl.VkGlVertexArray.is(GlNativeCall.intArg(args, 0))));
        add("glVertexAttribIPointer", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlVertexArray.pointer(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), false,
                        true, GlNativeCall.intArg(args, 3), GlNativeCall.pointerArg(args, 4)));
        add("glDisableVertexAttribArray", voidInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlVertexArray.enable(GlNativeCall.intArg(args, 0), false));
        add("glVertexAttribDivisor", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> net.vulkanmod.gl.VkGlVertexArray.divisor(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glDrawArrays", voidThreeInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.drawNative(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), false, 0, 0L, 1, 0));
        add("glDrawArraysInstanced", voidFourInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.drawNative(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), false, 0, 0L, GlNativeCall.intArg(args, 3), 0));
        GlNativeSignature indexedDrawExtra = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.SINT32);
        add("glDrawElementsInstanced", indexedDrawExtra, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.drawNative(GlNativeCall.intArg(args, 0), 0,
                        GlNativeCall.intArg(args, 1), true, GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3),
                        GlNativeCall.intArg(args, 4), 0));
        add("glDrawElementsBaseVertex", indexedDrawExtra, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.drawNative(GlNativeCall.intArg(args, 0), 0,
                        GlNativeCall.intArg(args, 1), true, GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3),
                        1, GlNativeCall.intArg(args, 4)));
        add("glDrawElementsInstancedBaseVertex", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                        GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.drawNative(GlNativeCall.intArg(args, 0), 0,
                        GlNativeCall.intArg(args, 1), true, GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3),
                        GlNativeCall.intArg(args, 4), GlNativeCall.intArg(args, 5)));

        // GLsync is pointer-shaped; GLuint64 timeout is fixed-width even on a 32-bit host.
        GlNativeSignature syncWait = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.POINTER,
                GlNativeKind.SINT32, GlNativeKind.UINT64);
        add("glFenceSync", pointerTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnPointer(ret,
                        GlSyncObjects.glFenceSync(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1))));
        add("glIsSync", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.POINTER),
                GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlSyncObjects.glIsSync(GlNativeCall.pointerArg(args, 0))));
        add("glDeleteSync", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.POINTER),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSyncObjects.glDeleteSync(GlNativeCall.pointerArg(args, 0)));
        add("glClientWaitSync", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.POINTER,
                        GlNativeKind.SINT32, GlNativeKind.UINT64), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlSyncObjects.glClientWaitSync(
                        GlNativeCall.pointerArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.longArg(args, 2))));
        add("glWaitSync", syncWait, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSyncObjects.glWaitSync(GlNativeCall.pointerArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.longArg(args, 2)));
        add("glGetSynciv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.POINTER, GlNativeKind.SINT32,
                        GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER),
                GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlSyncObjects.nglGetSynciv(GlNativeCall.pointerArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.pointerArg(args, 4)));

        GlNativeSignature sourceQuery = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32,
                GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER);
        add("glGetShaderSource", sourceQuery, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetShaderSource(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetAttachedShaders", sourceQuery, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetAttachedShaders(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.pointerArg(args, 3)));

        add("glIsShader", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlProgramRuntime.glIsShader(GlNativeCall.intArg(args, 0))));
        add("glIsProgram", booleanInt, GlContractStatus.EXACT, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlProgramRuntime.glIsProgram(GlNativeCall.intArg(args, 0))));
        add("glDetachShader", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.glDetachShader(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));

        add("glUniform1f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloat(GlNativeCall.intArg(args, 0), 1, new float[]{GlNativeCall.floatArg(args, 1)}));
        add("glUniform2f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloat(GlNativeCall.intArg(args, 0), 2, new float[]{GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)}));
        add("glUniform3f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloat(GlNativeCall.intArg(args, 0), 3, new float[]{GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)}));
        add("glUniform4f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloat(GlNativeCall.intArg(args, 0), 4, new float[]{GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3), GlNativeCall.floatArg(args, 4)}));
        add("glUniform1i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInt(GlNativeCall.intArg(args, 0), 1, new int[]{GlNativeCall.intArg(args, 1)}));
        add("glUniform2i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInt(GlNativeCall.intArg(args, 0), 2, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)}));
        add("glUniform3i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInt(GlNativeCall.intArg(args, 0), 3, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)}));
        add("glUniform4i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInt(GlNativeCall.intArg(args, 0), 4, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)}));
        add("glUniform1fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloats(GlNativeCall.intArg(args, 0), 1, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform2fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloats(GlNativeCall.intArg(args, 0), 2, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform3fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloats(GlNativeCall.intArg(args, 0), 3, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform4fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformFloats(GlNativeCall.intArg(args, 0), 4, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform1iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInts(GlNativeCall.intArg(args, 0), 1, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform2iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInts(GlNativeCall.intArg(args, 0), 2, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform3iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInts(GlNativeCall.intArg(args, 0), 3, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform4iv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformInts(GlNativeCall.intArg(args, 0), 4, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniformMatrix2fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 2, 2, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix3fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 3, 3, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix4fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 4, 4, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetUniformfv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetUniformfv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetUniformiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetUniformiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniformMatrix2x3fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 2, 3, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix3x2fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 3, 2, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix2x4fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 2, 4, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix4x2fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 4, 2, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix3x4fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 3, 4, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniformMatrix4x3fv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.UINT8, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformMatrix(GlNativeCall.intArg(args, 0), 4, 3, GlNativeCall.intArg(args, 1), GlNativeCall.booleanArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glUniform1ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInt(GlNativeCall.intArg(args, 0), 1, new int[]{GlNativeCall.intArg(args, 1)}));
        add("glUniform2ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInt(GlNativeCall.intArg(args, 0), 2, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)}));
        add("glUniform3ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInt(GlNativeCall.intArg(args, 0), 3, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)}));
        add("glUniform4ui", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInt(GlNativeCall.intArg(args, 0), 4, new int[]{GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4)}));
        add("glUniform1uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInts(GlNativeCall.intArg(args, 0), 1, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform2uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInts(GlNativeCall.intArg(args, 0), 2, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform3uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInts(GlNativeCall.intArg(args, 0), 3, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glUniform4uiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.uniformUInts(GlNativeCall.intArg(args, 0), 4, GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetUniformuiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetUniformuiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));

        add("glValidateProgram", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.glValidateProgram(GlNativeCall.intArg(args, 0)));
        add("glGetShaderInfoLog", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetShaderInfoLog(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetProgramInfoLog", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetProgramInfoLog(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetUniformLocation", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlProgramRuntime.nglGetUniformLocation(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1))));
        add("glGetActiveUniform", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveUniform(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.pointerArg(args, 4), GlNativeCall.pointerArg(args, 5), GlNativeCall.pointerArg(args, 6)));
        add("glBindAttribLocation", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglBindAttribLocation(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetActiveAttrib", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveAttrib(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.pointerArg(args, 4), GlNativeCall.pointerArg(args, 5), GlNativeCall.pointerArg(args, 6)));
        add("glGetAttribLocation", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlProgramRuntime.nglGetAttribLocation(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1))));
        add("glGetUniformIndices", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetUniformIndices(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetActiveUniformsiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveUniformsiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.pointerArg(args, 4)));
        add("glGetActiveUniformName", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveUniformName(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.pointerArg(args, 4)));
        add("glGetUniformBlockIndex", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlProgramRuntime.nglGetUniformBlockIndex(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1))));
        add("glGetActiveUniformBlockiv", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveUniformBlockiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3)));
        add("glGetActiveUniformBlockName", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.nglGetActiveUniformBlockName(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.pointerArg(args, 4)));
        add("glUniformBlockBinding", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.glUniformBlockBinding(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));

        add("glDeleteShader", voidInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.glDeleteShader(GlNativeCall.intArg(args, 0)));
        add("glDeleteProgram", voidInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlProgramRuntime.glDeleteProgram(GlNativeCall.intArg(args, 0)));
        registerUnsupported("glMultiDrawElementsIndirect", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32,
                GlNativeKind.POINTER, GlNativeKind.SINT32, GlNativeKind.SINT32));
        // Same implementations as the call-site dispatch path (GlCoreFunctions); unregistered names stay at
        // address 0 in LWJGL's capabilities and abort the JVM when a mod outside the GL redirect calls them.
        add("glFinish", GlNativeSignature.of(GlNativeKind.VOID), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glFinish());
        add("glFlush", GlNativeSignature.of(GlNativeKind.VOID), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glFlush());
        add("glHint", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glHint(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        registerCallsiteParity(voidInt, voidTwoInt, voidThreeInt, voidFourInt, voidIntPointer);
    }

    /**
     * Entry points the call-site dispatch already implements but the native provider did not register; each
     * delegates to the same GlCoreFunctions body, so a mod outside the redirect gets the redirected semantics
     * (including GL errors for removed/unadvertised functions) instead of a null address.
     */
    private void registerCallsiteParity(GlNativeSignature voidInt, GlNativeSignature voidTwoInt,
                                        GlNativeSignature voidThreeInt, GlNativeSignature voidFourInt,
                                        GlNativeSignature voidIntPointer) {
        GlNativeSignature voidNoArgs = GlNativeSignature.of(GlNativeKind.VOID);
        GlNativeSignature voidPointer = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.POINTER);
        GlNativeSignature voidThreeFloat = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT);
        GlNativeSignature voidFourFloat = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT,
                GlNativeKind.FLOAT, GlNativeKind.FLOAT);
        GlNativeSignature voidThreeDouble = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE);
        GlNativeSignature voidFourDouble = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE,
                GlNativeKind.DOUBLE, GlNativeKind.DOUBLE);
        GlNativeSignature voidSixDouble = GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE,
                GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE);

        // State.
        add("glLineWidth", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glLineWidth(GlNativeCall.floatArg(args, 0)));
        add("glLogicOp", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> VRenderSystem.logicOp(GlNativeCall.intArg(args, 0)));
        add("glStencilFuncSeparate", voidFourInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glStencilFuncSeparate(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glStencilMaskSeparate", voidTwoInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glStencilMaskSeparate(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glStencilOpSeparate", voidFourInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glStencilOpSeparate(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3)));

        // Objects and vertex input.
        add("glTexBuffer", voidThreeInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTexBuffer(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2)));
        add("glCreateBuffers", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> createBuffers(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glShaderStorageBlockBinding", voidThreeInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glShaderStorageBlockBinding(GlNativeCall.intArg(args, 0),
                        GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glVertexBindingDivisor", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertexBindingDivisor(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));

        // GL 1.2/1.4/3.2 draws defined via the plain draws (GlMultiDraw).
        GlNativeKind I = GlNativeKind.SINT32, P = GlNativeKind.POINTER;
        add("glDrawRangeElements", GlNativeSignature.of(GlNativeKind.VOID, I, I, I, I, I, P), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglDrawRangeElements(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.pointerArg(args, 5)));
        add("glDrawRangeElementsBaseVertex", GlNativeSignature.of(GlNativeKind.VOID, I, I, I, I, I, P, I), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglDrawRangeElementsBaseVertex(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.intArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.pointerArg(args, 5),
                        GlNativeCall.intArg(args, 6)));
        add("glMultiDrawArrays", GlNativeSignature.of(GlNativeKind.VOID, I, P, P, I), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglMultiDrawArrays(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1),
                        GlNativeCall.pointerArg(args, 2), GlNativeCall.intArg(args, 3)));
        add("glMultiDrawElements", GlNativeSignature.of(GlNativeKind.VOID, I, P, I, P, I), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglMultiDrawElements(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.intArg(args, 4)));
        add("glMultiDrawElementsBaseVertex", GlNativeSignature.of(GlNativeKind.VOID, I, P, I, P, I, P), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglMultiDrawElementsBaseVertex(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1),
                        GlNativeCall.intArg(args, 2), GlNativeCall.pointerArg(args, 3), GlNativeCall.intArg(args, 4), GlNativeCall.pointerArg(args, 5)));

        // GL 1.4 point parameters and GL 3.2 sample positions (GlPointParameters).
        add("glPointParameterf", GlNativeSignature.of(GlNativeKind.VOID, I, GlNativeKind.FLOAT), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlPointParameters.parameterf(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glPointParameteri", voidTwoInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlPointParameters.parameteri(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glPointParameterfv", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlPointParameters.parameterfv(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glPointParameteriv", voidIntPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlPointParameters.parameteriv(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glGetMultisamplefv", GlNativeSignature.of(GlNativeKind.VOID, I, I, P), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlPointParameters.samplePosition(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));

        // GL 1.5 / 3.3 query objects (GlQueryObjects).
        add("glGenQueries", voidIntPointer, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.gen(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glDeleteQueries", voidIntPointer, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.delete(GlNativeCall.intArg(args, 0), GlNativeCall.pointerArg(args, 1)));
        add("glIsQuery", GlNativeSignature.of(GlNativeKind.UINT8, I), GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlQueryObjects.isQuery(GlNativeCall.intArg(args, 0))));
        add("glBeginQuery", voidTwoInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.begin(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glEndQuery", voidInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.end(GlNativeCall.intArg(args, 0)));
        add("glQueryCounter", voidTwoInt, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.counter(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        GlNativeSignature queryGet = GlNativeSignature.of(GlNativeKind.VOID, I, I, P);
        add("glGetQueryiv", queryGet, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlQueryObjects.queryTarget(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetQueryObjectiv", queryGet, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglGetQueryObjectiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetQueryObjectuiv", queryGet, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglGetQueryObjectuiv(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetQueryObjecti64v", queryGet, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglGetQueryObjecti64v(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));
        add("glGetQueryObjectui64v", queryGet, GlContractStatus.VULKAN_TRANSLATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.nglGetQueryObjectui64v(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.pointerArg(args, 2)));

        // KHR_debug is not advertised: calls are client errors (INVALID_OPERATION), as on the call-site path.
        add("glDebugMessageCallback", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.POINTER, GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glDebugMessageCallback(null, GlNativeCall.pointerArg(args, 1)));
        add("glPushDebugGroup", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32,
                        GlNativeKind.POINTER), GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glPushDebugGroup(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), (ByteBuffer) null));
        add("glPopDebugGroup", voidNoArgs, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glPopDebugGroup());

        // The legacy context checks the calling scope before accepting deprecated commands.
        add("glBegin", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glBegin(GlNativeCall.intArg(args, 0)));
        add("glEnd", GlNativeSignature.of(GlNativeKind.VOID),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glEnd());
        add("glVertex2f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex2f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glVertex3f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex3f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glVertex4f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex4f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)));
        add("glVertex2d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex2d(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1)));
        add("glVertex3d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex3d(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2)));
        add("glVertex2i", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glVertex2i(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glColor3f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glColor3f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glColor4f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glColor4f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)));
        add("glNormal3f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glNormal3f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glTexCoord2f", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.FLOAT, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTexCoord2f(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glTexCoord2d", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.DOUBLE, GlNativeKind.DOUBLE),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTexCoord2d(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1)));
        add("glShadeModel", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glShadeModel(GlNativeCall.intArg(args, 0)));
        add("glAlphaFunc", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glAlphaFunc(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glTexEnvi", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTexEnvi(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1), GlNativeCall.intArg(args, 2)));
        add("glFogf", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.FLOAT),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glFogf(GlNativeCall.intArg(args, 0), GlNativeCall.floatArg(args, 1)));
        add("glFogi", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glFogi(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glGenLists", GlNativeSignature.of(GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnInt(ret, GlCoreFunctions.glGenLists(GlNativeCall.intArg(args, 0))));
        add("glNewList", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glNewList(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glEndList", GlNativeSignature.of(GlNativeKind.VOID),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glEndList());
        add("glCallList", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glCallList(GlNativeCall.intArg(args, 0)));
        add("glIsList", GlNativeSignature.of(GlNativeKind.UINT8, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlNativeCall.returnBoolean(ret, GlCoreFunctions.glIsList(GlNativeCall.intArg(args, 0))));
        add("glDeleteLists", GlNativeSignature.of(GlNativeKind.VOID, GlNativeKind.SINT32, GlNativeKind.SINT32),
                GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glDeleteLists(GlNativeCall.intArg(args, 0), GlNativeCall.intArg(args, 1)));
        add("glMatrixMode", voidInt, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glMatrixMode(GlNativeCall.intArg(args, 0)));
        add("glPushMatrix", voidNoArgs, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glPushMatrix());
        add("glPopMatrix", voidNoArgs, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glPopMatrix());
        add("glLoadIdentity", voidNoArgs, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glLoadIdentity());
        add("glLoadMatrixf", voidPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glLoadMatrixf(org.lwjgl.system.MemoryUtil.memFloatBufferSafe(GlNativeCall.pointerArg(args, 0), 16)));
        add("glMultMatrixf", voidPointer, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glMultMatrixf(org.lwjgl.system.MemoryUtil.memFloatBufferSafe(GlNativeCall.pointerArg(args, 0), 16)));
        add("glOrtho", voidSixDouble, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glOrtho(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1),
                        GlNativeCall.doubleArg(args, 2), GlNativeCall.doubleArg(args, 3), GlNativeCall.doubleArg(args, 4), GlNativeCall.doubleArg(args, 5)));
        add("glTranslatef", voidThreeFloat, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTranslatef(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glTranslated", voidThreeDouble, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glTranslated(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2)));
        add("glScalef", voidThreeFloat, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glScalef(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1), GlNativeCall.floatArg(args, 2)));
        add("glScaled", voidThreeDouble, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glScaled(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1), GlNativeCall.doubleArg(args, 2)));
        add("glRotatef", voidFourFloat, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glRotatef(GlNativeCall.floatArg(args, 0), GlNativeCall.floatArg(args, 1),
                        GlNativeCall.floatArg(args, 2), GlNativeCall.floatArg(args, 3)));
        add("glRotated", voidFourDouble, GlContractStatus.EMULATED, GlThreadPolicy.RENDER_THREAD_ONLY,
                (context, args, ret) -> GlCoreFunctions.glRotated(GlNativeCall.doubleArg(args, 0), GlNativeCall.doubleArg(args, 1),
                        GlNativeCall.doubleArg(args, 2), GlNativeCall.doubleArg(args, 3)));
    }

    private static void createBuffers(int count, long names) {
        if (count < 0) {
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        for (int i = 0; i < count; i++) {
            org.lwjgl.system.MemoryUtil.memPutInt(names + 4L * i, GlCoreFunctions.glCreateBuffers());
        }
    }

    private void registerUnsupported(String name, GlNativeSignature signature) {
        register(new GlFunctionContract(name, signature, GlContractStatus.UNSUPPORTED, GlThreadPolicy.RENDER_THREAD_ONLY, false, null));
    }

    void add(String name, GlNativeSignature signature, GlContractStatus status, GlThreadPolicy threadPolicy,
                     GlFunctionHandler handler) {
        if (name.contains("TransformFeedback") && !net.vulkanmod.vulkan.device.DeviceManager.transformFeedbackEnabled) {
            registerUnsupported(name, signature);
            return;
        }
        register(new GlFunctionContract(name, signature, status, threadPolicy, true, handler));
    }
}
