# Getting started

The smallest addon is a normal Forge mod whose mod constructor registers a
`VulkanExtension`:

```java
package example.addon;

import net.minecraftforge.fml.common.Mod;
import net.vulkanmod.api.VulkanModAPI;
import net.vulkanmod.api.extension.ExtensionContext;
import net.vulkanmod.api.extension.ExtensionMetadata;
import net.vulkanmod.api.extension.VulkanExtension;

@Mod("example_addon")
public final class ExampleAddon implements VulkanExtension {
    public ExampleAddon() {
        VulkanModAPI.register(
                ExtensionMetadata.of(
                        "example_addon",
                        "Example Addon",
                        "1.0.0",
                        VulkanModAPI.API_VERSION),
                this);
    }

    @Override
    public void onInitialize(ExtensionContext context) {
        context.logger().info("Example addon initialized");
    }

    @Override
    public void onShutdown() {
        // Release addon-owned resources here.
    }
}
```

The constructor runs through Forge's ordinary `@Mod` entrypoint. Registration
is queued if Helios has not reached client setup yet. Helios later calls
`onInitialize` once with a context for this extension.

To use the API from a different package, add the Helios API JAR to the
addon compile classpath. The example in
[examples/ExampleAddon.java](examples/ExampleAddon.java) also demonstrates a
client-ready event, a world-render-stage event, a capability query, and safe
resource access without adding a visual feature.
