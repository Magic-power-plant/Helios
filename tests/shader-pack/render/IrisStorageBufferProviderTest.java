package net.vulkanmod.render.shaderpack;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.resources.ResourceLocation;
import net.vulkanmod.gpu.ComputeDispatch;
import net.vulkanmod.gpu.ComputePipeline;
import net.vulkanmod.gpu.GpuBuffer;
import net.vulkanmod.gpu.GpuBufferSlice;
import net.vulkanmod.gpu.GpuDevice;
import net.vulkanmod.gpu.RenderPipeline;
import net.vulkanmod.gpu.backend.GpuDeviceBackend;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisStorageBufferProviderTest {
    @Test
    void fallbacksAreZeroFilledSizedCachedAndDistinct() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device))) {
            assertEquals(IrisStorageBufferProvider.DEFAULT_SIZE_BYTES, provider.defaultSizeBytes());
            Map<String, GpuBufferSlice> resolved = provider.resolveStorageBuffers(List.of("Second", "First"));

            assertEquals(List.of("Second", "First"), new ArrayList<>(resolved.keySet()));
            assertEquals(2, device.allocations.size());
            assertNotSame(resolved.get("Second").buffer(), resolved.get("First").buffer());
            for (String name : List.of("Second", "First")) {
                GpuBufferSlice slice = resolved.get(name);
                assertEquals(0, slice.offset());
                assertEquals(IrisStorageBufferProvider.DEFAULT_SIZE_BYTES, slice.length());
                assertEquals(GpuBuffer.USAGE_STORAGE | GpuBuffer.USAGE_COPY_DST, slice.buffer().usage());
            }
            for (int index = 0; index < device.allocations.size(); index++) {
                Allocation allocation = device.allocations.get(index);
                String name = List.of("Second", "First").get(index);
                assertTrue(allocation.label().contains(name), allocation.label());
                assertEquals(IrisStorageBufferProvider.DEFAULT_SIZE_BYTES, allocation.data().length);
                assertArrayEquals(new byte[allocation.data().length], allocation.data());
            }

            assertSame(resolved.get("First"), provider.resolveStorageBuffers(List.of("First")).get("First"));
            assertEquals(2, device.allocations.size());
            assertThrows(UnsupportedOperationException.class, () -> resolved.put("Other", resolved.get("First")));
        }
    }

    @Test
    void configuredFallbackSizeIsUsedAndMustBePositive() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        GpuDevice gpuDevice = device(device);
        assertThrows(IllegalArgumentException.class, () -> new IrisStorageBufferProvider(gpuDevice, 0));
        assertThrows(IllegalArgumentException.class, () -> new IrisStorageBufferProvider(gpuDevice, -1));

        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(gpuDevice, 256)) {
            GpuBufferSlice slice = provider.resolveStorageBuffers(List.of("Data")).get("Data");
            assertEquals(256, slice.length());
            assertEquals(256, device.allocations.get(0).data().length);
        }
    }

    @Test
    void externalRegistrationOverridesAndRemovalRestoresFallback() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        try (TestBuffer external = new TestBuffer(GpuBuffer.USAGE_STORAGE, 128);
             TestBuffer whole = new TestBuffer(GpuBuffer.USAGE_STORAGE, 64);
             IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64)) {
            GpuBufferSlice externalSlice = external.slice(16, 32);
            provider.register("Data", externalSlice);
            provider.register("Whole", whole);

            Map<String, GpuBufferSlice> resolved = provider.resolveStorageBuffers(List.of("Data", "Whole", "Missing"));
            assertSame(externalSlice, resolved.get("Data"));
            assertEquals(0, resolved.get("Whole").offset());
            assertEquals(64, resolved.get("Whole").length());
            assertEquals(1, device.allocations.size());

            provider.unregister("Data");
            GpuBufferSlice fallback = provider.resolveStorageBuffers(List.of("Data")).get("Data");
            assertEquals(64, fallback.length());
            assertNotSame(externalSlice, fallback);
            assertFalse(external.isClosed());
            assertFalse(whole.isClosed());
        }
    }

    @Test
    void pipelineOverloadsPreserveDeclarationOrderAndFitComputeDispatch() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        ResourceLocation shader = ResourceLocation.fromNamespaceAndPath("test", "storage");
        ComputePipeline compute = ComputePipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "compute"))
                .withShader(shader)
                .withStorageBuffer("Beta")
                .withStorageBuffer("Alpha")
                .build();
        RenderPipeline graphics = RenderPipeline.builder(ResourceLocation.fromNamespaceAndPath("test", "graphics"))
                .withVertexShader(shader)
                .withFragmentShader(shader)
                .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.TRIANGLES)
                .withStorageBuffer("Beta")
                .withStorageBuffer("Alpha")
                .build();

        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64)) {
            Map<String, GpuBufferSlice> computeBuffers = provider.resolveStorageBuffers(compute);
            Map<String, GpuBufferSlice> graphicsBuffers = provider.resolveStorageBuffers(graphics);
            assertEquals(List.of("Beta", "Alpha"), new ArrayList<>(computeBuffers.keySet()));
            assertEquals(List.of("Beta", "Alpha"), new ArrayList<>(graphicsBuffers.keySet()));
            assertSame(computeBuffers.get("Beta"), provider.resolveStorageBuffers(compute).get("Beta"));

            ComputeDispatch dispatch = new ComputeDispatch(compute, 1, 1, 1, Map.of(), Map.of(), computeBuffers, Map.of());
            assertEquals(computeBuffers, dispatch.storageBuffers());
            assertEquals(2, device.allocations.size());
        }
    }

    @Test
    void unsupportedDeviceFailsOnlyForNonemptyDeclarations() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        device.storageSupported = false;
        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64)) {
            assertTrue(provider.resolveStorageBuffers(List.of()).isEmpty());
            assertEquals(0, device.allocations.size());

            UnsupportedOperationException failure = assertThrows(UnsupportedOperationException.class,
                    () -> provider.resolveStorageBuffers(List.of("Data")));
            assertTrue(failure.getMessage().contains("Fake"), failure.getMessage());
            assertTrue(failure.getMessage().contains("Data"), failure.getMessage());
            assertEquals(0, device.allocations.size());
        }
    }

    @Test
    void allocationFailureIdentifiesBlockSizeAndDevice() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        device.allocationFailure = new IllegalStateException("device lost");
        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 128)) {
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> provider.resolveStorageBuffers(List.of("Data")));
            assertTrue(failure.getMessage().contains("Data"), failure.getMessage());
            assertTrue(failure.getMessage().contains("128"), failure.getMessage());
            assertTrue(failure.getMessage().contains("Fake"), failure.getMessage());
            assertSame(device.allocationFailure, failure.getCause());
        }
    }

    @Test
    void closeClosesOwnedBuffersOnceAndNeverClosesExternalBuffers() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        TestBuffer external = new TestBuffer(GpuBuffer.USAGE_STORAGE, 64);
        IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64);
        Map<String, GpuBufferSlice> resolved = provider.resolveStorageBuffers(List.of("First", "Second"));
        provider.register("External", external);

        provider.close();
        assertTrue(provider.isClosed());
        assertTrue(resolved.get("First").buffer().isClosed());
        assertTrue(resolved.get("Second").buffer().isClosed());
        assertEquals(1, ((TestBuffer) resolved.get("First").buffer()).closeCalls);
        assertEquals(1, ((TestBuffer) resolved.get("Second").buffer()).closeCalls);
        assertFalse(external.isClosed());
        assertEquals(0, external.closeCalls);

        provider.close();
        assertEquals(1, ((TestBuffer) resolved.get("First").buffer()).closeCalls);
        assertThrows(IllegalStateException.class, () -> provider.resolveStorageBuffers(List.of("First")));
        assertThrows(IllegalStateException.class, () -> provider.register("Other", external));
        assertThrows(IllegalStateException.class, () -> provider.unregister("External"));
        external.close();
    }

    @Test
    void closeContinuesAfterFailuresAndSuppressesLaterFailures() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64);
        Map<String, GpuBufferSlice> resolved = provider.resolveStorageBuffers(List.of("First", "Second", "Third"));
        TestBuffer first = (TestBuffer) resolved.get("First").buffer();
        TestBuffer second = (TestBuffer) resolved.get("Second").buffer();
        TestBuffer third = (TestBuffer) resolved.get("Third").buffer();
        RuntimeException firstFailure = new IllegalStateException("first close failed");
        RuntimeException secondFailure = new IllegalStateException("second close failed");
        first.closeFailure = firstFailure;
        second.closeFailure = secondFailure;

        assertSame(firstFailure, assertThrows(IllegalStateException.class, provider::close));
        assertArrayEquals(new Throwable[]{secondFailure}, firstFailure.getSuppressed());
        assertTrue(first.isClosed());
        assertTrue(second.isClosed());
        assertTrue(third.isClosed());
        provider.close();
        assertEquals(1, first.closeCalls);
        assertEquals(1, second.closeCalls);
        assertEquals(1, third.closeCalls);
    }

    @Test
    void validatesNamesUsagesAlignmentAndClosedRegistrations() throws Exception {
        FakeDeviceState device = new FakeDeviceState();
        try (IrisStorageBufferProvider provider = new IrisStorageBufferProvider(device(device), 64);
             TestBuffer wrongUsage = new TestBuffer(GpuBuffer.USAGE_COPY_DST, 64);
             TestBuffer unaligned = new TestBuffer(GpuBuffer.USAGE_STORAGE, 64)) {
            assertThrows(IllegalArgumentException.class,
                    () -> provider.resolveStorageBuffers(List.of("bad-name")));
            assertThrows(IllegalArgumentException.class,
                    () -> provider.resolveStorageBuffers(Arrays.asList("Valid", null)));
            assertThrows(IllegalArgumentException.class,
                    () -> provider.resolveStorageBuffers(List.of("Data", "Data")));
            assertEquals(0, device.allocations.size());

            assertThrows(IllegalArgumentException.class, () -> provider.register("Data", wrongUsage));
            assertThrows(IllegalArgumentException.class,
                    () -> provider.register("Data", unaligned.slice(1, 16)));

            TestBuffer external = new TestBuffer(GpuBuffer.USAGE_STORAGE, 64);
            provider.register("Data", external);
            external.close();
            assertThrows(IllegalStateException.class,
                    () -> provider.resolveStorageBuffers(List.of("Data")));
            provider.close();
            assertEquals(1, external.closeCalls);
        }
    }

    @SuppressWarnings("unchecked")
    private static GpuDevice device(FakeDeviceState state) throws ReflectiveOperationException {
        GpuDeviceBackend backend = (GpuDeviceBackend) Proxy.newProxyInstance(
                GpuDeviceBackend.class.getClassLoader(), new Class<?>[]{GpuDeviceBackend.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getBackendName" -> "Fake";
                    case "supportsStorageBuffers" -> state.storageSupported;
                    case "storageBufferOffsetAlignment" -> state.alignment;
                    case "createBuffer" -> state.createBuffer((Supplier<String>) arguments[0],
                            (int) arguments[1], (ByteBuffer) arguments[2]);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        Constructor<GpuDevice> constructor = GpuDevice.class.getDeclaredConstructor(GpuDeviceBackend.class);
        constructor.setAccessible(true);
        return constructor.newInstance(backend);
    }

    private static final class FakeDeviceState {
        private boolean storageSupported = true;
        private long alignment = 16;
        private RuntimeException allocationFailure;
        private final List<Allocation> allocations = new ArrayList<>();

        private GpuBuffer createBuffer(Supplier<String> label, int usage, ByteBuffer data) {
            if (this.allocationFailure != null) {
                throw this.allocationFailure;
            }
            byte[] copy = new byte[data.remaining()];
            data.duplicate().get(copy);
            this.allocations.add(new Allocation(label.get(), usage, copy));
            return new TestBuffer(usage, copy.length);
        }
    }

    private record Allocation(String label, int usage, byte[] data) {
    }

    private static final class TestBuffer extends GpuBuffer {
        private boolean closed;
        private int closeCalls;
        private RuntimeException closeFailure;

        private TestBuffer(int usage, long size) {
            super(usage, size);
        }

        @Override
        public boolean isClosed() {
            return this.closed;
        }

        @Override
        public void close() {
            this.closeCalls++;
            this.closed = true;
            if (this.closeFailure != null) {
                throw this.closeFailure;
            }
        }
    }
}
