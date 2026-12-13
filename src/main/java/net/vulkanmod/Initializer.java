package net.vulkanmod;

import net.vulkanmod.config.Config;
import net.vulkanmod.config.Platform;
import net.vulkanmod.config.UpdateChecker;
import net.vulkanmod.config.video.VideoModeManager;
import net.vulkanmod.vulkan.Renderer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.Path;

public final class Initializer {
	public static final Logger LOGGER = LogManager.getLogger("VulkanMod");

	private static String VERSION;
	public static Config CONFIG;

	private Initializer() {
	}

	public static synchronized void ensureEarlyConfig(Path configDir, String version) {
		if (VERSION == null) {
			VERSION = version;
		}

		ensureRenderConfig(configDir);
	}

	// Forge can construct the mod on a worker after the render thread has selected its GPU.
	public static synchronized void ensureRenderConfig(Path configDir) {
		if (CONFIG == null) CONFIG = loadConfig(configDir.resolve("vulkanmod_settings.json"));
	}

	public static void initClient(Path configDir, String version) {
		VERSION = version;
		LOGGER.info("== VulkanMod ==");
		net.vulkanmod.gl.VkGlFramebuffer.vanillaTargetAllocation =
				net.vulkanmod.integration.render.RenderTargetAllocationScope::isAllocating;
		net.vulkanmod.vulkan.shader.PipelineState.glRowOrderTarget = () -> {
			var renderer = net.vulkanmod.vulkan.Renderer.getInstance();
			var target = renderer == null ? null : renderer.getBoundFramebuffer();
			return target != null && target.glRowOrder;
		};
		net.vulkanmod.integration.opengl.GlCompatErrors.reporter =
				where -> LOGGER.warn("GL_COMPAT_ERROR first {} recorded (logged once per call site)", where.getMessage(), where);

		Platform.init();
		VideoModeManager.init();

		ensureRenderConfig(configDir);
		CONFIG.refreshDefaultVideoModeIfNeeded();
		LOGGER.info("VulkanMod configuration loaded");

		UpdateChecker.checkForUpdates();
	}

	private static Config loadConfig(Path path) {
		Config config;
		try {
			config = Config.load(path);
		} catch (RuntimeException exception) {
			LOGGER.warn("Failed to load VulkanMod config '{}'; rewriting defaults", path, exception);
			config = null;
		}

		if(config == null) {
			config = new Config();
			config.write();
		}

		return config;
	}

	public static String getVersion() {
		return VERSION;
	}

}
