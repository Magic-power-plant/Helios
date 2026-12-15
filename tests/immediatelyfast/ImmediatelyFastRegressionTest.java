package test.immediatelyfast;

import com.bawnorton.mixinsquared.canceller.MixinCancellerRegistrar;
import net.raphimc.immediatelyfastapi.ApiAccess;
import net.raphimc.immediatelyfastapi.BatchingAccess;
import net.raphimc.immediatelyfastapi.ConfigAccess;
import net.raphimc.immediatelyfastapi.ImmediatelyFastApi;
import net.vulkanmod.integration.OpenGlOnlyMixinGate;
import net.vulkanmod.integration.immediatelyfast.ImmediatelyFastApiBridge;
import org.apache.logging.log4j.LogManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

public final class ImmediatelyFastRegressionTest {
    private static int assertions;

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        Path jar = Path.of(System.getProperty("vulkanmod.test.immediatelyFastJar"));
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(jar), "ImmediatelyFast fixture is not available");
        main(new String[]{System.getProperty("vulkanmod.test.repo"), jar.toString()});
    }

    public static void main(String[] args) throws Exception {
        testMixinCancellation(Path.of(args[1]));
        testApiBridge();
        testStaticWiring(Path.of(args[0]));
        System.out.println("PASS ImmediatelyFast: " + assertions + " assertions (real JAR API, isolated gate, static wiring)");
    }

    private static void testMixinCancellation(Path jar) throws Exception {
        OpenGlOnlyMixinGate.register(new net.vulkanmod.integration.launch.MixinCancellations(true));
        int covered = 0;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (String name : List.of("immediatelyfast-common.mixins.json", "immediatelyfast-forge.mixins.json")) {
                String json = new String(zip.getInputStream(zip.getEntry(name)).readAllBytes(), StandardCharsets.UTF_8);
                Matcher pkg = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                check(pkg.find(), "Mixin package is present: " + name);
                Matcher client = Pattern.compile("\"client\"\\s*:\\s*\\[([^]]*)]", Pattern.DOTALL).matcher(json);
                check(client.find(), "Client mixin list is present: " + name);
                Matcher entries = Pattern.compile("\"([^\"]+)\"").matcher(client.group(1));
                while (entries.find()) {
                    String mixin = pkg.group(1) + "." + entries.group(1);
                    check(MixinCancellerRegistrar.shouldCancel(mixin), "Vulkan cancels " + mixin);
                    covered++;
                }
            }
        }
        check(covered == 39, "All 39 mixins of supported 1.5.5 JAR are covered, got " + covered);
        for (String mixin : List.of(
                "net.irisshaders.iris.mixin.Test", "net.irisshaders.iris.compat.test.mixin.Test",
                "net.irisshaders.batchedentityrendering.mixin.Test", "top.leonx.irisflw.mixin.Test",
                "top.leonx.irisflw.forge.mixin.Test", "me.srrapero720.chloride.mixins.Test",
                "com.moepus.flerovium.mixins.Test")) {
            check(MixinCancellerRegistrar.shouldCancel(mixin), "Existing rule retained: " + mixin);
        }
        for (String name : List.of(
                "net.raphimc.immediatelyfast.injection.ImmediatelyFastMixinPlugin",
                "net.raphimc.immediatelyfast.forge.ImmediatelyFastForge",
                "net.raphimc.immediatelyfastapi.ImmediatelyFastApi",
                "net.vulkanmod.mixin.compatibility.ImmediatelyFastForgeMixin",
                "net.raphimc.immediatelyfast.injection.mixinsOther.Test",
                "net.raphimc.immediatelyfast.forge.injection.mixinsOther.Test",
                "org.embeddedt.embeddium.mixin.Test", "example.mixin.Other")) {
            check(!MixinCancellerRegistrar.shouldCancel(name), "Do not cancel unrelated/lifecycle class: " + name);
        }
        System.out.println("PASS gate: all 39 embedded mixins, prior rules, and lifecycle exclusions");
    }

    private static void testApiBridge() {
        ConfigAccess config = new ProbeConfig();
        ConfigAccess runtime = new ProbeConfig();
        ApiAccess original = new ApiAccess() {
            @Override public BatchingAccess getBatching() { throw new AssertionError("Must not enter original batching API"); }
            @Override public ConfigAccess getConfig() { return config; }
            @Override public ConfigAccess getRuntimeConfig() { return runtime; }
        };
        // This is the real registry from the local mod JAR, not a replacement registry fixture.
        ImmediatelyFastApi.setApiImpl(original);
        check(ImmediatelyFastApi.getApiImpl() == original, "Original early registration remains valid");
        ImmediatelyFastApiBridge.install();
        ApiAccess safe = ImmediatelyFastApi.getApiImpl();
        check(safe != original, "Actual API registry contains wrapper");
        safe.getBatching().beginHudBatching();
        safe.getBatching().endHudBatching();
        safe.getBatching().forceDrawBuffers();
        check(!safe.getBatching().isHudBatching(), "HUD batching never active");
        check(!safe.getBatching().hasDataToDraw(), "No queued buffers");
        for (ConfigAccess view : List.of(safe.getConfig(), safe.getRuntimeConfig())) {
            for (String key : List.of("font_atlas_resizing", "map_atlas_generation", "hud_batching", "fast_text_lookup",
                    "fast_buffer_upload", "experimental_disable_error_checking", "experimental_sign_text_buffering",
                    "experimental_screen_batching")) {
                check(!view.getBoolean(key, true), "Disable rendering flag: " + key);
                check(!view.getBoolean(key, false), "Disabled independently of fallback: " + key);
            }
            String disable = "debug_only_and_not_recommended_disable_universal_batching";
            check(view.getBoolean(disable, false), "Disable universal batching");
            check(view.getBoolean(disable, true), "Universal batching remains disabled");
            check(view.getBoolean("cosmetic", false), "Unknown boolean delegated, not forced to fallback");
            check(!view.getBoolean("cosmetic", true), "Unknown boolean retains delegate behavior");
            check(view.getInt("key", 10) == 17, "Integer delegate retained");
            check(view.getLong("key", 20L) == 29L, "Long delegate retained");
            check("key:value".equals(view.getString("key", "value")), "String delegate retained");
        }
        check(config.getBoolean("hud_batching", false), "Original config unmodified");
        check(runtime.getBoolean("hud_batching", false), "Original runtime config unmodified");
        ImmediatelyFastApiBridge.install();
        check(ImmediatelyFastApi.getApiImpl() == safe, "Repeated installation does not stack wrappers");
        check(LogManager.messages == 1, "Installation logged once");
        boolean rejected = false;
        try {
            ImmediatelyFastApi.setApiImpl(original);
        } catch (IllegalStateException expected) {
            rejected = true;
        }
        check(rejected, "Original public registry single-registration contract unchanged");
        System.out.println("PASS real API: registry installation, all batching methods, configuration delegation, idempotence");
    }

    private static void testStaticWiring(Path repo) throws Exception {
        String plugin = Files.readString(repo.resolve("fws/src/main/java/net/vulkanmod/fws/mixin/FwsMixinPlugin.java"));
        String config = Files.readString(repo.resolve("fws/src/main/resources/vulkanmod.fws.mixins.json"));
        String mixin = Files.readString(repo.resolve("fws/src/main/java/net/vulkanmod/mixin/compatibility/ImmediatelyFastForgeMixin.java"));
        check(plugin.contains("allowed.contains(mixinClassName)") && plugin.contains("compatibility.mixins().stream()"),
                "Compatibility mixins use the published plan");
        check(MixinCancellerRegistrar.shouldCancel("example.iris.mixin.SheetsMixin"), "Actual Iris interface dependency");
        check(!MixinCancellerRegistrar.shouldCancel("example.iris.mixin.Unrelated"), "Unrelated iris package");
        check(MixinCancellerRegistrar.shouldCancel("forge.fun.qu_an.minecraft.asyncparticles.client.mixin.compat.forge.flerovium.Test"),
                "MixinSquared dependent must be cancelled");
        check(config.indexOf("\"client\"") < config.indexOf("\"compatibility.ImmediatelyFastForgeMixin\""), "Registered as client mixin");
        check(mixin.contains("@Pseudo") && mixin.contains("remap = false"), "Optional unmapped mod target");
        check(mixin.contains("net.raphimc.immediatelyfast.forge.ImmediatelyFastForge"), "Correct Forge entrypoint target");
        check(mixin.contains("@Inject(method = \"<init>\", at = @At(\"TAIL\"))"), "Hook after normal mod construction");
        check(!mixin.contains("ci.cancel()"), "Never cancel mod construction");
        check(mixin.contains("ImmediatelyFastApiBridge.install();"), "Constructor hook installs API bridge");
        String gradle = Files.readString(repo.resolve("build.gradle"));
        check(gradle.contains("fwsOptionalApis fg.deobf('maven.modrinth:5ZwdcRci:rvsLEEZU')"), "Dependency remains fws compile-only");
        check(!Pattern.compile("(?m)^\\s*(developmentMods|runtimeOnly|implementation|jarJar).*(ImmediatelyFast|5ZwdcRci)").matcher(gradle).find(),
                "No automatic client/runtime/bundled ImmediatelyFast dependency");
        System.out.println("PASS static wiring: OpenGL/absence guards, client registration, constructor TAIL, compile-only dependency");
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    private static final class ProbeConfig implements ConfigAccess {
        @Override public boolean getBoolean(String key, boolean fallback) { return !fallback; }
        @Override public int getInt(String key, int fallback) { return fallback + 7; }
        @Override public long getLong(String key, long fallback) { return fallback + 9L; }
        @Override public String getString(String key, String fallback) { return key + ":" + fallback; }
    }
}
