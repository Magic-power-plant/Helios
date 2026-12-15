package net.vulkanmod.integration.runtime;

/** Implemented by optional integrations that contribute block-entity build handling. */
public interface BlockEntityRegistrationProvider {
    BlockEntityRegistration registration();
}
