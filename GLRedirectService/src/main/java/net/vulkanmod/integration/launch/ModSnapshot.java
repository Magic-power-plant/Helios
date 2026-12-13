package net.vulkanmod.integration.launch;

import net.minecraftforge.fml.loading.LoadingModList;
import org.apache.logging.log4j.LogManager;

import java.util.LinkedHashMap;
import java.util.Map;

/** Only the resolved Forge entries count, including the winning JarJar dependency. */
public record ModSnapshot(Map<String, Entry> entries, boolean failed) {
    public enum Status { ABSENT, UNKNOWN_VERSION, PRESENT, FAILED }

    public record Entry(String version, String source) {
        public Entry {
            if (version != null && version.isBlank()) version = null;
        }
    }

    public ModSnapshot {
        entries = Map.copyOf(entries);
    }

    public Status status(String id) {
        var entry = entries.get(id);
        if (entry == null) return failed ? Status.FAILED : Status.ABSENT;
        return entry.version == null ? Status.UNKNOWN_VERSION : Status.PRESENT;
    }

    public boolean has(String id) {
        return entries.containsKey(id);
    }

    public String version(String id) {
        var entry = entries.get(id);
        return entry == null ? null : entry.version;
    }

    public static ModSnapshot discover(LoadingModList mods) {
        if (mods == null) return new ModSnapshot(Map.of(), true);
        var entries = new LinkedHashMap<String, Entry>();
        try {
            for (var mod : mods.getMods()) {
                var version = mod.getVersion();
                var file = mod.getOwningFile().getFile();
                entries.put(mod.getModId(), new Entry(version == null ? null : version.toString(),
                        file.getFilePath().toUri().toString()));
            }
            return new ModSnapshot(entries, false);
        } catch (RuntimeException failure) {
            LogManager.getLogger("VulkanMod").warn("Incomplete Forge compatibility metadata", failure);
            return new ModSnapshot(entries, true);
        }
    }
}
