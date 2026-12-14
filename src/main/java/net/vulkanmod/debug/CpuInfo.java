package net.vulkanmod.debug;

import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;

import java.util.Locale;

public final class CpuInfo {
    private static volatile boolean resolved;
    private static volatile String cpuInfo;

    private CpuInfo() {
    }

    public static String get() {
        if (!resolved) {
            synchronized (CpuInfo.class) {
                if (!resolved) {
                    cpuInfo = read();
                    resolved = true;
                }
            }
        }
        return cpuInfo;
    }

    private static String read() {
        try {
            return format(new SystemInfo().getHardware().getProcessor());
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String format(CentralProcessor processor) {
        return String.format(Locale.ROOT, "%dx %s",
                processor.getLogicalProcessorCount(),
                processor.getProcessorIdentifier().getName()).replaceAll("\\s+", " ");
    }
}
