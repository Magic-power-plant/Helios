# Project setup

Helios ships this API in the Forge 1.20.1 mod JAR. During addon development,
put the matching Helios JAR in `libs/` and use it as a compile-only dependency
so the addon does not bundle a second Helios copy. Replace `<version>` with
the exact Helios mod version you are targeting; the Extension API version is
reported separately by `VulkanModAPI.API_VERSION`.

```groovy
repositories {
    mavenCentral()
}

dependencies {
    compileOnly files('libs/Helios-1.20.1-<version>-all.jar')
}
```

Declare the runtime dependency in the addon's `src/main/resources/META-INF/
mods.toml`:

```toml
[[dependencies.example_addon]]
modId="vulkanmod"
mandatory=true
versionRange="[0.8-alpha,)"
ordering="AFTER"
side="CLIENT"
```

The Forge dependency check identifies the installed mod. The API metadata
check separately verifies that the extension's `apiVersion` is compatible.
Build the addon with `gradlew build`, then place both the addon JAR and the
matching Helios JAR in a normal Forge `mods/` directory. Do not use a
`runClient` development classpath as release proof; test the packaged addon in
the same layout users will run.
