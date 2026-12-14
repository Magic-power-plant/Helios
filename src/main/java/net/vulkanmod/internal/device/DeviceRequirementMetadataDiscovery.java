package net.vulkanmod.internal.device;

import net.vulkanmod.Initializer;
import net.vulkanmod.api.device.DeviceCapability;
import net.vulkanmod.api.device.DeviceRequirement;
import net.vulkanmod.api.device.DeviceRequirementRegistration;
import net.vulkanmod.api.device.DeviceRequirementStatus;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModInfo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Discovers typed optional device requirements from Forge's parsed mod metadata. */
public final class DeviceRequirementMetadataDiscovery {
    public static final String PROPERTY = "vulkanmod_device_requirements";

    private static boolean discovered;
    private static DiscoveryReport report = new DiscoveryReport(0, 0, 0, 0);

    private DeviceRequirementMetadataDiscovery() {
    }

    /**
     * Reads Forge's already-parsed mod metadata exactly once before device
     * requirement sealing. No addon classes are instantiated by this method.
     */
    public static synchronized DiscoveryReport discover() {
        if (discovered) {
            return report;
        }
        try {
            List<ModMetadata> mods = loadModMetadata();
            if (mods == null) {
                Initializer.LOGGER.warn(
                        "Helios device metadata discovery is waiting for Forge's parsed mod list");
                return report;
            }
            report = discover(mods, DeviceRequirementRegistry.INSTANCE);
            discovered = true;
            Initializer.LOGGER.info(
                    "Helios device metadata discovery: scanned {} mod(s), found {} provider(s), "
                            + "accepted {} requirement(s), ignored {} invalid value(s)",
                    report.scannedMods(), report.providers(), report.requirements(), report.invalidValues());
        } catch (RuntimeException exception) {
            Initializer.LOGGER.warn(
                    "Helios device metadata discovery was unavailable; optional requirements were not added",
                    exception);
            report = new DiscoveryReport(0, 0, 0, 0);
        }
        return report;
    }

    private static List<ModMetadata> loadModMetadata() {
        List<ModMetadata> mods = new ArrayList<>();
        LoadingModList loadingModList = FMLLoader.getLoadingModList();
        if (loadingModList != null) {
            for (IModInfo mod : loadingModList.getMods()) {
                mods.add(new ModMetadata(mod.getModId(), mod.getModProperties()));
            }
            return mods;
        }

        ModList modList = ModList.get();
        if (modList != null) {
            for (IModInfo mod : modList.getMods()) {
                mods.add(new ModMetadata(mod.getModId(), mod.getModProperties()));
            }
        }
        return modList == null ? null : mods;
    }

    static DiscoveryReport discover(Iterable<ModMetadata> mods, DeviceRequirementRegistry registry) {
        Objects.requireNonNull(mods, "mods");
        Objects.requireNonNull(registry, "registry");

        int scannedMods = 0;
        int providers = 0;
        int requirements = 0;
        int invalidValues = 0;
        for (ModMetadata mod : mods) {
            scannedMods++;
            if (mod == null || mod.modId() == null || mod.modId().isBlank()
                    || mod.properties() == null || !mod.properties().containsKey(PROPERTY)) {
                continue;
            }

            ParseResult parsed = parse(mod.properties().get(PROPERTY));
            if (!parsed.capabilities().isEmpty()) {
                providers++;
            }
            invalidValues += parsed.invalidValues();
            if (parsed.invalidValues() > 0) {
                Initializer.LOGGER.warn(
                        "Ignoring {} invalid Helios device requirement value(s) from mod '{}'",
                        parsed.invalidValues(), mod.modId());
            }

            for (DeviceCapability capability : parsed.capabilities()) {
                DeviceRequirementRegistration registration = registry.register(
                        mod.modId(), DeviceRequirement.optional(capability));
                if (registration.status() == DeviceRequirementStatus.PENDING) {
                    requirements++;
                }
            }
        }
        return new DiscoveryReport(scannedMods, providers, requirements, invalidValues);
    }

    static ParseResult parse(Object rawValue) {
        EnumSet<DeviceCapability> capabilities = EnumSet.noneOf(DeviceCapability.class);
        int invalidValues = 0;
        if (rawValue instanceof String value) {
            invalidValues += parseTokens(value, capabilities);
        } else if (rawValue instanceof Collection<?> values) {
            for (Object value : values) {
                if (value instanceof String string) {
                    invalidValues += parseTokens(string, capabilities);
                } else {
                    invalidValues++;
                }
            }
        } else if (rawValue != null) {
            invalidValues++;
        }
        return new ParseResult(capabilities, invalidValues);
    }

    private static int parseTokens(String value, EnumSet<DeviceCapability> capabilities) {
        if (value.isBlank()) {
            return 0;
        }
        int invalidValues = 0;
        for (String token : value.split(",", -1)) {
            String normalized = token.trim().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) {
                invalidValues++;
                continue;
            }
            DeviceCapability capability = switch (normalized) {
                case "buffer_device_address" -> DeviceCapability.BUFFER_DEVICE_ADDRESS;
                case "acceleration_structure" -> DeviceCapability.ACCELERATION_STRUCTURE;
                case "ray_query" -> DeviceCapability.RAY_QUERY;
                case "ray_tracing_pipeline" -> DeviceCapability.RAY_TRACING_PIPELINE;
                default -> null;
            };
            if (capability == null) {
                invalidValues++;
            } else {
                capabilities.add(capability);
            }
        }
        return invalidValues;
    }

    record ModMetadata(String modId, Map<String, Object> properties) {
    }

    record ParseResult(EnumSet<DeviceCapability> capabilities, int invalidValues) {
    }

    public record DiscoveryReport(int scannedMods, int providers, int requirements, int invalidValues) {
    }
}
