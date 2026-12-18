package net.vulkanmod.mixin.render;

import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.DatapackLoadFailureScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.validation.ContentValidationException;
import net.vulkanmod.Initializer;
import net.vulkanmod.dev.LifecycleValidationHarness;
import net.vulkanmod.render.chunk.build.light.LightMode;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.chunk.build.task.TaskDispatcher;
import net.vulkanmod.config.gui.ContainerValidationScreen;
import net.vulkanmod.config.gui.ItemGridValidationScreen;
import net.vulkanmod.config.gui.TextEntryValidationScreen;
import net.vulkanmod.config.gui.VOptionScreen;
import net.vulkanmod.config.gui.WidgetValidationScreen;
import net.vulkanmod.render.texture.SpriteUpdateUtil;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.util.ScreenshotUtil;
import org.objectweb.asm.Opcodes;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Unique private static final String VULKANMOD_DEV_WORLD = "Demo_World";
    @Unique private static final String VULKANMOD_VALIDATION_WORLD = "VulkanValidationWorld";
    @Unique private static final int VULKANMOD_DEV_WORLD_CANDIDATE_LIMIT = 8;
    @Unique private static final String VULKANMOD_DEV_MODE_PROPERTY = "vulkanmod.devMode";
    @Unique private static final String VULKANMOD_DEV_MODE_ENV = "VULKANMOD_DEV_MODE";
    @Unique private static final String VULKANMOD_DEV_AUTOLOAD_PROPERTY = "vulkanmod.devAutoLoadDemoWorld";
    @Unique private static final String VULKANMOD_DEV_AUTOLOAD_ENV = "VULKANMOD_DEV_AUTOLOAD_DEMO_WORLD";
    @Unique private static final String VULKANMOD_DEV_AUTOLOAD_WORLD_PROPERTY = "vulkanmod.devAutoLoadWorld";
    @Unique private static final String VULKANMOD_DEV_AUTOLOAD_DELAY_PROPERTY = "vulkanmod.devAutoLoadDelayTicks";
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_DELAY_TICKS = 40;
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_NOT_STARTED = 0;
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_REQUESTED = 1;
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_LOADING = 2;
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_LOADED = 3;
    @Unique private static final int VULKANMOD_DEV_AUTOLOAD_FAILED = 4;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_OPTIONS_PROPERTY = "vulkanmod.devAutoOpenOptionsScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_OPTIONS_ENV = "VULKANMOD_DEV_AUTOOPEN_OPTIONS_SCREEN";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_PROPERTY = "vulkanmod.devAutoOpenOptionsDelayTicks";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_TICKS = 5;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CREATE_WORLD_PROPERTY =
            "vulkanmod.devAutoOpenCreateWorldScreen";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_CREATE_WORLD_DELAY_TICKS = 8;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_PAUSE_PROPERTY = "vulkanmod.devAutoOpenPauseScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_PROPERTY = "vulkanmod.devAutoOpenVulkanOptionsScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_ENV = "VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_SCREEN";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_INVENTORY_PROPERTY = "vulkanmod.devAutoOpenInventoryScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_INVENTORY_ENV = "VULKANMOD_DEV_AUTOOPEN_INVENTORY_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_INVENTORY_DELAY_TICKS = 12;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_PROPERTY =
            "vulkanmod.devAutoOpenCreativeInventoryScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_ENV =
            "VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_DELAY_TICKS = 12;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CHAT_PROPERTY = "vulkanmod.devAutoOpenChatScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CHAT_ENV = "VULKANMOD_DEV_AUTOOPEN_CHAT_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_CHAT_DELAY_TICKS = 16;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_PROPERTY = "vulkanmod.devAutoOpenTextEntryScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_ENV = "VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_DELAY_TICKS = 20;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_WIDGETS_PROPERTY = "vulkanmod.devAutoOpenWidgetValidationScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_WIDGETS_ENV = "VULKANMOD_DEV_AUTOOPEN_WIDGETS_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_WIDGETS_DELAY_TICKS = 24;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_PROPERTY = "vulkanmod.devAutoOpenItemGridScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_ENV = "VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_DELAY_TICKS = 28;
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CONTAINER_PROPERTY = "vulkanmod.devAutoOpenContainerScreen";
    @Unique private static final String VULKANMOD_DEV_AUTOOPEN_CONTAINER_ENV = "VULKANMOD_DEV_AUTOOPEN_CONTAINER_SCREEN";
    @Unique private static final int VULKANMOD_DEV_AUTOOPEN_CONTAINER_DELAY_TICKS = 32;
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_PROPERTY = "vulkanmod.dev.debugCameraSequence";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_CAPTURE_DIR_PROPERTY = "vulkanmod.dev.debugCameraSequenceDir";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY = "vulkanmod.dev.debugCameraSequenceKind";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_HOLD_PROPERTY = "vulkanmod.dev.debugCameraSequenceHold";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_PROPERTY = "vulkanmod.dev.debugCameraSequenceExit";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_WAIT_FOR_CHUNKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceWaitForChunks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_WAIT_MAX_TICKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceWaitMaxTicks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_CAPTURE_DELAY_TICKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceCaptureDelayTicks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCE_TICKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceExitQuiesceTicks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_MAX_QUIESCE_TICKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceExitMaxQuiesceTicks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DISCONNECT_TICKS_PROPERTY =
            "vulkanmod.dev.debugCameraSequenceExitDisconnectTicks";
    @Unique private static final String VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY = "vulkanmod.dev.debugCameraTime";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_PROPERTY = "vulkanmod.devScreenCapture";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_DIR_PROPERTY = "vulkanmod.devScreenCaptureDir";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_NAME_PROPERTY = "vulkanmod.devScreenCaptureName";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_TARGET_PROPERTY = "vulkanmod.devScreenCaptureTarget";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_SOURCE_PROPERTY = "vulkanmod.devScreenCaptureSource";
    @Unique private static final String VULKANMOD_DEV_SCREEN_CAPTURE_EXIT_PROPERTY = "vulkanmod.devScreenCaptureExit";
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_INITIAL_DELAY_TICKS = 80;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_SETTLE_TICKS = 8;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCE_TICKS = 60;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_MAX_QUIESCE_TICKS = 240;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_NONE = 0;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCING = 1;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DISCONNECTING = 2;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_STOPPING = 3;
    @Unique private static final int VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DONE = 4;
    @Unique private static final boolean VULKANMOD_DEV_FEATURES_ENABLED =
            Boolean.getBoolean(VULKANMOD_DEV_MODE_PROPERTY)
                    || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_MODE_ENV));
    @Unique private int vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_NOT_STARTED;
    @Unique private boolean vulkanmod$devAutoLoadLogged;
    @Unique private boolean vulkanmod$devAutoLoadSuccessLogged;
    @Unique private boolean vulkanmod$devAutoLoadFailureLogged;
    @Unique private String vulkanmod$devAutoLoadRequestedWorld;
    @Unique private String vulkanmod$devAutoLoadActualWorld;
    @Unique private int vulkanmod$devAutoLoadReadyTicks;
    @Unique private boolean vulkanmod$devAutoOpenOptionsTriggered;
    @Unique private boolean vulkanmod$devAutoOpenOptionsLogged;
    @Unique private boolean vulkanmod$devAutoOpenCreateWorldTriggered;
    @Unique private int vulkanmod$devAutoOpenCreateWorldTicks;
    @Unique private boolean vulkanmod$devAutoOpenPauseTriggered;
    @Unique private boolean vulkanmod$devAutoOpenPauseLogged;
    @Unique private boolean vulkanmod$devAutoOpenVulkanOptionsTriggered;
    @Unique private boolean vulkanmod$devAutoOpenVulkanOptionsLogged;
    @Unique private boolean vulkanmod$devAutoOpenInventoryTriggered;
    @Unique private boolean vulkanmod$devAutoOpenInventoryLogged;
    @Unique private boolean vulkanmod$devAutoOpenCreativeInventoryTriggered;
    @Unique private boolean vulkanmod$devAutoOpenCreativeInventoryLogged;
    @Unique private boolean vulkanmod$devAutoOpenChatTriggered;
    @Unique private boolean vulkanmod$devAutoOpenChatLogged;
    @Unique private boolean vulkanmod$devAutoOpenTextEntryTriggered;
    @Unique private boolean vulkanmod$devAutoOpenTextEntryLogged;
    @Unique private boolean vulkanmod$devAutoOpenWidgetsTriggered;
    @Unique private boolean vulkanmod$devAutoOpenWidgetsLogged;
    @Unique private boolean vulkanmod$devAutoOpenItemGridTriggered;
    @Unique private boolean vulkanmod$devAutoOpenItemGridLogged;
    @Unique private boolean vulkanmod$devAutoOpenContainerTriggered;
    @Unique private boolean vulkanmod$devAutoOpenContainerLogged;
    @Unique private int vulkanmod$devAutoOpenOptionsTicks;
    @Unique private int vulkanmod$devAutoOpenPauseTicks;
    @Unique private int vulkanmod$devAutoOpenInventoryTicks;
    @Unique private int vulkanmod$devAutoOpenCreativeInventoryTicks;
    @Unique private int vulkanmod$devAutoOpenChatTicks;
    @Unique private int vulkanmod$devAutoOpenTextEntryTicks;
    @Unique private int vulkanmod$devAutoOpenWidgetsTicks;
    @Unique private int vulkanmod$devAutoOpenItemGridTicks;
    @Unique private int vulkanmod$devAutoOpenContainerTicks;
    @Unique private boolean vulkanmod$devCameraSequenceLogged;
    @Unique private boolean vulkanmod$devCameraSequenceInitialized;
    @Unique private boolean vulkanmod$devCameraSequenceFinished;
    @Unique private boolean vulkanmod$devCameraSequenceEntityRequested;
    @Unique private boolean vulkanmod$devCameraSequenceRespawnRequested;
    @Unique private int vulkanmod$devCameraSequenceTicks;
    @Unique private int vulkanmod$devCameraSequenceStep = -1;
    @Unique private int vulkanmod$devCameraSequenceAppliedStep = -1;
    @Unique private int vulkanmod$devCameraSequenceTimedStep = -1;
    @Unique private long vulkanmod$devCameraSequenceStepStartedNs;
    @Unique private int vulkanmod$devCameraSequenceStepTicks;
    @Unique private int vulkanmod$devCameraSequenceChunkWaitTicks;
    @Unique private CameraStep vulkanmod$devCameraSequencePendingCapture;
    @Unique private int vulkanmod$devCameraSequencePendingCaptureTicks;
    @Unique private long vulkanmod$devCameraSequencePendingCaptureFrameSerial;
    @Unique private long vulkanmod$devCameraSequencePendingCaptureRequestId;
    @Unique private String vulkanmod$cloudControlPack;
    @Unique private boolean vulkanmod$cloudWallPlaced;
    @Unique private boolean vulkanmod$cloudWallRestored;
    @Unique private volatile Boolean vulkanmod$cloudOriginalMobLoot;
    @Unique private Boolean vulkanmod$cloudOriginalPauseOnFocusLoss;
    @Unique private MinecraftServer vulkanmod$disconnectingDevServer;
    @Unique private boolean vulkanmod$shadowScenePlaced;
    @Unique private final java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState>
            vulkanmod$cloudWallOriginal = new java.util.HashMap<>();
    @Unique private int vulkanmod$devCameraSequenceExitState = VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_NONE;
    @Unique private int vulkanmod$devCameraSequenceExitTicks;
    @Unique private double vulkanmod$devCameraBaseX;
    @Unique private double vulkanmod$devCameraBaseY;
    @Unique private double vulkanmod$devCameraBaseZ;
    @Unique private String vulkanmod$lastLoggedScreenClass;
    @Unique private boolean vulkanmod$lastLoggedOverlayPresent;
    @Unique private volatile boolean vulkanmod$devEntityOcclusionSceneReady;
    @Unique private boolean vulkanmod$devScreenCaptureLogged;
    @Unique private boolean vulkanmod$devScreenCaptureDone;
    @Unique private int vulkanmod$devScreenCaptureTicks;
    @Unique private LifecycleValidationHarness vulkanmod$lifecycleValidationHarness;

    @Shadow public boolean noRender;
    @Shadow @Final public Options options;
    @Shadow @Final private LevelStorageSource levelSource;
    @Shadow public ClientLevel level;
    @Shadow public Screen screen;
    @Shadow @Nullable private net.minecraft.client.gui.screens.Overlay overlay;
    @Shadow public abstract void setScreen(Screen screen);
    @Shadow public abstract WorldOpenFlows createWorldOpenFlows();
    @Shadow public abstract void pauseGame(boolean pauseOnly);
    @Shadow public abstract void clearLevel(Screen screen);
    @Shadow public LocalPlayer player;

    /**
     * Vanilla's render-loop handler runs fillReport, then emergencySave (which halts the integrated server), and only
     * then logs the exception. If the server halt deadlocks (seen with Xaero's World Map holding a lock while waiting
     * on the render thread), the cause is never logged. Log it here first.
     */
    @Inject(method = "fillReport", at = @At("HEAD"))
    private void vulkanmod$logCrashCauseEarly(net.minecraft.CrashReport report,
                                              org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.CrashReport> cir) {
        Initializer.LOGGER.error("VULKANMOD_CRASH_CAUSE {} (logged before emergency save, which can deadlock)",
                report.getTitle(), report.getException());
    }

    @Inject(method = "<init>", at = @At(value = "RETURN"))
    private void forceGraphicsMode(GameConfig gameConfig, CallbackInfo ci) {
        var graphicsModeOption = this.options.graphicsMode();

        if (graphicsModeOption.get() == GraphicsStatus.FABULOUS && !net.vulkanmod.render.PostGpuRouting.supportsTransparency()) {
            Initializer.LOGGER.error("Fabulous graphics mode not supported, forcing Fancy");
            graphicsModeOption.set(GraphicsStatus.FANCY);
        }

        this.options.ambientOcclusion().set(Initializer.CONFIG.ambientOcclusion > LightMode.FLAT);

    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;tick()V"),
    locals = LocalCapture.CAPTURE_FAILHARD)
    private void redirectResourceTick(boolean bl, CallbackInfo ci, long frameStartNanos, Runnable progressTask, int i, int j) {
        int n = Math.min(10, i) - 1;
        boolean doUpload = j == n;
        SpriteUpdateUtil.setDoUpload(doUpload);
    }

    @Inject(method = "close", at = @At(value = "HEAD"))
    public void close(CallbackInfo ci) {
        if (Vulkan.getVkDevice() != null && !Vulkan.isShuttingDown()) {
            Vulkan.waitIdle();
        }
    }


    @Inject(method = "close", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/VirtualScreen;close()V"))
    public void close2(CallbackInfo ci) {
        Vulkan.cleanUp();
    }

    @Inject(method = "resizeDisplay", at = @At("HEAD"))
    public void onResolutionChanged(CallbackInfo ci) {
        Renderer.scheduleSwapChainUpdate();
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoLoadDemoWorld(boolean renderLevel, CallbackInfo ci) {
        boolean lifecycleValidationEnabled = Boolean.getBoolean(LifecycleValidationHarness.PROPERTY)
                || Boolean.getBoolean(LifecycleValidationHarness.DIMENSION_PROPERTY);
        boolean devAutoLoadEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOLOAD_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOLOAD_ENV))
                || lifecycleValidationEnabled);

        if (devAutoLoadEnabled && !this.vulkanmod$devAutoLoadLogged) {
            this.vulkanmod$devAutoLoadLogged = true;
            Initializer.LOGGER.info("Dev auto-load requested for world {} via {} or {}",
                    VULKANMOD_DEV_WORLD,
                    VULKANMOD_DEV_AUTOLOAD_PROPERTY,
                    VULKANMOD_DEV_AUTOLOAD_ENV);
        }

        if (!devAutoLoadEnabled
                || this.vulkanmod$devAutoLoadState != VULKANMOD_DEV_AUTOLOAD_NOT_STARTED
                || this.level != null
                || this.screen == null
                || this.noRender) {
            return;
        }
        if (!(this.screen instanceof TitleScreen)) {
            this.vulkanmod$devAutoLoadReadyTicks = 0;
            return;
        }

        this.vulkanmod$devAutoLoadReadyTicks++;
        int delayTicks = Integer.getInteger(VULKANMOD_DEV_AUTOLOAD_DELAY_PROPERTY, VULKANMOD_DEV_AUTOLOAD_DELAY_TICKS);
        if (this.vulkanmod$devAutoLoadReadyTicks < delayTicks) {
            return;
        }

        Initializer.LOGGER.info("Dev auto-load trigger reached on screen {} after stableTicks={} overlay={}",
                this.screen.getClass().getName(), this.vulkanmod$devAutoLoadReadyTicks, this.overlay != null);

        String worldId = this.vulkanmod$findAutoLoadWorldId();
        if (worldId == null) {
            Initializer.LOGGER.warn("Dev auto-load could not find an unlocked world slot after {} candidates", VULKANMOD_DEV_WORLD_CANDIDATE_LIMIT);
            this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_FAILED;
            return;
        }

        this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_REQUESTED;
        this.vulkanmod$devAutoLoadRequestedWorld = System.getProperty(VULKANMOD_DEV_AUTOLOAD_WORLD_PROPERTY, "").trim();
        this.vulkanmod$devAutoLoadActualWorld = worldId;
        if (this.levelSource.levelExists(worldId)) {
            this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_LOADING;
            Initializer.LOGGER.info("Dev auto-load enabled, loading world requested={} actual={}",
                    this.vulkanmod$devAutoLoadRequestedWorld.isEmpty() ? "<auto>" : this.vulkanmod$devAutoLoadRequestedWorld,
                    worldId);
            this.createWorldOpenFlows().loadLevel(this.screen, worldId);
            return;
        }

        if (!this.vulkanmod$devAutoLoadRequestedWorld.isEmpty()) {
            Initializer.LOGGER.warn("Dev auto-load requested existing world {} but it does not exist; aborting diagnostic auto-load",
                    this.vulkanmod$devAutoLoadRequestedWorld);
            this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_FAILED;
            return;
        }

        this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_LOADING;
        Initializer.LOGGER.info("Dev auto-load enabled, creating demo world {}", worldId);
        this.createWorldOpenFlows().createFreshLevel(
                worldId,
                MinecraftServer.DEMO_SETTINGS,
                WorldOptions.DEMO_OPTIONS,
                WorldPresets::createNormalWorldDimensions
        );
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$vanillaLifecycleValidation(boolean renderLevel, CallbackInfo ci) {
        boolean enabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(LifecycleValidationHarness.PROPERTY)
                || Boolean.getBoolean(LifecycleValidationHarness.DIMENSION_PROPERTY));
        if (!enabled) {
            return;
        }
        if (this.vulkanmod$lifecycleValidationHarness == null) {
            this.vulkanmod$lifecycleValidationHarness =
                    new LifecycleValidationHarness((Minecraft) (Object) this);
        }
        this.vulkanmod$lifecycleValidationHarness.tick(this.overlay != null, this.noRender);
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenOptionsScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenOptionsEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_OPTIONS_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_OPTIONS_ENV)));

        if (devAutoOpenOptionsEnabled && !this.vulkanmod$devAutoOpenOptionsLogged) {
            this.vulkanmod$devAutoOpenOptionsLogged = true;
            Initializer.LOGGER.info("Dev auto-open options requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_OPTIONS_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_OPTIONS_ENV);
        }

        if (!devAutoOpenOptionsEnabled || this.vulkanmod$devAutoOpenOptionsTriggered) {
            return;
        }

        if (this.level == null || this.noRender) {
            this.vulkanmod$devAutoOpenOptionsTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenOptionsTicks++;
        if (this.vulkanmod$devAutoOpenOptionsTicks < Integer.getInteger(
                VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_PROPERTY, VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_TICKS)) {
            return;
        }

        this.vulkanmod$devAutoOpenOptionsTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening in-world options screen");
        this.pauseGame(false);
        this.setScreen(new OptionsScreen(new PauseScreen(true), this.options));
    }

    /** Development-only screen fixture for the real Create World background path. */
    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenCreateWorldScreen(boolean renderLevel, CallbackInfo ci) {
        if (!Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CREATE_WORLD_PROPERTY)
                || this.vulkanmod$devAutoOpenCreateWorldTriggered) {
            return;
        }
        if (this.overlay != null || this.noRender || !(this.screen instanceof TitleScreen)) {
            this.vulkanmod$devAutoOpenCreateWorldTicks = 0;
            return;
        }
        if (++this.vulkanmod$devAutoOpenCreateWorldTicks < VULKANMOD_DEV_AUTOOPEN_CREATE_WORLD_DELAY_TICKS) {
            return;
        }
        this.vulkanmod$devAutoOpenCreateWorldTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening Create World screen");
        CreateWorldScreen.openFresh((Minecraft) (Object) this, this.screen);
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenPauseScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenPauseEnabled = this.vulkanmod$devFeaturesEnabled()
                && Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_PAUSE_PROPERTY);

        if (devAutoOpenPauseEnabled && !this.vulkanmod$devAutoOpenPauseLogged) {
            this.vulkanmod$devAutoOpenPauseLogged = true;
            Initializer.LOGGER.info("Dev auto-open pause requested via {}", VULKANMOD_DEV_AUTOOPEN_PAUSE_PROPERTY);
        }

        if (!devAutoOpenPauseEnabled || this.vulkanmod$devAutoOpenPauseTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null || this.screen != null) {
            this.vulkanmod$devAutoOpenPauseTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenPauseTicks++;
        if (this.vulkanmod$devAutoOpenPauseTicks < Integer.getInteger(
                VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_PROPERTY, VULKANMOD_DEV_AUTOOPEN_OPTIONS_DELAY_TICKS)) {
            return;
        }

        this.vulkanmod$devAutoOpenPauseTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening in-world pause screen");
        this.pauseGame(false);
        this.setScreen(new PauseScreen(true));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenVulkanOptionsScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenVulkanOptionsEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_ENV)));

        if (devAutoOpenVulkanOptionsEnabled && !this.vulkanmod$devAutoOpenVulkanOptionsLogged) {
            this.vulkanmod$devAutoOpenVulkanOptionsLogged = true;
            Initializer.LOGGER.info("Dev auto-open Helios options requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_VULKAN_OPTIONS_ENV);
        }

        if (!devAutoOpenVulkanOptionsEnabled || this.vulkanmod$devAutoOpenVulkanOptionsTriggered) {
            return;
        }

        if (!(this.screen instanceof OptionsScreen optionsScreen) || this.screen instanceof VOptionScreen) {
            return;
        }

        this.vulkanmod$devAutoOpenVulkanOptionsTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening Helios options screen");
        this.setScreen(new VOptionScreen(Component.translatable("options.video"), optionsScreen));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$captureOpenScreen(boolean renderLevel, CallbackInfo ci) {
        boolean enabled = this.vulkanmod$devFeaturesEnabled()
                && Boolean.getBoolean(VULKANMOD_DEV_SCREEN_CAPTURE_PROPERTY);
        if (!enabled || this.vulkanmod$devScreenCaptureDone) {
            return;
        }

        if (!this.vulkanmod$devScreenCaptureLogged) {
            this.vulkanmod$devScreenCaptureLogged = true;
            Initializer.LOGGER.info("Dev screen capture requested via {}", VULKANMOD_DEV_SCREEN_CAPTURE_PROPERTY);
        }

        if (this.screen == null || this.noRender || this.overlay != null) {
            this.vulkanmod$devScreenCaptureTicks = 0;
            return;
        }

        String target = System.getProperty(VULKANMOD_DEV_SCREEN_CAPTURE_TARGET_PROPERTY, "").trim();
        if (!target.isEmpty() && !this.screen.getClass().getSimpleName().equals(target)
                && !this.screen.getClass().getName().equals(target)) {
            this.vulkanmod$devScreenCaptureTicks = 0;
            return;
        }

        this.vulkanmod$devScreenCaptureTicks++;
        if (this.vulkanmod$devScreenCaptureTicks < 20) {
            return;
        }

        Path outputDir = Path.of(System.getProperty(VULKANMOD_DEV_SCREEN_CAPTURE_DIR_PROPERTY,
                "run/screen-capture"));
        String fallbackName = this.screen.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        String fileName = System.getProperty(VULKANMOD_DEV_SCREEN_CAPTURE_NAME_PROPERTY, fallbackName);
        try {
            Files.createDirectories(outputDir);
            Path file = outputDir.resolve(fileName + ".png");
            String source = System.getProperty(VULKANMOD_DEV_SCREEN_CAPTURE_SOURCE_PROPERTY, "main").trim();
            if ("swapchain".equalsIgnoreCase(source)) {
                // Renderer owns the safe acquired-image copy for Phase 6 captures.
                return;
            }
            try (var image = "swapchain".equalsIgnoreCase(source)
                    ? ScreenshotUtil.takeScreenshot(Renderer.getInstance().getSwapChain())
                    : ScreenshotUtil.takeScreenshot(((Minecraft) (Object) this).getMainRenderTarget())) {
                image.writeToFile(file);
            }
            Initializer.LOGGER.info("Dev screen capture file={} screen={} source={}",
                    file, this.screen.getClass().getName(), source.isBlank() ? "main" : source);
        } catch (Exception exception) {
            Initializer.LOGGER.warn("Dev screen capture failed", exception);
        }

        this.vulkanmod$devScreenCaptureDone = true;
        if (Boolean.getBoolean(VULKANMOD_DEV_SCREEN_CAPTURE_EXIT_PROPERTY)) {
            ((Minecraft)(Object)this).stop();
            System.exit(0);
        }
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenInventoryScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenInventoryEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_INVENTORY_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_INVENTORY_ENV)));
        boolean devAutoOpenCreativeInventoryEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_ENV)));

        if (devAutoOpenInventoryEnabled && !this.vulkanmod$devAutoOpenInventoryLogged) {
            this.vulkanmod$devAutoOpenInventoryLogged = true;
            Initializer.LOGGER.info("Dev auto-open inventory requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_INVENTORY_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_INVENTORY_ENV);
        }

        if (!devAutoOpenInventoryEnabled
                || devAutoOpenCreativeInventoryEnabled
                || this.vulkanmod$devAutoOpenInventoryTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null) {
            this.vulkanmod$devAutoOpenInventoryTicks = 0;
            return;
        }

        if (this.screen instanceof PauseScreen) {
            this.setScreen(null);
            this.vulkanmod$devAutoOpenInventoryTicks = 0;
            return;
        }

        if (this.screen != null) {
            this.vulkanmod$devAutoOpenInventoryTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenInventoryTicks++;
        if (this.vulkanmod$devAutoOpenInventoryTicks < VULKANMOD_DEV_AUTOOPEN_INVENTORY_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenInventoryTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening inventory screen");
        this.setScreen(new InventoryScreen(this.player));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenCreativeInventoryScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenCreativeInventoryEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_ENV)));

        if (devAutoOpenCreativeInventoryEnabled && !this.vulkanmod$devAutoOpenCreativeInventoryLogged) {
            this.vulkanmod$devAutoOpenCreativeInventoryLogged = true;
            Initializer.LOGGER.info("Dev auto-open creative inventory requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_ENV);
        }

        if (!devAutoOpenCreativeInventoryEnabled || this.vulkanmod$devAutoOpenCreativeInventoryTriggered) {
            return;
        }

        if (this.level == null || this.player == null || this.player.connection == null) {
            this.vulkanmod$devAutoOpenCreativeInventoryTicks = 0;
            return;
        }

        if (this.screen instanceof PauseScreen) {
            this.setScreen(null);
            this.vulkanmod$devAutoOpenCreativeInventoryTicks = 0;
            return;
        }

        if (this.screen != null) {
            this.vulkanmod$devAutoOpenCreativeInventoryTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenCreativeInventoryTicks++;
        if (this.vulkanmod$devAutoOpenCreativeInventoryTicks < VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenCreativeInventoryTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening creative inventory screen");
        this.vulkanmod$setDevPlayerCreative();
        this.setScreen(new CreativeModeInventoryScreen(
                this.player,
                this.player.connection.enabledFeatures(),
                this.options.operatorItemsTab().get()));
    }

    @Unique
    private void vulkanmod$setDevPlayerCreative() {
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server != null) {
            ServerPlayer serverPlayer = server.getPlayerList().getPlayer(this.player.getUUID());
            if (serverPlayer != null) {
                serverPlayer.setGameMode(GameType.CREATIVE);
            }
        }
        this.player.getAbilities().mayfly = true;
        this.player.getAbilities().instabuild = true;
        this.player.getAbilities().invulnerable = true;
        this.player.onUpdateAbilities();
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenChatScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenChatEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CHAT_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_CHAT_ENV)));

        if (devAutoOpenChatEnabled && !this.vulkanmod$devAutoOpenChatLogged) {
            this.vulkanmod$devAutoOpenChatLogged = true;
            Initializer.LOGGER.info("Dev auto-open chat requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_CHAT_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_CHAT_ENV);
        }

        if (!devAutoOpenChatEnabled || this.vulkanmod$devAutoOpenChatTriggered) {
            return;
        }

        if (this.level == null || this.player == null) {
            this.vulkanmod$devAutoOpenChatTicks = 0;
            return;
        }

        if (this.screen instanceof PauseScreen) {
            this.setScreen(null);
            this.vulkanmod$devAutoOpenChatTicks = 0;
            return;
        }

        if (this.screen != null) {
            this.vulkanmod$devAutoOpenChatTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenChatTicks++;
        if (this.vulkanmod$devAutoOpenChatTicks < VULKANMOD_DEV_AUTOOPEN_CHAT_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenChatTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening chat screen");
        this.setScreen(new ChatScreen("vulkanmod validation"));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenTextEntryScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenTextEntryEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_ENV)));

        if (devAutoOpenTextEntryEnabled && !this.vulkanmod$devAutoOpenTextEntryLogged) {
            this.vulkanmod$devAutoOpenTextEntryLogged = true;
            Initializer.LOGGER.info("Dev auto-open text entry requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_ENV);
        }

        if (!devAutoOpenTextEntryEnabled || this.vulkanmod$devAutoOpenTextEntryTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null) {
            this.vulkanmod$devAutoOpenTextEntryTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenTextEntryTicks++;
        if (this.vulkanmod$devAutoOpenTextEntryTicks < VULKANMOD_DEV_AUTOOPEN_TEXT_ENTRY_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenTextEntryTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening text entry validation screen");
        this.pauseGame(false);
        this.setScreen(new TextEntryValidationScreen(new PauseScreen(true)));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenWidgetValidationScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenWidgetsEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_WIDGETS_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_WIDGETS_ENV)));

        if (devAutoOpenWidgetsEnabled && !this.vulkanmod$devAutoOpenWidgetsLogged) {
            this.vulkanmod$devAutoOpenWidgetsLogged = true;
            Initializer.LOGGER.info("Dev auto-open widget validation requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_WIDGETS_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_WIDGETS_ENV);
        }

        if (!devAutoOpenWidgetsEnabled || this.vulkanmod$devAutoOpenWidgetsTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null) {
            this.vulkanmod$devAutoOpenWidgetsTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenWidgetsTicks++;
        if (this.vulkanmod$devAutoOpenWidgetsTicks < VULKANMOD_DEV_AUTOOPEN_WIDGETS_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenWidgetsTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening widget validation screen");
        this.pauseGame(false);
        this.setScreen(new WidgetValidationScreen(new PauseScreen(true)));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenItemGridScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenItemGridEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_ENV)));

        if (devAutoOpenItemGridEnabled && !this.vulkanmod$devAutoOpenItemGridLogged) {
            this.vulkanmod$devAutoOpenItemGridLogged = true;
            Initializer.LOGGER.info("Dev auto-open item grid requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_ENV);
        }

        if (!devAutoOpenItemGridEnabled || this.vulkanmod$devAutoOpenItemGridTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null) {
            this.vulkanmod$devAutoOpenItemGridTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenItemGridTicks++;
        if (this.vulkanmod$devAutoOpenItemGridTicks < VULKANMOD_DEV_AUTOOPEN_ITEM_GRID_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenItemGridTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening item grid validation screen");
        this.pauseGame(false);
        this.setScreen(new ItemGridValidationScreen(new PauseScreen(true)));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$autoOpenContainerScreen(boolean renderLevel, CallbackInfo ci) {
        boolean devAutoOpenContainerEnabled = this.vulkanmod$devFeaturesEnabled()
                && (Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CONTAINER_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_CONTAINER_ENV)));

        if (devAutoOpenContainerEnabled && !this.vulkanmod$devAutoOpenContainerLogged) {
            this.vulkanmod$devAutoOpenContainerLogged = true;
            Initializer.LOGGER.info("Dev auto-open container validation requested via {} or {}",
                    VULKANMOD_DEV_AUTOOPEN_CONTAINER_PROPERTY,
                    VULKANMOD_DEV_AUTOOPEN_CONTAINER_ENV);
        }

        if (!devAutoOpenContainerEnabled || this.vulkanmod$devAutoOpenContainerTriggered) {
            return;
        }

        if (this.level == null || this.noRender || this.player == null) {
            this.vulkanmod$devAutoOpenContainerTicks = 0;
            return;
        }

        this.vulkanmod$devAutoOpenContainerTicks++;
        if (this.vulkanmod$devAutoOpenContainerTicks < VULKANMOD_DEV_AUTOOPEN_CONTAINER_DELAY_TICKS) {
            return;
        }

        this.vulkanmod$devAutoOpenContainerTriggered = true;
        Initializer.LOGGER.info("Dev auto-open enabled, opening container validation screen");
        this.pauseGame(false);
        this.setScreen(ContainerValidationScreen.create(this.player));
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$debugCameraSequence(boolean renderLevel, CallbackInfo ci) {
        boolean enabled = this.vulkanmod$devFeaturesEnabled()
                && Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_PROPERTY);
        if (!enabled) {
            return;
        }

        if (!this.vulkanmod$devCameraSequenceLogged) {
            this.vulkanmod$cloudOriginalPauseOnFocusLoss = this.options.pauseOnLostFocus;
            this.options.pauseOnLostFocus = false;
            this.vulkanmod$devCameraSequenceLogged = true;
            Initializer.LOGGER.info("Dev camera sequence requested via {}", VULKANMOD_DEV_CAMERA_SEQUENCE_PROPERTY);
        }

        if (this.screen instanceof PauseScreen && !net.vulkanmod.dev.GuiFinalAudit.active()) {
            this.setScreen(null);
            this.vulkanmod$devCameraSequenceStepTicks = 0;
            return;
        }
        if (this.screen instanceof DeathScreen && this.player != null) {
            if (!this.vulkanmod$devCameraSequenceRespawnRequested) {
                this.vulkanmod$devCameraSequenceRespawnRequested = true;
                Initializer.LOGGER.info("Dev camera sequence found DeathScreen; requesting client respawn once");
                this.player.respawn();
            }
            this.setScreen(null);
            this.vulkanmod$devCameraSequenceStepTicks = 0;
            return;
        }

        if (this.vulkanmod$devCameraSequenceFinished) {
            this.vulkanmod$handleCameraSequenceExit();
            return;
        }

        if (this.level == null
                || this.player == null
                || this.noRender
                || (this.screen != null && !net.vulkanmod.dev.GuiFinalAudit.active())) {
            return;
        }

        if (this.vulkanmod$devCameraSequencePendingCapture != null) {
            CameraStep pendingStep = this.vulkanmod$devCameraSequencePendingCapture;
            if (!pendingStep.dimension().isEmpty()) {
                this.player.setYRot(pendingStep.yaw());
                this.player.yRotO=pendingStep.yaw();
                this.player.setXRot(pendingStep.pitch());
                this.player.xRotO=pendingStep.pitch();
                this.player.setYHeadRot(pendingStep.yaw());
                this.player.yHeadRotO=pendingStep.yaw();
            }
            if (System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "").startsWith("shadow_receiver_")
                    || System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "").startsWith("sky_celestial")) {
                this.vulkanmod$applyCameraStep(pendingStep);
            }
            this.vulkanmod$holdCameraSequenceWorldState(pendingStep);
            this.vulkanmod$devCameraSequencePendingCaptureTicks++;
            net.vulkanmod.dev.GuiFinalAudit.consecutivePause(this.vulkanmod$devCameraSequencePendingCaptureTicks);
            long renderedFrames = this.vulkanmod$devCameraSequencePendingCaptureTicks;
            if (("11_stock_world".equals(pendingStep.name()) || pendingStep.name().startsWith("stock_"))
                    && ("cloud_control".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                        || "sky_celestial_stock".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                        || "shadow_receiver_regression".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                        || "cloud_direction_acceptance".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY)))) {
                renderedFrames = this.vulkanmod$devCameraSequencePendingCaptureTicks;
            }
            if (renderedFrames < this.vulkanmod$cameraSequenceCaptureDelayTicks()) {
                return;
            }

            if (this.vulkanmod$devCameraSequencePendingCaptureRequestId == 0L) {
                Path outputDir = Path.of(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_CAPTURE_DIR_PROPERTY,
                        "run/camera-sequence"));
                Renderer renderer = Renderer.getInstance();
                if (renderer == null) {
                    Initializer.LOGGER.error("Dev camera sequence capture failed step={} reason=renderer_unavailable",
                            pendingStep.name());
                    this.vulkanmod$devCameraSequenceFinished = true;
                    return;
                }
                this.vulkanmod$devCameraSequencePendingCaptureRequestId =
                        renderer.requestDevCameraCapture(outputDir, pendingStep.name());
                Initializer.LOGGER.info("Dev camera sequence capture request step={} requestId={} safeBoundary=pre_present",
                        pendingStep.name(), this.vulkanmod$devCameraSequencePendingCaptureRequestId);
                return;
            }
            Renderer renderer = Renderer.getInstance();
            net.vulkanmod.dev.DevCameraCaptureHandoff.Status captureStatus = renderer == null
                    ? net.vulkanmod.dev.DevCameraCaptureHandoff.Status.FAILED
                    : renderer.devCameraCaptureStatus(this.vulkanmod$devCameraSequencePendingCaptureRequestId);
            if (captureStatus == net.vulkanmod.dev.DevCameraCaptureHandoff.Status.PENDING) {
                return;
            }
            if (captureStatus != net.vulkanmod.dev.DevCameraCaptureHandoff.Status.COMPLETED) {
                Initializer.LOGGER.error("Dev camera sequence capture failed step={} requestId={} status={}; sequence will not count this as PASS",
                        pendingStep.name(), this.vulkanmod$devCameraSequencePendingCaptureRequestId, captureStatus);
                this.vulkanmod$devCameraSequenceFinished = true;
                if (Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_PROPERTY)) {
                    this.vulkanmod$beginCameraSequenceExit();
                }
                return;
            }
            this.vulkanmod$recordCameraStep(pendingStep);
            this.vulkanmod$devCameraSequencePendingCapture = null;
            this.vulkanmod$devCameraSequencePendingCaptureTicks = 0;
            this.vulkanmod$devCameraSequencePendingCaptureFrameSerial = 0L;
            this.vulkanmod$devCameraSequencePendingCaptureRequestId = 0L;
            this.vulkanmod$devCameraSequenceStep++;
            this.vulkanmod$devCameraSequenceAppliedStep = -1;
            this.vulkanmod$devCameraSequenceStepTicks = 0;
            this.vulkanmod$devCameraSequenceChunkWaitTicks = 0;
            return;
        }

        this.vulkanmod$devCameraSequenceTicks++;
        if (this.vulkanmod$devCameraSequenceTicks < this.vulkanmod$cameraSequenceInitialDelayTicks()) {
            return;
        }

        if (!this.vulkanmod$devCameraSequenceInitialized) {
            this.vulkanmod$configureValidationWorldSafety();
            this.vulkanmod$devCameraSequenceInitialized = true;
            ((Minecraft) (Object) this).mouseHandler.releaseMouse();
            this.vulkanmod$devCameraBaseX = this.player.getX();
            this.vulkanmod$devCameraBaseY = this.player.getY();
            this.vulkanmod$devCameraBaseZ = this.player.getZ();
            String sequenceKind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                    .trim().toLowerCase(Locale.ROOT);
            if ("water_surface_natural".equals(sequenceKind)) {
                Initializer.LOGGER.warn("Natural water camera fixtures are not part of the stock renderer validation harness");
            }
            if ("world_cleanup".equals(sequenceKind)) {
                this.vulkanmod$cleanupValidationWorld();
            }
            if ("world_cleanup_verify".equals(sequenceKind)) {
                MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
                server.submit(() -> {
                    int air = 0;
                    for (int x = -308; x <= -302; x++) {
                        for (int y = 70; y <= 80; y++) {
                            if (server.overworld().getBlockState(new BlockPos(x, y, 160)).isAir()) air++;
                        }
                    }
                    Initializer.LOGGER.info("DEV_WORLD_CLEANUP_VERIFY air={} expected=77 doMobLoot={}",
                            air, server.overworld().getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT));
                }).join();
            }
            if ("cloud_control".equals(sequenceKind) || "sky_celestial_stock".equals(sequenceKind) || "shadow_receiver_regression".equals(sequenceKind) || "cloud_direction_acceptance".equals(sequenceKind)) {
                this.vulkanmod$cloudControlPack = "";
            }
            if ("entity".equals(sequenceKind)
                    || "entity_occlusion".equals(sequenceKind)
                    || "block_entities".equals(sequenceKind)
                    || "block_entity".equals(sequenceKind)
                    || "beacon".equals(sequenceKind)) {
                this.vulkanmod$devCameraBaseY += 12.0;
            }
            this.vulkanmod$devCameraSequenceStep = 0;
            this.vulkanmod$devCameraSequenceStepTicks = 0;
            Initializer.LOGGER.info("Dev camera sequence base position x={} y={} z={}",
                    this.vulkanmod$devCameraBaseX, this.vulkanmod$devCameraBaseY, this.vulkanmod$devCameraBaseZ);
            this.vulkanmod$requestCameraSequenceEntity();
            this.vulkanmod$prepareEntityOcclusionScene();
            this.vulkanmod$prepareCloudOcclusionScene();
            this.vulkanmod$prepareLightingWallScene();
            this.vulkanmod$prepareWaterScene();
            this.vulkanmod$prepareBlockEntityScene();
            this.vulkanmod$prepareWeatherScene();
        }

        CameraStep[] steps = this.vulkanmod$cameraSequenceSteps();
        String selectedSteps = System.getProperty("vulkanmod.dev.debugCameraSteps", "");
        if (!selectedSteps.isBlank()) {
            var names = java.util.Set.of(selectedSteps.split(","));
            steps = java.util.Arrays.stream(steps).filter(s -> names.contains(s.name())).toArray(CameraStep[]::new);
            if (steps.length == 0) throw new IllegalArgumentException("No camera steps matched " + selectedSteps);
        }
        if (this.vulkanmod$devCameraSequenceStep >= steps.length) {
            if (Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_HOLD_PROPERTY) && steps.length > 0) {
                this.vulkanmod$applyCameraStep(steps[steps.length - 1]);
                return;
            }
            this.vulkanmod$devCameraSequenceFinished = true;
            Initializer.LOGGER.info("Dev camera sequence finished after {} captures", steps.length);
            if (Boolean.getBoolean("vulkanmod.performance.verifyBlockAttributes")) Initializer.LOGGER.info("BLOCK_ATTRIBUTE_PARITY verifiedQuads={}", net.vulkanmod.render.vertex.TerrainBuilder.verifiedBlockAttributeQuads());
            if (Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_PROPERTY)) {
                this.vulkanmod$beginCameraSequenceExit();
            }
            return;
        }

        if (net.vulkanmod.dev.PerformanceProbe.measuring() && !net.vulkanmod.dev.PerformanceProbe.complete()) return;
        CameraStep step = steps[this.vulkanmod$devCameraSequenceStep];
        if (this.vulkanmod$devCameraSequenceTimedStep != this.vulkanmod$devCameraSequenceStep) {
            this.vulkanmod$devCameraSequenceTimedStep = this.vulkanmod$devCameraSequenceStep;
            this.vulkanmod$devCameraSequenceStepStartedNs = System.nanoTime();
        }
        net.vulkanmod.dev.PerformanceScene.step(step.name());
        if (step.dimension().isEmpty() || this.vulkanmod$devCameraSequenceAppliedStep != this.vulkanmod$devCameraSequenceStep) {
            this.vulkanmod$applyCameraStep(step);
            this.vulkanmod$devCameraSequenceAppliedStep = this.vulkanmod$devCameraSequenceStep;
        }
        if (step.dimension().isEmpty()) {
            this.vulkanmod$holdCameraSequenceWorldState(step);
        }
        if (!this.vulkanmod$cameraSequenceStepReady(step)) {
            return;
        }
        if (Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_WAIT_FOR_CHUNKS_PROPERTY)
                && !this.vulkanmod$cameraSequenceChunkWaitComplete()) {
            this.vulkanmod$devCameraSequenceStepTicks = 0;
            return;
        }
        if (net.vulkanmod.dev.PerformanceProbe.ENABLED) {
            if (!net.vulkanmod.dev.PerformanceScene.ready()) return;
            net.vulkanmod.dev.PerformanceProbe.arm(step.name());
            if (!net.vulkanmod.dev.PerformanceProbe.complete()) return;
        }
        // Validation-only wall-time settling: frame-count waits shrink when the loader gets faster.
        if (System.nanoTime() - this.vulkanmod$devCameraSequenceStepStartedNs
                < Long.getLong("vulkanmod.devCameraSequenceMinimumSettleMs", 0L) * 1_000_000L) return;
        this.vulkanmod$devCameraSequenceStepTicks++;
        if (this.vulkanmod$devCameraSequenceStepTicks < this.vulkanmod$cameraSequenceSettleTicks()) {
            return;
        }

        this.vulkanmod$devCameraSequencePendingCapture = step;
        this.vulkanmod$devCameraSequencePendingCaptureTicks = 0;
        this.vulkanmod$devCameraSequencePendingCaptureFrameSerial = Renderer.getInstance().getFrameSerial();
        this.vulkanmod$devCameraSequencePendingCaptureRequestId = 0L;
        Initializer.LOGGER.info("Dev camera sequence scheduled capture step={} frameSerial={} after rendered frame delay={}",
                step.name(), this.vulkanmod$devCameraSequencePendingCaptureFrameSerial,
                this.vulkanmod$cameraSequenceCaptureDelayTicks());
    }

    /* Loader-only stress and pack-switch harness removed for 0.8. */

    @Unique
    private boolean vulkanmod$cameraSequenceStepReady(CameraStep step) {
        if (("entity_occlusion".equals(step.name()) || step.name().startsWith("entity_shadow_"))
                && !this.vulkanmod$devEntityOcclusionSceneReady) {
            return false;
        }
        if (step.dimension().isEmpty()) {
            return true;
        }
        if (this.level == null) {
            return false;
        }
        String currentDimension = this.level.dimension().location().toString();
        String expectedScope = switch (step.dimension()) {
            case "minecraft:the_nether" -> "world-1";
            case "minecraft:the_end" -> "world1";
            default -> "world0";
        };
        boolean ready = step.dimension().equals(currentDimension);
        if (ready && this.vulkanmod$devCameraSequenceStepTicks == 0) {
            Initializer.LOGGER.info("Dev camera sequence dimension ready step={} dimension={} scope={}",
                    step.name(), currentDimension, expectedScope);
        }
        return ready;
    }

    @Unique
    private boolean vulkanmod$cameraSequenceChunkWaitComplete() {
        boolean chunkIdle = this.vulkanmod$chunkBuildsIdle();
        if (chunkIdle) {
            if (this.vulkanmod$devCameraSequenceChunkWaitTicks > 0) {
                Initializer.LOGGER.info("Dev camera sequence chunk wait complete ticks={} chunkBuildIdle=true",
                        this.vulkanmod$devCameraSequenceChunkWaitTicks);
            }
            return true;
        }

        this.vulkanmod$devCameraSequenceChunkWaitTicks++;
        int maxTicks = this.vulkanmod$getIntProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_WAIT_MAX_TICKS_PROPERTY, 0);
        if (maxTicks > 0 && this.vulkanmod$devCameraSequenceChunkWaitTicks >= maxTicks) {
            Initializer.LOGGER.info("Dev camera sequence chunk wait bounded ticks={} chunkBuildIdle=false",
                    this.vulkanmod$devCameraSequenceChunkWaitTicks);
            return true;
        }
        return false;
    }

    @Unique
    private void vulkanmod$beginCameraSequenceExit() {
        if (this.vulkanmod$devCameraSequenceExitState != VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_NONE) {
            return;
        }

        this.vulkanmod$devCameraSequenceExitState = VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCING;
        this.vulkanmod$devCameraSequenceExitTicks = 0;
        Initializer.LOGGER.info("Dev camera sequence exit requested via {}", VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_PROPERTY);
        Initializer.LOGGER.info("Dev camera sequence capture done; entering quiesce before world disconnect");
    }

    @Unique
    private void vulkanmod$handleCameraSequenceExit() {
        if (!Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_PROPERTY)
                || this.vulkanmod$devCameraSequenceExitState == VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DONE
                || this.vulkanmod$devCameraSequenceExitState == VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_NONE) {
            return;
        }

        this.vulkanmod$devCameraSequenceExitTicks++;
        switch (this.vulkanmod$devCameraSequenceExitState) {
            case VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCING -> this.vulkanmod$handleCameraSequenceQuiesce();
            case VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DISCONNECTING -> this.vulkanmod$handleCameraSequenceDisconnect();
            case VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_STOPPING -> {
                this.vulkanmod$devCameraSequenceExitState = VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DONE;
                Initializer.LOGGER.info("Dev camera sequence client stop requested after clean world disconnect");
                ((Minecraft)(Object)this).stop();
                if (Boolean.getBoolean("vulkanmod.devCameraSequenceNormalShutdown")) {
                    Initializer.LOGGER.info("Dev camera sequence normal shutdown selected; returning to client lifecycle");
                }
                else {
                    Initializer.LOGGER.info("Dev camera sequence process exit requested after client stop");
                    System.exit(0);
                }
            }
            default -> {
            }
        }
    }

    @Unique
    private void vulkanmod$handleCameraSequenceQuiesce() {
        int minTicks = this.vulkanmod$getIntProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCE_TICKS_PROPERTY,
                VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_QUIESCE_TICKS);
        int maxTicks = this.vulkanmod$getIntProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_MAX_QUIESCE_TICKS_PROPERTY,
                VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_MAX_QUIESCE_TICKS);
        boolean chunkIdle = this.vulkanmod$chunkBuildsIdle();

        if (this.vulkanmod$devCameraSequenceExitTicks < minTicks
                || (!chunkIdle && this.vulkanmod$devCameraSequenceExitTicks < maxTicks)) {
            return;
        }

        Initializer.LOGGER.info("Dev camera sequence quiesce complete ticks={} chunkBuildIdle={}",
                this.vulkanmod$devCameraSequenceExitTicks, chunkIdle);
        this.vulkanmod$devCameraSequenceExitState = VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DISCONNECTING;
        this.vulkanmod$devCameraSequenceExitTicks = 0;
        Initializer.LOGGER.info("Dev camera sequence world disconnect requested");
        MinecraftServer cloudServer = ((Minecraft)(Object)this).getSingleplayerServer();
        this.vulkanmod$disconnectingDevServer = cloudServer;
        if (cloudServer != null && this.vulkanmod$cloudOriginalMobLoot != null) {
            cloudServer.submit(() -> {
                cloudServer.overworld().getGameRules().getRule(GameRules.RULE_DOMOBLOOT)
                        .set(this.vulkanmod$cloudOriginalMobLoot, cloudServer);
                Initializer.LOGGER.info("CLOUD_PROBE_MOB_LOOT restored={}", this.vulkanmod$cloudOriginalMobLoot);
            }).join();
        }
        if (this.level != null) this.level.disconnect();
        this.clearLevel(new TitleScreen());
        if (this.vulkanmod$cloudOriginalPauseOnFocusLoss != null) {
            this.options.pauseOnLostFocus = this.vulkanmod$cloudOriginalPauseOnFocusLoss;
        }
    }

    @Unique
    private void vulkanmod$handleCameraSequenceDisconnect() {
        if (this.vulkanmod$disconnectingDevServer != null && this.vulkanmod$disconnectingDevServer.getRunningThread().isAlive()) {
            return;
        }
        if (!(this.screen instanceof TitleScreen)) {
            return;
        }

        int disconnectTicks = this.vulkanmod$getIntProperty(
                VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_DISCONNECT_TICKS_PROPERTY, 60);
        if (this.vulkanmod$devCameraSequenceExitTicks < disconnectTicks) {
            return;
        }

        Initializer.LOGGER.info("Dev camera sequence title screen reached after world disconnect; scheduling client stop");
        this.vulkanmod$devCameraSequenceExitState = VULKANMOD_DEV_CAMERA_SEQUENCE_EXIT_STOPPING;
        this.vulkanmod$devCameraSequenceExitTicks = 0;
    }

    @Unique
    private boolean vulkanmod$chunkBuildsIdle() {
        WorldRenderer worldRenderer = WorldRenderer.getInstance();
        if (worldRenderer == null) {
            return true;
        }

        TaskDispatcher taskDispatcher = worldRenderer.getTaskDispatcher();
        return taskDispatcher == null || !taskDispatcher.hasPendingWork();
    }

    @Unique
    private int vulkanmod$getIntProperty(String property, int defaultValue) {
        String value = System.getProperty(property, "").trim();
        if (value.isEmpty()) {
            return defaultValue;
        }

        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException exception) {
            Initializer.LOGGER.warn("Invalid integer value '{}' for {}, using {}", value, property, defaultValue);
            return defaultValue;
        }
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$logActiveScreenState(boolean renderLevel, CallbackInfo ci) {
        if (!this.vulkanmod$devFeaturesEnabled()) {
            return;
        }

        String currentScreenClass = this.screen == null ? "null" : this.screen.getClass().getName();
        boolean overlayPresent = this.overlay != null;

        if (!currentScreenClass.equals(this.vulkanmod$lastLoggedScreenClass)
                || overlayPresent != this.vulkanmod$lastLoggedOverlayPresent) {
            this.vulkanmod$lastLoggedScreenClass = currentScreenClass;
            this.vulkanmod$lastLoggedOverlayPresent = overlayPresent;
            Initializer.LOGGER.info("Active screen state screen={} overlay={}", currentScreenClass, overlayPresent);
        }

        if ((this.vulkanmod$devAutoLoadState == VULKANMOD_DEV_AUTOLOAD_REQUESTED
                || this.vulkanmod$devAutoLoadState == VULKANMOD_DEV_AUTOLOAD_LOADING)
                && !this.vulkanmod$devAutoLoadSuccessLogged
                && this.level != null
                && this.player != null) {
            this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_LOADED;
            this.vulkanmod$devAutoLoadSuccessLogged = true;
            Initializer.LOGGER.info("Dev auto-load world status requested={} actual={} loadSuccess=true shaderCameraHarness={}",
                    this.vulkanmod$devAutoLoadRequestedWorld == null || this.vulkanmod$devAutoLoadRequestedWorld.isEmpty()
                            ? "<auto>" : this.vulkanmod$devAutoLoadRequestedWorld,
                    this.vulkanmod$devAutoLoadActualWorld,
                    Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_PROPERTY));
        }

        if ((this.vulkanmod$devAutoLoadState == VULKANMOD_DEV_AUTOLOAD_REQUESTED
                || this.vulkanmod$devAutoLoadState == VULKANMOD_DEV_AUTOLOAD_LOADING)
                && !this.vulkanmod$devAutoLoadFailureLogged
                && this.screen instanceof DatapackLoadFailureScreen) {
            this.vulkanmod$devAutoLoadState = VULKANMOD_DEV_AUTOLOAD_FAILED;
            this.vulkanmod$devAutoLoadFailureLogged = true;
            Initializer.LOGGER.warn("Dev auto-load world status requested={} actual={} loadSuccess=false screen={} abortingDiagnosticRun=true",
                    this.vulkanmod$devAutoLoadRequestedWorld == null || this.vulkanmod$devAutoLoadRequestedWorld.isEmpty()
                            ? "<auto>" : this.vulkanmod$devAutoLoadRequestedWorld,
                    this.vulkanmod$devAutoLoadActualWorld,
                    currentScreenClass);
            ((Minecraft)(Object)this).stop();
        }
    }

    @Unique
    private String vulkanmod$findAutoLoadWorldId() {
        String requestedWorld = System.getProperty(VULKANMOD_DEV_AUTOLOAD_WORLD_PROPERTY, "").trim();
        if (!requestedWorld.isEmpty()) {
            Initializer.LOGGER.info("Dev auto-load world override {}={}", VULKANMOD_DEV_AUTOLOAD_WORLD_PROPERTY, requestedWorld);
            return requestedWorld;
        }

        for (int index = 0; index < VULKANMOD_DEV_WORLD_CANDIDATE_LIMIT; index++) {
            String candidate = index == 0 ? VULKANMOD_DEV_WORLD : VULKANMOD_DEV_WORLD + "_" + index;
            if (!this.levelSource.levelExists(candidate)) {
                return candidate;
            }

            try (LevelStorageSource.LevelStorageAccess ignored = this.levelSource.validateAndCreateAccess(candidate)) {
                return candidate;
            } catch (IOException | ContentValidationException exception) {
                Initializer.LOGGER.warn("Dev auto-load world {} is locked, trying next candidate", candidate);
            }
        }

        return null;
    }

    @Unique
    private boolean vulkanmod$devFeaturesEnabled() {
        if (!VULKANMOD_DEV_FEATURES_ENABLED) return false;
        boolean mutating = Boolean.getBoolean(VULKANMOD_DEV_CAMERA_SEQUENCE_PROPERTY)
                || Boolean.getBoolean(LifecycleValidationHarness.PROPERTY)
                || Boolean.getBoolean(LifecycleValidationHarness.DIMENSION_PROPERTY)
                || Boolean.getBoolean(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_PROPERTY)
                || Boolean.parseBoolean(System.getenv(VULKANMOD_DEV_AUTOOPEN_CREATIVE_INVENTORY_ENV));
        if (mutating && !Files.isRegularFile(Path.of(System.getProperty("vulkanmod.devWorldSnapshot", "missing"), "level.dat"))) {
            throw new IllegalStateException("Mutating DEV harness requires snapshot protection");
        }
        return true;
    }

    @Unique
    private boolean vulkanmod$isProtectedValidationWorld() {
        return VULKANMOD_VALIDATION_WORLD.equals(this.vulkanmod$devAutoLoadActualWorld)
                && VULKANMOD_VALIDATION_WORLD.equals(System.getProperty(VULKANMOD_DEV_AUTOLOAD_WORLD_PROPERTY, "").trim());
    }

    @Inject(method = "runTick", at = @At("TAIL"))
    private void vulkanmod$visualRecoveryCaptureReadiness(boolean renderLevel, CallbackInfo ci) {
        net.vulkanmod.dev.VisualRecoveryProbe.tick((Minecraft) (Object) this);
        net.vulkanmod.dev.TextureParityProbe.tick((Minecraft) (Object) this);
    }

    @Unique
    private void vulkanmod$configureValidationWorldSafety() {
        if (!this.vulkanmod$isProtectedValidationWorld()) return;
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.player == null) throw new IllegalStateException("Validation safety requires an integrated player");
        java.util.UUID playerId = this.player.getUUID();
        server.submit(() -> {
            ServerLevel world = server.overworld();
            server.getWorldData().setGameType(GameType.CREATIVE);
            server.setDifficulty(Difficulty.PEACEFUL, true);
            world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            ServerPlayer serverPlayer = server.getPlayerList().getPlayer(playerId);
            if (serverPlayer == null) throw new IllegalStateException("Validation player is not present on the integrated server");
            serverPlayer.setGameMode(GameType.CREATIVE);
            serverPlayer.getAbilities().invulnerable = true;
            serverPlayer.onUpdateAbilities();
            server.saveEverything(false, true, true);
            Initializer.LOGGER.info("VALIDATION_WORLD_SAFETY gamemode={} difficulty={} doMobSpawning={}",
                    server.getWorldData().getGameType(), world.getLevelData().getDifficulty(),
                    world.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
        }).join();
        this.player.getAbilities().mayfly = true;
        this.player.getAbilities().instabuild = true;
        this.player.getAbilities().invulnerable = true;
        this.player.onUpdateAbilities();
    }
    @Unique
    private void vulkanmod$cleanupValidationWorld() {
        if (!this.vulkanmod$isProtectedValidationWorld()) {
            throw new IllegalStateException("Validation cleanup is restricted to VulkanValidationWorld");
        }
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null) throw new IllegalStateException("Cleanup requires an integrated server");
        java.util.UUID playerId = this.player.getUUID();
        server.submit(() -> {
            ServerLevel world = server.overworld();
            int stoneCount = 0;
            boolean artificialWallIntact = true;
            for (int x = -308; x <= -302; x++) {
                for (int y = 70; y <= 80; y++) {
                    BlockPos pos = new BlockPos(x, y, 160);
                    var state = world.getBlockState(pos);
                    if (!state.is(Blocks.STONE) || world.getBlockEntity(pos) != null) {
                        artificialWallIntact = false;
                    } else {
                        stoneCount++;
                    }
                }
            }
            if (artificialWallIntact) {
                // Remove the exact artificial wall only; never overwrite a changed footprint.
                for (int x = -308; x <= -302; x++) {
                    for (int y = 70; y <= 80; y++) {
                        world.setBlock(new BlockPos(x, y, 160), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            } else {
                Initializer.LOGGER.info("DEV_WORLD_CLEANUP wallSkipped=true reason=footprint_not_exact stoneBlocks={}", stoneCount);
            }
            server.getWorldData().setGameType(GameType.CREATIVE);
            server.setDifficulty(Difficulty.PEACEFUL, true);
            world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(true, server);
            ServerPlayer serverPlayer = server.getPlayerList().getPlayer(playerId);
            if (serverPlayer == null) throw new IllegalStateException("Validation player is not present on the integrated server");
            serverPlayer.setGameMode(GameType.CREATIVE);
            serverPlayer.getAbilities().invulnerable = true;
            serverPlayer.onUpdateAbilities();
            server.saveEverything(false, true, true);
            Initializer.LOGGER.info("DEV_WORLD_CLEANUP persisted=true removedStone={} gameMode={} difficulty={} doMobSpawning={} lossless=false",
                    stoneCount, server.getWorldData().getGameType(), world.getLevelData().getDifficulty(),
                    world.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING));
        }).join();
    }

    @Unique
    private CameraStep[] vulkanmod$cameraSequenceSteps() {
        if (net.vulkanmod.dev.IceWaterProbe.ACTIVE) {
            if (net.vulkanmod.dev.IceWaterProbe.USERLIKE) {
                double x = net.vulkanmod.dev.IceWaterProbe.userLikeXOffset(this.vulkanmod$devCameraBaseX);
                double y = net.vulkanmod.dev.IceWaterProbe.userLikeYOffset(this.vulkanmod$devCameraBaseY);
                double z = net.vulkanmod.dev.IceWaterProbe.userLikeZOffset(this.vulkanmod$devCameraBaseZ);
                return new CameraStep[] {
                        new CameraStep("ice_userlike_high_shader_off_borders_off", 0, 45, x, y, z, 6000L, "clear"),
                        new CameraStep("ice_userlike_high_shader_on_borders_off", 0, 45, x, y, z, 6000L, "clear"),
                        new CameraStep("ice_userlike_high_shader_on_borders_on", 0, 45, x, y, z, 6000L, "clear"),
                        new CameraStep("ice_userlike_high_shader_off_borders_on", 0, 45, x, y, z, 6000L, "clear")
                };
            }
            double x=net.vulkanmod.dev.IceWaterProbe.xOffset(this.vulkanmod$devCameraBaseX);
            double y=net.vulkanmod.dev.IceWaterProbe.yOffset(this.vulkanmod$devCameraBaseY);
            double z=net.vulkanmod.dev.IceWaterProbe.zOffset(this.vulkanmod$devCameraBaseZ);
            if (net.vulkanmod.dev.IceWaterProbe.BORDER) {
                var steps = new java.util.ArrayList<CameraStep>();
                for (String caseName : new String[]{"a", "b", "c", "d"}) {
                    String prefix = "ice_case_" + caseName;
                    double caseX = net.vulkanmod.dev.IceWaterProbe.caseXOffset(prefix, this.vulkanmod$devCameraBaseX);
                    double caseZ = net.vulkanmod.dev.IceWaterProbe.caseZOffset(prefix, this.vulkanmod$devCameraBaseZ);
                    steps.add(new CameraStep(prefix + "_off",0,45,caseX,y+35,caseZ,6000L,"clear"));
                    steps.add(new CameraStep(prefix + "_on",0,45,caseX,y+35,caseZ,6000L,"clear"));
                }
                return steps.toArray(CameraStep[]::new);
            }
            var steps=new java.util.ArrayList<CameraStep>();
            if (Boolean.getBoolean("vulkanmod.devIceClose")) {
                for (String phase : new String[]{"baseline", "ice"}) {
                    steps.add(new CameraStep(phase + "_close", 0, 25, x, y + 3, z - 3, 6000L, "clear"));
                }
                steps.add(new CameraStep("removed_close", 0, 25, x, y + 3, z - 3, 6000L, "clear"));
                return steps.toArray(CameraStep[]::new);
            }
            for(String phase:new String[]{"baseline","ice"}) {
                for(int radius=0;radius<=3;radius++) steps.add(new CameraStep(phase+"_"+radius,0,60,x+radius*16,y+18,z-10,6000L,"clear"));
                steps.add(new CameraStep(phase+"_overview",0,45,x,y+90,z-90,6000L,"clear"));
            }
            steps.add(new CameraStep("removed_overview",0,45,x,y+90,z-90,6000L,"clear"));
            return steps.toArray(CameraStep[]::new);
        }
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if ("water_surface_natural".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("natural_surface",0,25,0,0,0,6000L,"clear"),
                new CameraStep("natural_shoreline",90,45,0,0,0,6000L,"clear"),
                new CameraStep("natural_distance",0,25,0,12,-12,6000L,"clear"),
                new CameraStep("natural_reverse",180,35,0,0,0,6000L,"clear")
            };
        }
        if ("water_surface_underwater".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("01_above_water",0,0,0,-1.30,22,6000L,"clear"),
                new CameraStep("02_surface_crossing",0,0,0,-1.67,22,6000L,"clear"),
                new CameraStep("03_underwater_1block_before",0,0,0,-2.67,22,6000L,"clear"),
                new CameraStep("04_underwater_deep_before",0,0,0,-7.67,22,6000L,"clear")
            };
        }
        if ("water_surface_fog".equals(kind)) {
            double surface = -1.661239973645;
            return new CameraStep[] {
                new CameraStep("01_above",0,0,0,surface+1,22,6000L,"clear"),
                new CameraStep("02_just_above",0,0,0,surface+.05,22,6000L,"clear"),
                new CameraStep("03_surface_intersection_before",0,0,0,surface,22,6000L,"clear"),
                new CameraStep("04_just_below_before",0,0,0,surface-.05,22,6000L,"clear"),
                new CameraStep("05_underwater_1block_before",0,0,0,surface-1,22,6000L,"clear"),
                new CameraStep("06_underwater_deep_before",0,0,0,surface-5,22,6000L,"clear")
            };
        }
        if ("water_surface_fog_crossing".equals(kind)) {
            double[] offsets = {.30,.20,.10,.05,0,-.05,-.10,-.20,-.30};
            CameraStep[] steps = new CameraStep[offsets.length];
            for (int i=0;i<offsets.length;i++) steps[i]=new CameraStep("crossing_"+i,0,0,0,
                    -1.661239973645+offsets[i],22,6000L,"clear");
            return steps;
        }
        if ("water_surface_absorption_crossing".equals(kind)) {
            double[] offsets = {.20,.10,.05,.02,.01,0,-.01,-.02,-.05,-.10,-.20};
            CameraStep[] steps = new CameraStep[offsets.length];
            for (int i=0;i<offsets.length;i++) steps[i]=new CameraStep("crossing_"+i,0,0,0,
                    -1.661239973645+offsets[i],22,6000L,"clear");
            return steps;
        }
        if ("water_surface_stage_sweep".equals(kind)) {
            double[] offsets = {.10,.05,.02,.01,0,-.01,-.02,-.05,-.10};
            CameraStep[] steps = new CameraStep[offsets.length];
            for (int i=0;i<offsets.length;i++) steps[i]=new CameraStep("sweep_"+i,0,0,0,
                    -1.661239973645+offsets[i],22,6000L,"clear");
            return steps;
        }
        if ("water_surface_iris_parity".equals(kind)) {
            return new CameraStep[]{
                    new CameraStep("point_above",0,0,0,-1.661239973645,22,6000L,"clear"),
                    new CameraStep("point_below",0,0,0,-1.671239973645,22,6000L,"clear"),
                    new CameraStep("point_deeper",0,0,0,-1.761239973645,22,6000L,"clear")};
        }
        if ("water_surface_gpu_cost".equals(kind)) {
            return new CameraStep[]{new CameraStep("gpu_profile",0,15,0,-1.20,22,6000L,"clear")};
        }
        if ("water_surface_absorption_point".equals(kind)) {
            // Same wall point (-313.439365223,90.931845482,180.000154025) at pixel (427,350).
            // Angles use the measured above/below-water projection, including Minecraft's FOV change.
            return new CameraStep[] {
                new CameraStep("point_above",-.0171569655f,.45751289f,0,-1.651239973645,22,6000L,"clear"),
                new CameraStep("point_below",.00135693f,3.84935322f,0,-1.671239973645,22,6000L,"clear")
            };
        }
        if ("water_surface_split_deep".equals(kind)) {
            // Distinct from SURFACE_PIXEL: aim at submerged stone near (-313.4394,88.7224,180).
            return new CameraStep[] {
                new CameraStep("above_wall",-.0285f,17.131272f,0,-1.651239973645,22,6000L,"clear"),
                new CameraStep("deep_wall",0,0,0,-6.661239973645,22,6000L,"clear")
            };
        }
        if ("water_surface_normal_sides".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("point_above",-.0171569655f,.45751289f,0,-1.651239973645,22,6000L,"clear"),
                new CameraStep("point_below",.00135693f,3.84935322f,0,-1.671239973645,22,6000L,"clear"),
                new CameraStep("deep_up",0,-25,0,-6.661239973645,22,6000L,"clear")
            };
        }
        if ("water_surface_draw_trace".equals(kind)) {
            java.util.List<CameraStep> steps = new java.util.ArrayList<>();
            steps.add(new CameraStep("point_above",-.0171569655f,.45751289f,0,-1.651239973645,22,6000L,"clear"));
            steps.add(new CameraStep("point_below",.00135693f,3.84935322f,0,-1.671239973645,22,6000L,"clear"));
            double[] offsets = {.10,.05,.02,.01,0,-.01,-.02,-.05,-.10};
            for (int i = 0; i < offsets.length; i++) steps.add(new CameraStep("sweep_" + i,0,0,0,
                    -1.661239973645 + offsets[i],22,6000L,"clear"));
            steps.add(new CameraStep("deep_1",0,0,0,-2.661239973645,22,6000L,"clear"));
            steps.add(new CameraStep("deep_5",0,0,0,-6.661239973645,22,6000L,"clear"));
            return steps.toArray(CameraStep[]::new);
        }
        if ("water_surface_crossing".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("07_surface_transition_above",0,0,0,-1.50,22,6000L,"clear"),
                new CameraStep("crossing_01",0,0,0,-1.55,22,6000L,"clear"),
                new CameraStep("crossing_02",0,0,0,-1.60,22,6000L,"clear"),
                new CameraStep("crossing_03",0,0,0,-1.65,22,6000L,"clear"),
                new CameraStep("08_surface_transition_intersect",0,0,0,-1.67,22,6000L,"clear"),
                new CameraStep("crossing_04",0,0,0,-1.70,22,6000L,"clear"),
                new CameraStep("crossing_05",0,0,0,-1.75,22,6000L,"clear"),
                new CameraStep("09_surface_transition_below",0,0,0,-1.80,22,6000L,"clear")
            };
        }
        if (net.vulkanmod.dev.PerformanceProbe.ENABLED) {
            String scene=net.vulkanmod.dev.PerformanceScene.scene();
            String dimension=scene.equals("nether")?"minecraft:the_nether":scene.equals("end")?"minecraft:the_end":"minecraft:overworld";
            double x=0,y=scene.equals("open")?12:0,z=0;
            if(scene.equals("entities") || scene.equals("water")) {x=-400-this.vulkanmod$devCameraBaseX;y=113-this.vulkanmod$devCameraBaseY;z=140-this.vulkanmod$devCameraBaseZ;}
            boolean reverse=Boolean.getBoolean("vulkanmod.performance.reverse");
            return new CameraStep[]{new CameraStep(scene+(reverse?"_on":"_off"),0,scene.equals("water")?35:15,x,y,z,6000L,"clear",dimension),
                    new CameraStep(scene+(reverse?"_off":"_on"),0,scene.equals("water")?35:15,x,y,z,6000L,"clear",dimension)};
        }
        if (net.vulkanmod.dev.GuiFinalAudit.active()) {
            var steps=new java.util.ArrayList<CameraStep>();
            if (Boolean.getBoolean("vulkanmod.devDimensionGui")) {
                int index = 0;
                for (String dimension : new String[]{"overworld", "the_nether", "the_end"}) {
                    String label = new String[]{"overworld", "nether", "end"}[index];
                    var target = this.vulkanmod$dimensionTarget("minecraft:" + dimension);
                    double x = target.x() - this.vulkanmod$devCameraBaseX;
                    double y = target.y() - this.vulkanmod$devCameraBaseY;
                    double z = target.z() - this.vulkanmod$devCameraBaseZ;
                    steps.add(new CameraStep("world_" + label, 0, 15, x, y, z, 6000L, "clear", "minecraft:" + dimension));
                    steps.add(new CameraStep(String.format("%02d_gui_%s", 7 + index, label), 0, 15, x, y, z, 6000L, "clear"));
                    steps.add(new CameraStep(String.format("%02d_pause_%s", 10 + index, label), 0, 15, x, y, z, 6000L, "clear"));
                    index++;
                }
                steps.add(new CameraStep("return_overworld", 0, 15, 0, 0, 0, 6000L, "clear", "minecraft:overworld"));
                return steps.toArray(CameraStep[]::new);
            }
            if(Boolean.getBoolean("vulkanmod.devGuiPauseFrames")){
                for(String name:new String[]{"world","04_pause","final_world"})steps.add(new CameraStep(name,0,15,0,12,0,6000L,"clear"));
                return steps.toArray(CameraStep[]::new);
            }
            if(Boolean.getBoolean("vulkanmod.devGuiTooltip")){
                for(String name:new String[]{"world","creative_tooltip","stock_creative_tooltip","on_return_creative_tooltip","final_world"})
                    steps.add(new CameraStep(name,0,15,0,12,0,6000L,"clear"));
                return steps.toArray(CameraStep[]::new);
            }
            for(String name:new String[]{"01_world","02_creative","world_after_creative","03_chat","04_pause","paused_1","paused_2","paused_3","05_options","06_container","stock_world","stock_creative","stock_chat","stock_pause","stock_options","on_return_creative","on_return_world","pause_resize"})
                steps.add(new CameraStep(name,0,15,0,12,0,6000L,"clear"));
            for(int i=1;i<=10;i++)for(String size:new String[]{"small","restore"})steps.add(new CameraStep("resize_"+i+"_"+size,0,15,0,12,0,6000L,"clear"));
            steps.add(new CameraStep("final_world",0,15,0,12,0,6000L,"clear"));
            return steps.toArray(CameraStep[]::new);
        }
        if (kind.startsWith("plant_lighting")) {
            var steps = new java.util.ArrayList<CameraStep>();
            double cx = Math.floor(this.vulkanmod$devCameraBaseX) + .5 - this.vulkanmod$devCameraBaseX;
            double cy = Math.floor(this.vulkanmod$devCameraBaseY) - this.vulkanmod$devCameraBaseY;
            double cz = Math.floor(this.vulkanmod$devCameraBaseZ) + 8.5 - this.vulkanmod$devCameraBaseZ;
            String angles = System.getProperty("vulkanmod.dev.debugPlantAngles", "0,180,90,45,135,225,270,315");
            double radius = Double.parseDouble(System.getProperty("vulkanmod.dev.debugPlantRadius", "10"));
            float pitch = Float.parseFloat(System.getProperty("vulkanmod.dev.debugPlantPitch", "8"));
            if ("dripstone".equalsIgnoreCase(System.getProperty("vulkanmod.dev.debugPlantFocus", ""))) {
                // The cutout fixture places pointed dripstone at cx + 11. Keep the
                // default shared plant overview unchanged, but allow a true isolated
                // all-angle capture of the crossed-plane model.
                cx += 11.0;
            }
            if (kind.equals("plant_lighting_invariance")) {
                double x = cx + radius / Math.sqrt(2.0), z = cz - radius / Math.sqrt(2.0);
                for (int yaw : new int[] {0, 90, 180, 270})
                    steps.add(new CameraStep("yaw"+yaw,yaw,8,x,cy,z,6000L,"clear"));
                for (int p : new int[] {-30, 0, 30})
                    steps.add(new CameraStep("pitch"+p,45,p,x,cy,z,6000L,"clear"));
                return steps.toArray(CameraStep[]::new);
            }
            for (String angleText : angles.split(",")) {
                int yaw = Integer.parseInt(angleText.trim());
                double angle = Math.toRadians(yaw);
                steps.add(new CameraStep("yaw"+yaw,yaw,pitch,cx+radius*Math.sin(angle),cy,cz-radius*Math.cos(angle),6000L,"clear"));
            }
            return steps.toArray(CameraStep[]::new);
        }
        if ("water_surface_dark_stripe_invariance".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("yaw0",0,35,30,3,4,6000L,"clear"),
                new CameraStep("yaw45",45,35,30,3,4,6000L,"clear"),
                new CameraStep("yaw90",90,35,30,3,4,6000L,"clear"),
                new CameraStep("yaw180",180,35,30,3,4,6000L,"clear"),
                new CameraStep("pitch_minus30",0,-30,30,3,4,6000L,"clear"),
                new CameraStep("pitch0",0,0,30,3,4,6000L,"clear"),
                new CameraStep("pitch_plus30",0,30,30,3,4,6000L,"clear")
            };
        }
        if ("water_surface_dark_stripe".equals(kind)) {
            // Reuse the archived dry-floor fixture without changing its water setup.
            return new CameraStep[] {
                new CameraStep("baseline",0,35,30,3,4,6000L,"clear"),
                new CameraStep("yaw_minus15",-15,35,30,3,4,6000L,"clear"),
                new CameraStep("yaw_plus15",15,35,30,3,4,6000L,"clear"),
                new CameraStep("pitch_minus15",0,20,30,3,4,6000L,"clear"),
                new CameraStep("pitch_plus15",0,50,30,3,4,6000L,"clear")
            };
        }
        if ("water_surface_dynamic".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("05_water_dynamic_before",0,35,30,3,4,6000L,"clear"),
                new CameraStep("06_water_dynamic_after_place",0,35,30,3,4,6000L,"clear"),
                new CameraStep("07_water_dynamic_flow",0,35,30,3,4,6000L,"clear"),
                new CameraStep("08_water_dynamic_removed",0,35,30,3,4,6000L,"clear")
            };
        }
        if ("water_surface".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("01_water_surface_before",0,22,0,2,0,6000L,"clear"),
                new CameraStep("02_water_shoreline_before",0,55,-13,1,5,6000L,"clear"),
                new CameraStep("03_water_distance_before",0,18,0,6,-15,6000L,"clear"),
                new CameraStep("04_waterlogged_before",0,45,-2,2,9,6000L,"clear"),
                new CameraStep("10_underwater_surface",0,0,0,-1.67,22,6000L,"clear"),
                new CameraStep("11_underwater_1block",0,0,0,-2.67,22,6000L,"clear"),
                new CameraStep("12_underwater_deep",0,0,0,-7.67,22,6000L,"clear")
            };
        }
        if ("sky_celestial_stock".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("control_on_before", 0, 15, 0, 0, 0, 6000L, "clear"),
                new CameraStep("11_stock_world", 0, 15, 0, 0, 0, 6000L, "clear"),
                new CameraStep("stock_sun", 0, -90, 0, 200, 0, 6000L, "clear"),
                new CameraStep("stock_moon", 0, -90, 0, 200, 0, 18000L, "clear"),
                new CameraStep("control_on_after", 0, 15, 0, 0, 0, 6000L, "clear")
            };
        }
        if ("sky_celestial_world".equals(kind)) {
            return new CameraStep[] {new CameraStep("world_ray_visual", 0, 0, 0, 1000, 0, 6000L, "clear")};
        }
        if ("sky_celestial_ray".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("ray_pitch0", 0, 0, 0, 1000, 0, 6000L, "clear"),
                new CameraStep("ray_pitch_minus30", 0, -30, 0, 1000, 0, 6000L, "clear"),
                new CameraStep("ray_pitch_plus30", 0, 30, 0, 1000, 0, 6000L, "clear")
            };
        }
        if ("sky_celestial_objects".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("09_sun_noon", 0, -50, 0, 200, 0, 6000L, "clear"),
                new CameraStep("10_sun_sunset", 82, -9.4f, 0, 200, 0, 12000L, "clear"),
                new CameraStep("11_moon_midnight", 0, -50, 0, 200, 0, 18000L, "clear"),
                new CameraStep("12_moon_angle", 20, -40, 0, 200, 0, 18000L, "clear"),
                new CameraStep("sun_yaw", 20, -40, 0, 200, 0, 6000L, "clear"),
                new CameraStep("sun_movement", 0, -50, 40, 240, 20, 6000L, "clear")
            };
        }
        if ("sky_celestial".equals(kind)) {
            return new CameraStep[] {
                new CameraStep("01_sky_noon_before", 0, 0, 0, 200, 0, 6000L, "clear"),
                new CameraStep("02_sky_sunset_before", 90, 0, 0, 200, 0, 12000L, "clear"),
                new CameraStep("03_sky_midnight_before", 0, 0, 0, 200, 0, 18000L, "clear"),
                new CameraStep("sky_sunrise", 270, 0, 0, 200, 0, 0L, "clear"),
                new CameraStep("sky_pitch_minus30", 0, -30, 0, 200, 0, 6000L, "clear"),
                new CameraStep("sky_pitch_plus30", 0, 30, 0, 200, 0, 6000L, "clear")
            };
        }
        if ("shadow_receiver_regression".equals(kind)) {
            java.util.List<CameraStep> steps = new java.util.ArrayList<>();
            for (String name : new String[] {"control_on_before", "11_stock_world", "control_on_after"})
                steps.add(new CameraStep(name, 0, 15, 0, 0, 0, 6000L, "clear"));
            steps.add(new CameraStep("rain_regression", 90, 15, 0, 0, 0, 6000L, "rain"));
            for (int cycle = 1; cycle <= 10; cycle++) {
                steps.add(new CameraStep("shadow_resize_" + cycle + "_small", 0, 15, 0, 0, 0, 6000L, "clear"));
                steps.add(new CameraStep("shadow_resize_" + cycle + "_restore", 0, 15, 0, 0, 0, 6000L, "clear"));
            }
            return steps.toArray(new CameraStep[0]);
        }
        if ("shadow_receiver_sweep".equals(kind) || "shadow_receiver_scene".equals(kind)) {
            java.util.List<CameraStep> steps = new java.util.ArrayList<>();
            if ("shadow_receiver_sweep".equals(kind)) {
                for (int yaw = 0; yaw < 360; yaw += 45) {
                    for (int pitch : new int[] {-45, 0, 45}) {
                        steps.add(new CameraStep("day_y0_yaw" + yaw + "_pitch" + pitch, yaw, pitch, 0, 0, 0, 6000L, "clear"));
                    }
                }
                for (int pitch : new int[] {-60, -30, -15, 15, 30, 60}) {
                    steps.add(new CameraStep("day_y0_yaw0_pitch" + pitch, 0, pitch, 0, 0, 0, 6000L, "clear"));
                }
                for (int height : new int[] {20, 40}) {
                    for (int yaw : new int[] {0, 90, 180, 270}) {
                        for (int pitch : new int[] {-15, 30}) {
                            steps.add(new CameraStep("day_y" + height + "_yaw" + yaw + "_pitch" + pitch,
                                    yaw, pitch, 0, height, 0, 6000L, "clear"));
                        }
                    }
                }
                for (String lighting : new String[] {"sunset", "night", "rain"}) {
                    long time = "sunset".equals(lighting) ? 12000L : "night".equals(lighting) ? 18000L : 6000L;
                    for (int yaw : new int[] {0, 90, 180, 270}) {
                        steps.add(new CameraStep(lighting + "_y0_yaw" + yaw + "_pitch15", yaw, 15,
                                0, 0, 0, time, "rain".equals(lighting) ? "rain" : "clear"));
                    }
                }
            }
            steps.add(new CameraStep("shadow_scene_normal", 0, 35, 0, 30, 0, 6000L, "clear"));
            if (Boolean.getBoolean("vulkanmod.dev.debugShadowProbeSingleFrame")) return steps.toArray(new CameraStep[0]);
            for (int yaw : new int[] {0, 90, 180, 270}) {
                steps.add(new CameraStep("shadow_scene_yaw" + yaw, yaw, 0, 0, 30, 0, 6000L, "clear"));
            }
            for (int pitch : new int[] {-30, 0, 30}) {
                steps.add(new CameraStep("shadow_scene_pitch" + pitch, 0, pitch, 0, 30, 0, 6000L, "clear"));
            }
            steps.add(new CameraStep("shadow_scene_cube", 0, 30, -10, 22, 0, 6000L, "clear"));
            steps.add(new CameraStep("shadow_scene_tree", 0, 25, 8, 24, 0, 6000L, "clear"));
            steps.add(new CameraStep("shadow_scene_side", 90, 25, 25, 25, 16, 6000L, "clear"));
            return steps.toArray(new CameraStep[0]);
        }
        if ("world_cleanup".equals(kind) || "world_cleanup_verify".equals(kind)) {
            return new CameraStep[] { new CameraStep("cleanup_world", 0, -10, 0, -25, 0, -1L, "") };
        }
        if ("shadow_band_sweep".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("yaw0_up", 0, -30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw0_level", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw0_down", 0, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw90_level", 90, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw90_down", 90, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw180_level", 180, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw180_down", 180, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw270_down", 270, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("ground_yaw0", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("ground_yaw90", 90, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("ground_yaw180", 180, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("sunset_yaw0", 0, 10, 0, 0, 0, 12000L, "clear")
            };
        }
        if ("cloud_final_probe".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("foreground", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("landmark_ground", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("landmark_plus40", 0, 0, 0, 40, 0, 6000L, "clear"),
                    new CameraStep("landmark_plus100", 0, 0, 0, 100, 0, 6000L, "clear")
            };
        }
        if ("cloud_binary".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("04_solid_occlusion", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("05_leaf_occlusion", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("06_open_sky", 0, -10, 0, -25, 0, 6000L, "clear")
            };
        }
        if ("cloud_direction_acceptance".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("01_direction_pitch_minus30", 0, -30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("02_direction_pitch_0", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("03_direction_pitch_plus30", 0, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("04_solid_occlusion", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("05_leaf_occlusion", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("06_open_sky", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("07_y_ground", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("08_y_plus40", 0, 0, 0, 40, 0, 6000L, "clear"),
                    new CameraStep("09_y_plus100", 0, 0, 0, 100, 0, 6000L, "clear"),
                    new CameraStep("10_hand_regression", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("far_occlusion", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("control_on_before", 0, 15, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("11_stock_world", 0, 15, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("control_on_after", 0, 15, 0, 0, 0, 6000L, "clear")
            };
        }
        if ("cloud_direction_numeric".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("pitch_minus30", 0, -30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("pitch_0", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("pitch_plus30", 0, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw90", 90, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw180", 180, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("yaw270", 270, 0, 0, 0, 0, 6000L, "clear")
            };
        }
        if ("cloud_occlusion_probe".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("foreground_probe", 0, -10, 0, -25, 0, 6000L, "clear")
            };
        }
        if ("cloud_homogeneous".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("02_candidate_pitch_minus30", 0, -30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("03_candidate_pitch_0", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("04_candidate_pitch_plus30", 0, 30, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("05_candidate_yaw90", 90, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("candidate_yaw180", 180, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("candidate_yaw270", 270, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("06_y_ground", 0, 0, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("07_y_plus40", 0, 0, 0, 40, 0, 6000L, "clear"),
                    new CameraStep("08_y_plus100", 0, 0, 0, 100, 0, 6000L, "clear"),
                    new CameraStep("09_foreground_occlusion", 0, -10, 0, -25, 0, 6000L, "clear"),
                    new CameraStep("10_far_occlusion", 0, 0, 0, 0, 0, 6000L, "clear")
            };
        }
        if ("cloud_control".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("control_on_before", 0, 15, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("11_stock_world", 0, 15, 0, 0, 0, 6000L, "clear"),
                    new CameraStep("control_on_after", 0, 15, 0, 0, 0, 6000L, "clear")
            };
        }
        if ("translation".equals(kind) || "entity".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("center", 0.0F, 0.0F, 0.0, 0.0, 0.0),
                    new CameraStep("plus_x", 0.0F, 0.0F, 2.0, 0.0, 0.0),
                    new CameraStep("minus_x", 0.0F, 0.0F, -2.0, 0.0, 0.0)
            };
        }
        if ("entity_occlusion".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("entity_occlusion", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("entity_shadow_control".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("entity_shadow_front", 0.0F, 0.0F, 0.0, 0.0, -5.0, 6000L, "clear"),
                    new CameraStep("entity_shadow_diagonal", -25.0F, 4.0F, -5.0, 0.0, -3.0, 6000L, "clear"),
                    new CameraStep("entity_shadow_wall_side", -38.0F, 4.0F, -5.0, 0.0, -3.0, 6000L, "clear")
            };
        }
        if ("sky".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("sky_day", 0.0F, -35.0F, 0.0, 96.0, 0.0, 1000L, "clear"),
                    new CameraStep("sky_sunset", 0.0F, -20.0F, 0.0, 96.0, 0.0, 12000L, "clear"),
                    new CameraStep("sky_night", 0.0F, -35.0F, 0.0, 96.0, 0.0, 18000L, "clear")
            };
        }
        if ("celestial".equals(kind) || "sun_moon".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("sun_noon", 0.0F, -90.0F, 0.0, 96.0, 0.0, 6000L, "clear"),
                    new CameraStep("moon_midnight", 0.0F, -90.0F, 0.0, 96.0, 0.0, 18000L, "clear")
            };
        }
        if ("rain_world_lock".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("01_rain_yaw0", 0, 0, 0, 96, 0, 6000L, "rain"),
                    new CameraStep("02_rain_yaw90", 90, 0, 0, 96, 0, 6000L, "rain"),
                    new CameraStep("03_rain_yaw180", 180, 0, 0, 96, 0, 6000L, "rain"),
                    new CameraStep("04_rain_yaw270", 270, 0, 0, 96, 0, 6000L, "rain"),
                    new CameraStep("05_rain_pitchup", 0, -30, 0, 96, 0, 6000L, "rain"),
                    new CameraStep("06_rain_pitchdown", 0, 30, 0, 96, 0, 6000L, "rain")
            };
        }
        if ("weather".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("weather_clear", 0.0F, -25.0F, 0.0, 96.0, 0.0, 6000L, "clear"),
                    new CameraStep("weather_rain", 0.0F, -25.0F, 0.0, 96.0, 0.0, 6000L, "rain"),
                    new CameraStep("weather_thunder", 0.0F, -25.0F, 0.0, 96.0, 0.0, 6000L, "thunder")
            };
        }
        if ("block_entities".equals(kind) || "block_entity".equals(kind) || "beacon".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("block_entities", 0.0F, 24.0F, 0.0, 3.0, 0.0, 6000L, "clear"),
                    new CameraStep("beacon_beam", 0.0F, -18.0F, 0.0, 3.0, 0.0, 6000L, "clear")
            };
        }
        if ("create_waterwheel_cull".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("create_front", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("create_back", 180.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("create_left", 90.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("create_right", 270.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("create_above", 0.0F, -60.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("dimension".equals(kind) || "dimensions".equals(kind) || "dimension_switch".equals(kind)) {
            if (Boolean.getBoolean("vulkanmod.devClosureDimensions")) {
                var steps = new java.util.ArrayList<CameraStep>();
                for (String dimension : new String[]{"overworld","the_nether","the_end"}) {
                    for (int[] angles : new int[][]{{0,0},{90,0},{180,0},{0,-30},{0,30}}) {
                        steps.add(new CameraStep(dimension+"_yaw"+angles[0]+"_pitch"+angles[1],
                                angles[0],angles[1],0,0,0,6000L,"clear","minecraft:"+dimension));
                    }
                }
                return steps.toArray(CameraStep[]::new);
            }
            return new CameraStep[] {
                    new CameraStep("dimension_overworld_initial", 0.0F, 15.0F,
                            0.0, 0.0, 0.0, 6000L, "clear", "minecraft:overworld"),
                    new CameraStep("dimension_nether", 0.0F, 15.0F,
                            0.0, 0.0, 0.0, 6000L, "clear", "minecraft:the_nether"),
                    new CameraStep("dimension_overworld_return_1", 0.0F, 15.0F,
                            0.0, 0.0, 0.0, 6000L, "clear", "minecraft:overworld"),
                    new CameraStep("dimension_end", 0.0F, 15.0F,
                            0.0, 0.0, 0.0, 6000L, "clear", "minecraft:the_end"),
                    new CameraStep("dimension_overworld_return_2", 0.0F, 15.0F,
                            0.0, 0.0, 0.0, 6000L, "clear", "minecraft:overworld")
            };
        }
        if ("cloud_pitch".equals(kind) || "pitch".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("pitch_minus_60", 0.0F, -60.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("pitch_minus_30", 0.0F, -30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("pitch_0", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("pitch_plus_30", 0.0F, 30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("pitch_plus_60", 0.0F, 60.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("cloud_basis".equals(kind) || "cloud_baseline".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("01_pitch_minus30", 0.0F, -30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("02_pitch_0", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("03_pitch_plus30", 0.0F, 30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("04_yaw90", 90.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("05_yaw180", 180.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("06_yaw270", 270.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("cloud_pitch_single".equals(kind) || "pitch_single".equals(kind)) {
            float yaw = Float.parseFloat(System.getProperty("vulkanmod.dev.debugCameraYaw", "0"));
            float pitch = Float.parseFloat(System.getProperty("vulkanmod.dev.debugCameraPitch", "0"));
            return new CameraStep[] {
                    new CameraStep("pitch_single", yaw, pitch, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("cloud_single".equals(kind) || "single".equals(kind)) {
            String name = System.getProperty("vulkanmod.dev.debugCameraStepName", "cloud_single");
            float yaw = Float.parseFloat(System.getProperty("vulkanmod.dev.debugCameraYaw", "0"));
            float pitch = Float.parseFloat(System.getProperty("vulkanmod.dev.debugCameraPitch", "0"));
            double xOffset = Double.parseDouble(System.getProperty("vulkanmod.dev.debugCameraXOffset", "0"));
            double yOffset = Double.parseDouble(System.getProperty("vulkanmod.dev.debugCameraYOffset", "0"));
            double zOffset = Double.parseDouble(System.getProperty("vulkanmod.dev.debugCameraZOffset", "0"));
            long dayTime = Long.getLong(VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY, 6000L);
            String weather = System.getProperty("vulkanmod.dev.debugCameraWeather", "clear").trim();
            return new CameraStep[] {
                    new CameraStep(name, yaw, pitch, xOffset, yOffset, zOffset, dayTime, weather)
            };
        }
        if ("cloud_y_fixed_point".equals(kind) || "cloud_fixed_point".equals(kind)) {
            long dayTime = Long.getLong(VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY, 6000L);
            String weather = System.getProperty("vulkanmod.dev.debugCameraWeather", "clear").trim();
            return new CameraStep[] {
                    new CameraStep("01_cloud_y_ground", 90.0F, -30.0F, 0.0, 0.0, 0.0, dayTime, weather),
                    new CameraStep("02_cloud_y_plus40", 90.0F, -30.0F, 0.0, 40.0, 0.0, dayTime, weather),
                    new CameraStep("03_cloud_y_plus100", 90.0F, -30.0F, 0.0, 100.0, 0.0, dayTime, weather)
            };
        }
        if ("cloud_occlusion".equals(kind) || "occlusion".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("cloud_occlusion", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("cloud_distance_altitude".equals(kind) || "cloud_distance".equals(kind)
                || "cloud_altitude".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("01_y_ground", 90.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("02_y_plus40", 90.0F, 0.0F, 0.0, 40.0, 0.0, 6000L, "clear"),
                    new CameraStep("03_y_plus100", 90.0F, 0.0F, 0.0, 100.0, 0.0, 6000L, "clear"),
                    new CameraStep("04_near_terrain", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("05_far_terrain", 90.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("06_open_sky", 90.0F, -30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("07_pitch_minus30", 0.0F, -30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("08_pitch_0", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("09_pitch_plus30", 0.0F, 30.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("10_hand_regression", 0.0F, 0.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("water".equals(kind) || "shoreline".equals(kind) || "underwater".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("open_water_surface", 0.0F, 18.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("shoreline", 0.0F, 26.0F, -5.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("shallow_water", 0.0F, 48.0F, -2.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("looking_down_into_water", 0.0F, 68.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("underwater", 0.0F, 0.0F, 0.0, -2.0, 8.0, 6000L, "clear"),
                    new CameraStep("water_with_nearby_blocks", 25.0F, 20.0F, 0.0, 0.0, 0.0, 6000L, "clear")
            };
        }
        if ("lighting_floor".equals(kind) || "floor".equals(kind) || "lighting_materials".equals(kind)) {
            long dayTime = Long.getLong(VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY, 6000L);
            return new CameraStep[] {
                    new CameraStep("lighting_floor", 0.0F, 65.0F, 0.0, 0.0, 0.0, dayTime, "clear")
            };
        }
        if ("lighting_wall".equals(kind) || "wall".equals(kind)) {
            long dayTime = Long.getLong(VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY, 6000L);
            return new CameraStep[] {
                    new CameraStep("lighting_wall", 0.0F, 0.0F, 0.0, 0.0, 0.0, dayTime, "clear")
            };
        }
        if ("terrain".equals(kind) || "shadow".equals(kind)) {
            long dayTime = Long.getLong(VULKANMOD_DEV_CAMERA_SEQUENCE_TIME_PROPERTY, 6000L);
            return new CameraStep[] {
                    new CameraStep("terrain_down", 0.0F, 35.0F, 0.0, 0.0, 0.0, dayTime, "clear")
            };
        }
        if ("terrain_time".equals(kind) || "lighting_time".equals(kind)) {
            return new CameraStep[] {
                    new CameraStep("time_1000", 0.0F, 35.0F, 0.0, 0.0, 0.0, 1000L, "clear"),
                    new CameraStep("time_6000", 0.0F, 35.0F, 0.0, 0.0, 0.0, 6000L, "clear"),
                    new CameraStep("time_11000", 0.0F, 35.0F, 0.0, 0.0, 0.0, 11000L, "clear"),
                    new CameraStep("time_13000", 0.0F, 35.0F, 0.0, 0.0, 0.0, 13000L, "clear")
            };
        }
        return new CameraStep[] {
                new CameraStep("yaw_0", 0.0F, 0.0F, 0.0, 0.0, 0.0),
                new CameraStep("yaw_90", 90.0F, 0.0F, 0.0, 0.0, 0.0),
                new CameraStep("yaw_180", 180.0F, 0.0F, 0.0, 0.0, 0.0),
                new CameraStep("yaw_270", 270.0F, 0.0F, 0.0, 0.0, 0.0)
        };
    }

    @Unique
    private int vulkanmod$cameraSequenceSettleTicks() {
        String override = System.getProperty("vulkanmod.dev.debugCameraSequenceSettleTicks", "").trim();
        if (!override.isEmpty()) {
            return this.vulkanmod$getIntProperty("vulkanmod.dev.debugCameraSequenceSettleTicks", 8);
        }
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if ("cloud_occlusion".equals(kind) || "occlusion".equals(kind)) {
            return 24;
        }
        if ("lighting_wall".equals(kind) || "wall".equals(kind)
                || "lighting_floor".equals(kind) || "floor".equals(kind) || "lighting_materials".equals(kind)
                || "block_entities".equals(kind) || "block_entity".equals(kind) || "beacon".equals(kind)
                || "dimension".equals(kind) || "dimensions".equals(kind) || "dimension_switch".equals(kind)) {
            return 32;
        }
        if ("weather".equals(kind)) {
            return 64;
        }
        return VULKANMOD_DEV_CAMERA_SEQUENCE_SETTLE_TICKS;
    }

    @Unique
    private int vulkanmod$cameraSequenceCaptureDelayTicks() {
        return Math.max(1, Integer.getInteger(VULKANMOD_DEV_CAMERA_SEQUENCE_CAPTURE_DELAY_TICKS_PROPERTY, 2));
    }

    @Unique
    private int vulkanmod$cameraSequenceInitialDelayTicks() {
        String override = System.getProperty("vulkanmod.dev.debugCameraSequenceInitialDelayTicks", "").trim();
        if (!override.isEmpty()) {
            return this.vulkanmod$getIntProperty("vulkanmod.dev.debugCameraSequenceInitialDelayTicks", 80);
        }
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if ("cloud_occlusion".equals(kind) || "occlusion".equals(kind)) {
            return 24;
        }
        if ("lighting_wall".equals(kind) || "wall".equals(kind)
                || "lighting_floor".equals(kind) || "floor".equals(kind) || "lighting_materials".equals(kind)
                || "block_entities".equals(kind) || "block_entity".equals(kind) || "beacon".equals(kind)
                || "dimension".equals(kind) || "dimensions".equals(kind) || "dimension_switch".equals(kind)) {
            return 24;
        }
        if ("weather".equals(kind)) {
            return 48;
        }
        return VULKANMOD_DEV_CAMERA_SEQUENCE_INITIAL_DELAY_TICKS;
    }

    @Unique
    private void vulkanmod$requestCameraSequenceEntity() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"entity".equals(kind)
                && !"entity_occlusion".equals(kind)
                && !"entity_shadow_control".equals(kind)
                || this.vulkanmod$devCameraSequenceEntityRequested) {
            return;
        }

        this.vulkanmod$devCameraSequenceEntityRequested = true;
        double x = this.vulkanmod$devCameraBaseX;
        double y = this.vulkanmod$devCameraBaseY;
        double z = this.vulkanmod$devCameraBaseZ + ("entity_occlusion".equals(kind) ? 8.0 : 0.5);
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev camera sequence could not spawn stationary armor stand server={} level={}",
                    server != null, this.level != null);
            return;
        }

        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev camera sequence could not resolve server level for stationary armor stand");
                return;
            }
            if ("entity_shadow_control".equals(kind)) {
                var pig = net.minecraft.world.entity.EntityType.PIG.create(serverLevel);
                var wolf = net.minecraft.world.entity.EntityType.WOLF.create(serverLevel);
                if (pig == null || wolf == null) {
                    throw new IllegalStateException("Could not create entity shadow control mobs");
                }
                pig.setPos(x, y, z);
                pig.setNoAi(true);
                pig.setNoGravity(true);
                pig.setSilent(true);
                pig.setInvulnerable(true);
                wolf.setPos(x + 2.5, y, z + 2.0);
                wolf.setNoAi(true);
                wolf.setNoGravity(true);
                wolf.setSilent(true);
                wolf.setInvulnerable(true);
                serverLevel.addFreshEntity(pig);
                serverLevel.addFreshEntity(wolf);
                Initializer.LOGGER.info(
                        "Dev entity shadow control spawned pig=({}, {}, {}) wolf=({}, {}, {})",
                        x, y, z, x + 2.5, y, z + 2.0);
            } else {
                ArmorStand armorStand = new ArmorStand(serverLevel, x, y, z);
                armorStand.setNoGravity(true);
                armorStand.setSilent(true);
                serverLevel.addFreshEntity(armorStand);
                Initializer.LOGGER.info("Dev camera sequence spawned stationary armor stand expectedX={} expectedY={} expectedZ={}",
                        x, y, z);
            }
        });
    }

    @Unique
    private void vulkanmod$prepareEntityOcclusionScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"entity_occlusion".equals(kind) && !"entity_shadow_control".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev entity occlusion scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev entity occlusion scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int baseBlockY = (int)Math.floor(baseY);
            int wallZ = (int)Math.floor(baseZ) + ("entity_shadow_control".equals(kind) ? 11 : 5);
            int platformY = baseBlockY - 1;
            if ("entity_shadow_control".equals(kind)) {
                for (int dx = -12; dx <= 12; dx++) {
                    for (int dz = -12; dz <= 24; dz++) {
                        for (int dy = 0; dy <= 10; dy++) {
                            serverLevel.setBlock(new BlockPos(centerX + dx, baseBlockY + dy,
                                    (int)Math.floor(baseZ) + dz), Blocks.AIR.defaultBlockState(), 3);
                        }
                        serverLevel.setBlock(new BlockPos(centerX + dx, platformY, (int)Math.floor(baseZ) + dz),
                                Blocks.STONE.defaultBlockState(), 3);
                    }
                }
            }
            for (int dx = -8; dx <= 8; dx++) {
                for (int dy = -4; dy <= 10; dy++) {
                    serverLevel.setBlock(new BlockPos(centerX + dx, baseBlockY + dy, wallZ),
                            Blocks.STONE.defaultBlockState(), 3);
                }
            }
            Initializer.LOGGER.info("Dev entity occlusion scene placed wall centerX={} baseY={} wallZ={} entityZ={} platformY={}",
                    centerX, baseBlockY, wallZ, (int)Math.floor(baseZ) + 8, platformY);
            this.vulkanmod$devEntityOcclusionSceneReady = true;
        });
    }

    @Unique
    private void vulkanmod$prepareCloudOcclusionScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"cloud_occlusion".equals(kind) && !"occlusion".equals(kind) && !"shadow".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev cloud occlusion scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev cloud occlusion scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int baseBlockY = (int)Math.floor(baseY);
            int southZ = (int)Math.floor(baseZ) + 6;
            int northZ = (int)Math.floor(baseZ) - 6;
            for (int z : new int[] { southZ, northZ }) {
                for (int dx = -6; dx <= 6; dx++) {
                    for (int dy = -2; dy <= 10; dy++) {
                        BlockPos pos = new BlockPos(centerX + dx, baseBlockY + dy, z);
                        serverLevel.setBlock(pos,
                                dx < 0 ? Blocks.OAK_LEAVES.defaultBlockState() : Blocks.STONE.defaultBlockState(),
                                3);
                    }
                }
            }
            Initializer.LOGGER.info("Dev cloud occlusion scene placed walls centerX={} baseY={} southZ={} northZ={}",
                    centerX, baseBlockY, southZ, northZ);
        });
    }

    @Unique
    private void vulkanmod$prepareLightingWallScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if ("lighting_floor".equals(kind) || "floor".equals(kind) || "lighting_materials".equals(kind)) {
            this.vulkanmod$prepareLightingFloorScene();
            return;
        }
        if (!"lighting_wall".equals(kind) && !"wall".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev lighting wall scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev lighting wall scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int baseBlockY = (int)Math.floor(baseY);
            int wallZ = (int)Math.floor(baseZ) + 6;
            for (int dx = -8; dx <= 8; dx++) {
                for (int dy = -4; dy <= 8; dy++) {
                    BlockPos pos = new BlockPos(centerX + dx, baseBlockY + dy, wallZ);
                    serverLevel.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                }
            }
            Initializer.LOGGER.info("Dev lighting wall scene placed stone wall centerX={} baseY={} wallZ={}",
                    centerX, baseBlockY, wallZ);
        });
    }

    @Unique
    private void vulkanmod$prepareLightingFloorScene() {
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev lighting floor scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev lighting floor scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int platformY = (int)Math.floor(baseY) - 2;
            int centerZ = (int)Math.floor(baseZ) + 4;
            String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                    .trim().toLowerCase(Locale.ROOT);
            for (int dx = -12; dx <= 12; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    BlockPos pos = new BlockPos(centerX + dx, platformY, centerZ + dz);
                    var state = dx < 0
                            ? Blocks.STONE.defaultBlockState()
                            : Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                    if ("lighting_materials".equals(kind)) {
                        state = switch ((dx + 12) / 7) {
                            case 0 -> Blocks.STONE.defaultBlockState();
                            case 1 -> Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                            case 2 -> Blocks.BIRCH_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                            default -> Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
                        };
                    }
                    serverLevel.setBlock(pos, state, 3);
                    for (int dy = 1; dy <= 8; dy++) {
                        serverLevel.setBlock(pos.above(dy), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            Initializer.LOGGER.info("Dev lighting floor scene placed split platform centerX={} platformY={} centerZ={}",
                    centerX, platformY, centerZ);
        });
    }

    @Unique
    private void vulkanmod$prepareWeatherScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"weather".equals(kind)
                && !"rain_world_lock".equals(kind)
                && !"sky".equals(kind)
                && !"celestial".equals(kind)
                && !"sun_moon".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev weather scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY + 96.0;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev weather scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int cameraY = (int)Math.floor(baseY);
            int centerZ = (int)Math.floor(baseZ);
            int platformY = cameraY - 4;
            int maxY = Math.min(serverLevel.getMaxBuildHeight() - 1, cameraY + 96);
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    serverLevel.setBlock(new BlockPos(centerX + dx, platformY, centerZ + dz),
                            Blocks.STONE.defaultBlockState(), 3);
                    for (int y = platformY + 1; y <= maxY; y++) {
                        serverLevel.setBlock(new BlockPos(centerX + dx, y, centerZ + dz),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            Initializer.LOGGER.info("Dev weather scene prepared open sky centerX={} cameraY={} centerZ={} platformY={} clearedToY={}",
                    centerX, cameraY, centerZ, platformY, maxY);
        });
    }

    @Unique
    private void vulkanmod$prepareWaterScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"water".equals(kind) && !"shoreline".equals(kind) && !"underwater".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev water scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev water scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int surfaceY = (int)Math.floor(baseY);
            int nearZ = (int)Math.floor(baseZ) + 3;
            int farZ = nearZ + 24;
            for (int dx = -12; dx <= 12; dx++) {
                for (int dz = 0; dz <= 24; dz++) {
                    int worldZ = nearZ + dz;
                    int floorY = dz < 8 ? surfaceY - 1 : surfaceY - 4;
                    boolean border = Math.abs(dx) == 12 || dz == 0 || dz == 24;
                    boolean shoreline = dz < 3 || dx < -7;
                    for (int y = surfaceY + 6; y >= floorY - 1; y--) {
                        serverLevel.setBlock(new BlockPos(centerX + dx, y, worldZ),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                    serverLevel.setBlock(new BlockPos(centerX + dx, floorY, worldZ),
                            Blocks.STONE.defaultBlockState(), 3);
                    if (border || shoreline) {
                        for (int y = floorY + 1; y <= surfaceY; y++) {
                            serverLevel.setBlock(new BlockPos(centerX + dx, y, worldZ),
                                    Blocks.STONE.defaultBlockState(), 3);
                        }
                    } else {
                        for (int y = floorY + 1; y <= surfaceY; y++) {
                            serverLevel.setBlock(new BlockPos(centerX + dx, y, worldZ),
                                    Blocks.WATER.defaultBlockState(), 3);
                        }
                    }
                }
            }

            for (int dx = 5; dx <= 9; dx++) {
                for (int dz = 12; dz <= 18; dz++) {
                    serverLevel.setBlock(new BlockPos(centerX + dx, surfaceY + 1, nearZ + dz),
                            Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), 3);
                }
            }
            for (int dx = -2; dx <= 2; dx++) {
                serverLevel.setBlock(new BlockPos(centerX + dx, surfaceY, nearZ + 10),
                        Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true), 3);
            }
            Initializer.LOGGER.info("Dev water scene placed basin centerX={} surfaceY={} nearZ={} farZ={}",
                    centerX, surfaceY, nearZ, farZ);
        });
    }

    @Unique
    private void vulkanmod$prepareBlockEntityScene() {
        String kind = System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY, "yaw")
                .trim().toLowerCase(Locale.ROOT);
        if (!"block_entities".equals(kind) && !"block_entity".equals(kind) && !"beacon".equals(kind)) {
            return;
        }

        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            Initializer.LOGGER.warn("Dev block-entity scene could not prepare server={} level={}",
                    server != null, this.level != null);
            return;
        }

        double baseX = this.vulkanmod$devCameraBaseX;
        double baseY = this.vulkanmod$devCameraBaseY;
        double baseZ = this.vulkanmod$devCameraBaseZ;
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel == null) {
                Initializer.LOGGER.warn("Dev block-entity scene could not resolve server level");
                return;
            }

            int centerX = (int)Math.floor(baseX);
            int platformY = (int)Math.floor(baseY) - 1;
            int centerZ = (int)Math.floor(baseZ) + 6;
            for (int dx = -8; dx <= 8; dx++) {
                for (int dz = -3; dz <= 8; dz++) {
                    serverLevel.setBlock(new BlockPos(centerX + dx, platformY, centerZ + dz),
                            Blocks.STONE.defaultBlockState(), 3);
                    for (int dy = 1; dy <= 12; dy++) {
                        serverLevel.setBlock(new BlockPos(centerX + dx, platformY + dy, centerZ + dz),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }

            serverLevel.setBlock(new BlockPos(centerX - 6, platformY + 1, centerZ),
                    Blocks.CHEST.defaultBlockState(), 3);
            serverLevel.setBlock(new BlockPos(centerX - 3, platformY + 1, centerZ),
                    Blocks.OAK_SIGN.defaultBlockState(), 3);
            serverLevel.setBlock(new BlockPos(centerX, platformY + 1, centerZ),
                    Blocks.RED_BANNER.defaultBlockState(), 3);
            serverLevel.setBlock(new BlockPos(centerX + 2, platformY + 1, centerZ),
                    Blocks.RED_BED.defaultBlockState()
                            .setValue(BedBlock.FACING, Direction.SOUTH)
                            .setValue(BedBlock.PART, BedPart.FOOT), 3);
            serverLevel.setBlock(new BlockPos(centerX + 2, platformY + 1, centerZ + 1),
                    Blocks.RED_BED.defaultBlockState()
                            .setValue(BedBlock.FACING, Direction.SOUTH)
                            .setValue(BedBlock.PART, BedPart.HEAD), 3);

            int beaconX = centerX + 7;
            int beaconZ = centerZ;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    serverLevel.setBlock(new BlockPos(beaconX + dx, platformY + 1, beaconZ + dz),
                            Blocks.IRON_BLOCK.defaultBlockState(), 3);
                }
            }
            serverLevel.setBlock(new BlockPos(beaconX, platformY + 2, beaconZ),
                    Blocks.BEACON.defaultBlockState(), 3);
            for (int dy = 3; dy <= 24; dy++) {
                serverLevel.setBlock(new BlockPos(beaconX, platformY + dy, beaconZ),
                        Blocks.AIR.defaultBlockState(), 3);
            }

            Initializer.LOGGER.info("Dev block-entity scene placed chest/sign/banner/bed/beacon centerX={} platformY={} centerZ={}",
                    centerX, platformY, centerZ);
        });
    }

    @Unique
    private void vulkanmod$applyCameraStep(CameraStep step) {
        if (step.name().startsWith("shadow_resize_")) {
            var window = ((Minecraft)(Object)this).getWindow();
            int width = step.name().endsWith("_small") ? 768 : 854;
            int height = step.name().endsWith("_small") ? 432 : 480;
            if (window.getWidth() != width || window.getHeight() != height) {
                window.setWindowed(width, height);
                Renderer.scheduleSwapChainUpdate();
                Initializer.LOGGER.info("SHADOW_RESIZE_REQUEST step={} width={} height={}", step.name(), width, height);
            }
        }
        if (step.name().startsWith("shadow_scene_") && !this.vulkanmod$shadowScenePlaced) {
            this.vulkanmod$shadowScenePlaced = true;
        }
        if ("cloud_direction_acceptance".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                || "cloud_binary".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))) {
            if ("04_solid_occlusion".equals(step.name()) && !this.vulkanmod$cloudWallPlaced) {
                this.vulkanmod$cloudWallPlaced = true;
                this.vulkanmod$cloudProbeWall(true);
            } else if (this.vulkanmod$cloudWallPlaced && !this.vulkanmod$cloudWallRestored
                    && !"04_solid_occlusion".equals(step.name())) {
                this.vulkanmod$cloudWallRestored = true;
                this.vulkanmod$cloudProbeWall(false);
            }
        }
        if ("cloud_control".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                || "sky_celestial_stock".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                || "shadow_receiver_regression".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))
                || "cloud_direction_acceptance".equals(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_KIND_PROPERTY))) {
            boolean enabled = !"11_stock_world".equals(step.name()) && !step.name().startsWith("stock_");
            Initializer.LOGGER.info("CLOUD_STOCK_TOGGLE ignored=builtin_shader_loader_removed requested={}", enabled);
        }
        double x = this.vulkanmod$devCameraBaseX + step.offsetX();
        double y = this.vulkanmod$devCameraBaseY + step.offsetY();
        double z = this.vulkanmod$devCameraBaseZ + step.offsetZ();
        this.player.setPos(x, y, z);
        this.player.xOld = x;
        this.player.yOld = y;
        this.player.zOld = z;
        this.player.xo = x;
        this.player.yo = y;
        this.player.zo = z;
        this.player.setYRot(step.yaw());
        this.player.setXRot(step.pitch());
        this.player.yRotO = step.yaw();
        this.player.xRotO = step.pitch();
        this.player.setYHeadRot(step.yaw());
        this.player.yHeadRotO = step.yaw();
        this.player.setYBodyRot(step.yaw());
        this.player.yBodyRotO = step.yaw();
        this.vulkanmod$applyCameraSequenceWorldState(step);
        net.vulkanmod.dev.GuiFinalAudit.step(step.name());
    }

    @Unique
    private void vulkanmod$cloudProbeWall(boolean place) {
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) return;
        var dimension = this.level.dimension();
        int x = (int)Math.floor(this.vulkanmod$devCameraBaseX);
        int y = (int)Math.floor(this.vulkanmod$devCameraBaseY) - 25;
        int z = (int)Math.floor(this.vulkanmod$devCameraBaseZ) + 16;
        server.execute(() -> {
            ServerLevel world = server.getLevel(dimension);
            if (world == null) return;
            if (place) {
                for (int dx = 6; dx <= 12; dx++) {
                    for (int dy = 0; dy <= 10; dy++) {
                        BlockPos pos = new BlockPos(x + dx, y + dy, z);
                        this.vulkanmod$cloudWallOriginal.put(pos, world.getBlockState(pos));
                        world.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                    }
                }
            } else {
                this.vulkanmod$cloudWallOriginal.forEach((pos, state) -> world.setBlock(pos, state, 3));
                this.vulkanmod$cloudWallOriginal.clear();
            }
            Initializer.LOGGER.info("CLOUD_PROBE_WALL placed={} originalBlocks={}",
                    place, this.vulkanmod$cloudWallOriginal.size());
        });
    }

    @Unique
    private void vulkanmod$applyCameraSequenceWorldState(CameraStep step) {
        if (step.dayTime() < 0L && step.weather().isEmpty() && step.dimension().isEmpty()) {
            return;
        }
        this.vulkanmod$holdCameraSequenceWorldState(step);
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null || this.level == null) {
            return;
        }
        server.execute(() -> {
            ResourceKey<Level> dimension = this.vulkanmod$dimensionKey(step.dimension());
            ServerLevel serverLevel = dimension == null
                    ? server.getLevel(this.level.dimension())
                    : server.getLevel(dimension);
            if (serverLevel == null) {
                return;
            }
            if (dimension != null) {
                DimensionTarget target = this.vulkanmod$dimensionTarget(step.dimension());
                this.vulkanmod$prepareDimensionTarget(serverLevel, target);
                ServerPlayer serverPlayer = server.getPlayerList().getPlayer(this.player.getUUID());
                if (serverPlayer != null) {
                    serverPlayer.teleportTo(serverLevel, target.x(), target.y(), target.z(), step.yaw(), step.pitch());
                    Initializer.LOGGER.info("DEV_DIMENSION_STEP requested={} actual={} x={} y={} z={} yaw={} pitch={}",
                            step.dimension(), serverLevel.dimension().location(),
                            target.x(), target.y(), target.z(), step.yaw(), step.pitch());
                }
            }
            this.vulkanmod$holdServerCameraSequenceWorldState(server, serverLevel, step);
        });
    }

    @Unique
    private void vulkanmod$holdCameraSequenceWorldState(CameraStep step) {
        if (this.level == null) {
            return;
        }
        if (step.dayTime() >= 0L) {
            // ClientLevel uses a negative time to disable its local daylight tick.
            // Repeated positive assignments allowed a one-tick sun drift in plant probes.
            this.level.setDayTime(step.dayTime());
        }
        switch (step.weather()) {
            case "clear" -> {
                this.level.setRainLevel(0.0F);
                this.level.setThunderLevel(0.0F);
            }
            case "rain" -> {
                this.level.setRainLevel(1.0F);
                this.level.setThunderLevel(0.0F);
            }
            case "thunder" -> {
                this.level.setRainLevel(1.0F);
                this.level.setThunderLevel(1.0F);
            }
            default -> {
            }
        }
        MinecraftServer server = ((Minecraft)(Object)this).getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            ServerLevel serverLevel = server.getLevel(this.level.dimension());
            if (serverLevel != null) {
                this.vulkanmod$holdServerCameraSequenceWorldState(server, serverLevel, step);
            }
        });
    }

    @Unique
    private void vulkanmod$holdServerCameraSequenceWorldState(MinecraftServer server, ServerLevel serverLevel, CameraStep step) {
        if (Boolean.getBoolean("vulkanmod.devCloudSuppressMobLoot")) {
            if (this.vulkanmod$cloudOriginalMobLoot == null) {
                this.vulkanmod$cloudOriginalMobLoot = serverLevel.getGameRules().getBoolean(GameRules.RULE_DOMOBLOOT);
                Initializer.LOGGER.info("CLOUD_PROBE_MOB_LOOT temporaryDisable original={}", this.vulkanmod$cloudOriginalMobLoot);
            }
            serverLevel.getGameRules().getRule(GameRules.RULE_DOMOBLOOT).set(false, server);
        }
        if (step.dayTime() >= 0L) {
            serverLevel.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            serverLevel.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(0, server);
            serverLevel.setDayTime(step.dayTime());
        }
        switch (step.weather()) {
            case "clear" -> serverLevel.setWeatherParameters(6000, 0, false, false);
            case "rain" -> serverLevel.setWeatherParameters(0, 6000, true, false);
            case "thunder" -> serverLevel.setWeatherParameters(0, 6000, true, true);
            default -> {
            }
        }
    }

    @Unique
    private ResourceKey<Level> vulkanmod$dimensionKey(String dimension) {
        return switch (dimension) {
            case "minecraft:overworld" -> Level.OVERWORLD;
            case "minecraft:the_nether" -> Level.NETHER;
            case "minecraft:the_end" -> Level.END;
            default -> null;
        };
    }

    @Unique
    private DimensionTarget vulkanmod$dimensionTarget(String dimension) {
        if(net.vulkanmod.dev.PerformanceProbe.ENABLED && dimension.equals("minecraft:overworld")){
            String scene=net.vulkanmod.dev.PerformanceScene.scene();
            if(scene.equals("entities")||scene.equals("water")||scene.equals("forest"))return new DimensionTarget(-400,113,140);
            return new DimensionTarget(this.vulkanmod$devCameraBaseX,this.vulkanmod$devCameraBaseY+12,this.vulkanmod$devCameraBaseZ);
        }
        return switch (dimension) {
            case "minecraft:the_nether" -> new DimensionTarget(0.5, 80.0, 0.5);
            case "minecraft:the_end" -> new DimensionTarget(100.5, 70.0, 0.5);
            default -> new DimensionTarget(
                    this.vulkanmod$devCameraBaseX,
                    this.vulkanmod$devCameraBaseY,
                    this.vulkanmod$devCameraBaseZ);
        };
    }

    @Unique
    private void vulkanmod$prepareDimensionTarget(ServerLevel serverLevel, DimensionTarget target) {
        int centerX = (int)Math.floor(target.x());
        int platformY = (int)Math.floor(target.y()) - 1;
        int centerZ = (int)Math.floor(target.z());
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                serverLevel.setBlock(new BlockPos(centerX + dx, platformY, centerZ + dz),
                        Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 1; dy <= 5; dy++) {
                    serverLevel.setBlock(new BlockPos(centerX + dx, platformY + dy, centerZ + dz),
                            Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
        if (Boolean.getBoolean("vulkanmod.devClosureDimensions")) {
            // Transaction-owned vertical references: red bottom, gold top.
            for (int[] offset : new int[][]{{0,3},{-3,0},{0,-3}}) {
                for (int dy=1;dy<=4;dy++) serverLevel.setBlock(
                        new BlockPos(centerX+offset[0],platformY+dy,centerZ+offset[1]),
                        (dy==4?Blocks.GOLD_BLOCK:dy==1?Blocks.REDSTONE_BLOCK:Blocks.STONE).defaultBlockState(),3);
            }
        }
    }

    @Unique
    private void vulkanmod$recordCameraStep(CameraStep step) {
        Path outputDir = Path.of(System.getProperty(VULKANMOD_DEV_CAMERA_SEQUENCE_CAPTURE_DIR_PROPERTY,
                "run/camera-sequence"));
        try {
            Path file = outputDir.resolve(step.name() + ".png");
            if (!Files.isRegularFile(file)) {
                throw new IOException("safe capture acknowledgement arrived without output file: " + file);
            }
            try (var image = NativeImage.read(Files.newInputStream(file))) {
                // The removed built-in shader loader owned the cloud reconstruction probe.
                // Keep the capture-file validation here, but do not invoke loader diagnostics.
            }
            org.joml.Vector3f look = ((Minecraft) (Object) this).gameRenderer.getMainCamera().getLookVector();
            Initializer.LOGGER.info(
                    "Dev camera sequence capture step={} file={} source={} cameraX={} cameraY={} cameraZ={} yaw={} pitch={} look=({},{},{})",
                    step.name(), file, "swapchain", this.player.getX(), this.player.getY(), this.player.getZ(),
                    this.player.getYRot(), this.player.getXRot(), look.x(), look.y(), look.z());
            if (this.level != null) {
                BlockPos cameraBlockPos = BlockPos.containing(this.player.getX(), this.player.getEyeY(), this.player.getZ());
                Initializer.LOGGER.info("Dev camera sequence block step={} eyeBlock={} blockAtEye={} fluidAtEye={} rain={} thunder={} dayTime={} cameraPosition={}",
                        step.name(), cameraBlockPos,
                        this.level.getBlockState(cameraBlockPos).getBlock().builtInRegistryHolder().key().location(),
                        this.level.getFluidState(cameraBlockPos).getType(),
                        this.level.getRainLevel(1.0F), this.level.getThunderLevel(1.0F), this.level.getDayTime(),
                        this.player.getEyePosition(1.0F));
            }
            net.vulkanmod.dev.GuiFinalAudit.capture(outputDir, step.name());
        } catch (Exception exception) {
            Initializer.LOGGER.warn("Dev camera sequence capture failed for step {}", step.name(), exception);
        }
    }

    private record CameraStep(String name, float yaw, float pitch,
                              double offsetX, double offsetY, double offsetZ,
                              long dayTime, String weather, String dimension) {
        private CameraStep(String name, float yaw, float pitch,
                           double offsetX, double offsetY, double offsetZ,
                           long dayTime, String weather) {
            this(name, yaw, pitch, offsetX, offsetY, offsetZ, dayTime, weather, "");
        }

        private CameraStep(String name, float yaw, float pitch,
                           double offsetX, double offsetY, double offsetZ) {
            this(name, yaw, pitch, offsetX, offsetY, offsetZ, -1L, "", "");
        }
    }

    @Unique
    private record DimensionTarget(double x, double y, double z) {
    }

    // Fixes crash when minimizing window before setScreen is called
    @Redirect(method = "setScreen", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;noRender:Z", opcode = Opcodes.PUTFIELD))
    private void keepVar(Minecraft instance, boolean value) {}

}
