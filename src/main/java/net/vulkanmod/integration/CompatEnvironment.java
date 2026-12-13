package net.vulkanmod.integration;

/**
 * Immutable snapshot of optional compatibility mods observed by the Forge
 * loader.  This class deliberately contains no references to optional mod
 * classes so it is safe to use from early Mixin/plugin code.
 */
public record CompatEnvironment(
        boolean createLoaded,
        String createVersion,
        boolean flywheelLoaded,
        String flywheelVersion,
        boolean connectorLoaded,
        String connectorVersion,
        boolean indigoLoaded,
        String indigoVersion,
        boolean detectionFailed) {

    // Exact targets for integration/create only. Never gate GL installation or backend enforcement.
    public static final String VALIDATED_FLYWHEEL_VERSION = "1.0.5";
    public static final String VALIDATED_CREATE_VERSION = "6.0.8";

    public boolean createVersionSupported() {
        return createLoaded && VALIDATED_CREATE_VERSION.equals(createVersion);
    }

    public boolean flywheelVersionSupported() {
        return flywheelLoaded && (VALIDATED_FLYWHEEL_VERSION.equals(flywheelVersion) || "1.0.6".equals(flywheelVersion));
    }

    public String flywheelPolicyCompatibility() {
        if (!flywheelLoaded) {
            return "ABSENT";
        }
        if (detectionFailed || flywheelVersion == null || flywheelVersion.isBlank()) {
            return "UNKNOWN";
        }
        return flywheelVersionSupported() ? "SUPPORTED" : "UNVERIFIED";
    }
}
