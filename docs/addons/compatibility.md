# Compatibility

The API targets Helios Forge 1.20.1 and Java 17. Addons should:

- declare the `vulkanmod` mod ID as a mandatory Forge dependency;
- compile against the exact API version they support;
- use `VulkanModAPI.API_VERSION` when they intentionally require the current
  API at build time;
- query capabilities instead of assuming a GPU feature exists;
- avoid all `net.vulkanmod.internal.*`, renderer, mixin, and native imports.

The extension manager is dormant when no extension registers. Registration is
additive and does not alter Minecraft rendering by itself. World-render
listeners are opt-in and receive read-only observation data.
