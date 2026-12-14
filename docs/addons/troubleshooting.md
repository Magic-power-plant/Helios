# Troubleshooting

### The addon does not initialize

Check that the addon declares `vulkanmod` in `mods.toml`, that the mod is on
the runtime `mods/` directory, and that the extension ID is unique. Search the
client log for `Skipping extension` or `failed during initialization`.

### Registration returns `false`

The metadata requires an API version newer than the installed API or contains
an invalid version. Use the API version shown by `VulkanModAPI.API_VERSION` and
read [api-versioning.md](api-versioning.md).

### A world-render listener never fires

The callback only fires while a world is being rendered and only after the
extension has initialized. Stage IDs are strings; log the observed
`stageId()` before filtering for a particular stage.

### A class cannot be found at runtime

Do not bundle a second Helios JAR. Use Helios as `compileOnly` in the
addon and install one matching Helios JAR beside the addon in `mods/`.

### An API is missing

That is intentional when the operation would require exposing internal
renderer ownership. Do not reach into implementation packages; document the
need as a future API proposal instead.
