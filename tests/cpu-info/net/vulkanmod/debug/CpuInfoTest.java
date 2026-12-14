package net.vulkanmod.debug;

import oshi.hardware.CentralProcessor;

import java.lang.reflect.Proxy;

public final class CpuInfoTest {
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        CentralProcessor.ProcessorIdentifier identifier = new CentralProcessor.ProcessorIdentifier(
                "AuthenticAMD", "AMD   Ryzen 7\t7800X3D", null, null, null, null, true);
        CentralProcessor processor = (CentralProcessor) Proxy.newProxyInstance(
                CpuInfoTest.class.getClassLoader(),
                new Class<?>[]{CentralProcessor.class},
                (proxy, method, methodArgs) -> switch (method.getName()) {
                    case "getLogicalProcessorCount" -> 16;
                    case "getProcessorIdentifier" -> identifier;
                    default -> throw new AssertionError("Unexpected processor query: " + method.getName());
                });

        check("16x AMD Ryzen 7 7800X3D".equals(CpuInfo.format(processor)), "CPU format must match vanilla GLX");
        String detected = CpuInfo.get();
        check(detected != null && !detected.isBlank(), "OSHI CPU lookup must succeed");
        System.out.println("CpuInfoTest PASS: " + detected);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
