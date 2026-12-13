package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.Initializer;
import org.lwjgl.system.Callback;
import org.lwjgl.system.CallbackI;
import org.lwjgl.system.NativeResource;
import org.lwjgl.system.libffi.FFICIF;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Owns libffi CIFs and callback objects for the entire provider lifetime. */
final class GlNativeTrampolineManager implements NativeResource {
    private final GlProviderDiagnostics diagnostics;
    private final Map<GlNativeSignature, FFICIF> cifs = new HashMap<>();
    private final List<Trampoline> callbacks = new ArrayList<>();
    private boolean freed;

    GlNativeTrampolineManager(GlProviderDiagnostics diagnostics) {
        this.diagnostics = diagnostics;
    }

    long resolve(GlFunctionContract contract) {
        if (freed) throw new IllegalStateException("GL provider has been freed");
        FFICIF cif = cifs.computeIfAbsent(contract.signature(), GlNativeSignature::createCif);
        Trampoline callback = new Trampoline(cif, contract);
        callbacks.add(callback);
        return callback.address();
    }

    int liveCount() {
        return callbacks.size();
    }

    @Override
    public void free() {
        if (freed) return;
        freed = true;
        for (Trampoline callback : callbacks) callback.free();
        callbacks.clear();
        for (FFICIF cif : cifs.values()) cif.free();
        cifs.clear();
    }

    private final class Trampoline extends Callback implements CallbackI {
        private final FFICIF cif;
        private final GlFunctionContract contract;

        private Trampoline(FFICIF cif, GlFunctionContract contract) {
            super(cif);
            this.cif = cif;
            this.contract = contract;
        }

        @Override
        public FFICIF getCallInterface() {
            return cif;
        }

        @Override
        public void callback(long ret, long args) {
            diagnostics.callbackCall();
            boolean renderThread = isRenderThread();
            if (contract.threadPolicy() == GlThreadPolicy.RENDER_THREAD_ONLY && !renderThread) {
                diagnostics.wrongThreadCall();
                diagnostics.recordThreadError(GlCompatErrors.GL_INVALID_OPERATION);
                writeDefault(ret, contract.signature().returnKind());
                return;
            }

            GlProviderCallContext context = new GlProviderCallContext(diagnostics, renderThread);
            try {
                if (renderThread && !GlLegacy.context.allow(contract.name())) {
                    writeDefault(ret, contract.signature().returnKind());
                    return;
                }
                contract.handler().invoke(context, args, ret);
            } catch (Throwable throwable) {
                if (diagnostics.callbackFault(contract.name())) {
                    Initializer.LOGGER.error("VulkanMod semantic GL provider callback fault in {}", contract.name(), throwable);
                }
                context.error(GlCompatErrors.GL_INVALID_OPERATION);
                writeDefault(ret, contract.signature().returnKind());
            }
        }
    }

    private static boolean isRenderThread() {
        try {
            return RenderSystem.isOnRenderThread();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void writeDefault(long ret, GlNativeKind kind) {
        if (ret == 0L || kind == GlNativeKind.VOID) return;
        switch (kind) {
            case SINT16, SINT32 -> GlNativeCall.returnInt(ret, 0);
            case UINT64 -> org.lwjgl.system.MemoryUtil.memPutLong(ret, 0L);
            case UINT8 -> GlNativeCall.returnBoolean(ret, false);
            case FLOAT -> GlNativeCall.returnFloat(ret, 0.0f);
            case DOUBLE -> GlNativeCall.returnDouble(ret, 0.0d);
            case POINTER, POINTER_SIZED -> GlNativeCall.returnPointer(ret, 0L);
            case VOID -> { }
        }
    }
}
