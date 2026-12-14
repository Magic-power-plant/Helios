package net.vulkanmod.dev;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.GameType;
import net.vulkanmod.Initializer;
import net.vulkanmod.integration.opengl.GlCompatRuntime;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.framebuffer.SwapChain;
import net.vulkanmod.vulkan.memory.MemoryManager;
import java.util.concurrent.CompletableFuture;

/**
 * Development-only, bounded vanilla lifecycle acceptance driver. It is deliberately
 * independent from the historical shader stress harness and never runs unless the
 * dedicated lifecycle property is explicitly enabled.
 */
public final class LifecycleValidationHarness {
    public static final String PROPERTY = "vulkanmod.devLifecycleValidation";
    public static final String SCENARIO_PROPERTY = "vulkanmod.devLifecycleScenario";
    public static final String DIMENSION_PROPERTY = "vulkanmod.devDimensionTransitionProbe";

    private static final int WORLD_STABLE_FRAMES = 20;
    private static final int GUI_STABLE_FRAMES = 5;
    private static final int RESIZE_STABLE_FRAMES = 10;
    private static final int RELOAD_STABLE_FRAMES = 10;
    private static final int REENTRY_STABLE_FRAMES = 20;
    private static final long HEARTBEAT_INTERVAL_NANOS = 3_000_000_000L;
    private static final int RELOAD_TARGET = Math.max(1,
            Integer.getInteger("vulkanmod.devLifecycleReloadCount", 1));

    private static final LifecycleValidationContract.ScreenExpectation[] GUI_EXPECTATIONS = {
            LifecycleValidationContract.ScreenExpectation.INVENTORY,
            LifecycleValidationContract.ScreenExpectation.CHAT,
            LifecycleValidationContract.ScreenExpectation.PAUSE,
            LifecycleValidationContract.ScreenExpectation.OPTIONS
    };

    private final Minecraft minecraft;
    private final LifecycleValidationContract.Scenario scenario;
    private final boolean dimensionProbe;
    private final String worldName;
    private final boolean originalPauseOnLostFocus;
    private final int initialWindowWidth;
    private final int initialWindowHeight;
    private final long startedNanos = System.nanoTime();

    private LifecycleValidationContract.Stage stage = LifecycleValidationContract.Stage.WAIT_WORLD;
    private long stageStartedNanos = startedNanos;
    private long stageStartedTick;
    private long stageStartedFrame;
    private long lastHeartbeatNanos;
    private int ticks;
    private boolean actionDone;
    private boolean insideVanillaLifecycleCall;
    private boolean shutdownRequested;
    private boolean failed;
    private int guiIndex;
    private CompletableFuture<?> reloadFuture;
    private long reloadGenerationBefore;
    private boolean reloadCompletionLogged;
    private int reloadsCompleted;
    private long resizeGenerationBefore;
    private int resizePreviousWidth;
    private int resizePreviousHeight;
    private boolean resizeGenerationExpected;
    private int resizeTargetWidth;
    private int resizeTargetHeight;
    private MinecraftServer disconnectingServer;
    private long validationErrorsBefore;
    private long validationWarningsBefore;

    private DimensionStage dimensionStage = DimensionStage.SOURCE_STABLE;
    private long dimensionStageStartedNanos = startedNanos;
    private long dimensionStageStartedFrame = -1L;
    private boolean dimensionActionDone;
    private ResourceKey<Level> dimensionSource;
    private ResourceKey<Level> dimensionTarget;
    private ResourceKey<Level> dimensionInitialSource;
    private double dimensionInitialX;
    private double dimensionInitialY;
    private double dimensionInitialZ;
    private float dimensionInitialYaw;
    private float dimensionInitialPitch;
    private long dimensionRequestNanos;
    private long dimensionServerChangedNanos;
    private int dimensionLeg = 1;
    private boolean dimensionReturnLeg;
    private long dimensionTargetFrame = -1L;
    private String dimensionLastEvent = "source_stable";
    private boolean dimensionClientDetachObserved;
    private boolean dimensionRendererTargetObserved;
    private int dimensionShutdownDelayTicks;

    private enum DimensionStage {
        SOURCE_STABLE("source_stable"),
        SERVER_TELEPORT_REQUESTED("server_teleport_requested"),
        SERVER_PLAYER_CHANGED_DIMENSION("server_player_changed_dimension"),
        CLIENT_TRANSITION_STARTED("client_transition_started"),
        CLIENT_LEVEL_TARGET("client_level_target"),
        PLAYER_TARGET("player_target"),
        RENDERER_LEVEL_TARGET("renderer_level_target"),
        TARGET_STABLE_FRAMES("target_stable_frames"),
        COMPLETE("complete"),
        FAILED("failed");

        private final String markerName;

        DimensionStage(String markerName) {
            this.markerName = markerName;
        }
    }

    public LifecycleValidationHarness(Minecraft minecraft) {
        this.minecraft = minecraft;
        this.scenario = LifecycleValidationContract.parseScenario(
                System.getProperty(SCENARIO_PROPERTY, "full"));
        this.dimensionProbe = Boolean.getBoolean(DIMENSION_PROPERTY)
                || scenario == LifecycleValidationContract.Scenario.DIMENSION;
        this.worldName = System.getProperty("vulkanmod.devAutoLoadWorld", "VulkanValidationWorld").trim();
        this.originalPauseOnLostFocus = minecraft.options.pauseOnLostFocus;
        this.initialWindowWidth = minecraft.getWindow().getWidth();
        this.initialWindowHeight = minecraft.getWindow().getHeight();
        minecraft.options.pauseOnLostFocus = false;
        RenderStateValidation.reset();
        this.stageStartedFrame = rendererFrame();
        this.validationErrorsBefore = validationErrors();
        this.validationWarningsBefore = validationWarnings();
        Initializer.LOGGER.info(
                "VULKANMOD_LIFECYCLE_START scenario={} dimensionProbe={} world={} pauseOnLostFocusOriginal={} initialWindow={}x{}",
                scenario, dimensionProbe, worldName, originalPauseOnLostFocus, initialWindowWidth, initialWindowHeight);
        if (dimensionProbe) {
            beginDimensionStage(DimensionStage.SOURCE_STABLE);
        } else {
            beginStage(stage);
        }
    }

    public void tick(boolean overlayPresent, boolean noRender) {
        if (failed || shutdownRequested) {
            return;
        }

        ticks++;
        long now = System.nanoTime();
        heartbeatIfDue(now, overlayPresent, noRender);
        if (RenderStateValidation.enabled()
                && (RenderStateValidation.stateLeakDetections() != 0 || RenderStateValidation.stackLeakDetections() != 0)) {
            fail("render_state_leak", "stateLeaks=" + RenderStateValidation.stateLeakDetections()
                    + ",stackLeaks=" + RenderStateValidation.stackLeakDetections(), overlayPresent, noRender);
            return;
        }
        if (insideVanillaLifecycleCall) {
            return;
        }

        // VULKANMOD_DIMENSION_PROBE_PASS is the terminal success latch. Drain
        // the bounded shutdown delay before consulting the timestamp belonging
        // to the previous stable-render stage; otherwise a successful probe can
        // be converted into a redundant wait_world timeout.
        if (LifecycleValidationContract.dimensionProbeCompletionIsTerminal(
                dimensionProbe, dimensionStage.markerName)) {
            tickDimensionProbe(now, overlayPresent, noRender);
            return;
        }

        long timeoutStartedNanos = dimensionProbe ? dimensionStageStartedNanos : stageStartedNanos;
        LifecycleValidationContract.Stage timeoutStage = dimensionProbe
                ? LifecycleValidationContract.Stage.WORLD_STABLE : stage;
        if (LifecycleValidationContract.timedOut(timeoutStartedNanos, now,
                LifecycleValidationContract.timeoutNanos(timeoutStage))) {
            if (dimensionProbe) {
                failDimension(classifyDimensionTimeout(), "stage_timeout", overlayPresent, noRender);
            } else {
                fail("stage_timeout", "lastEvent=" + dimensionLastEvent, overlayPresent, noRender);
            }
            return;
        }

        if (dimensionProbe) {
            tickDimensionProbe(now, overlayPresent, noRender);
            return;
        }

        switch (stage) {
            case WAIT_WORLD, WORLD_STABLE -> tickWorldStages(overlayPresent, noRender);
            case GUI_INVENTORY, GUI_CHAT, GUI_PAUSE, GUI_OPTIONS, GUI_CLOSE -> tickGui(overlayPresent, noRender);
            case RESIZE_A, RESIZE_B, RESIZE_RESTORE,
                    RESIZE_STABLE_A, RESIZE_STABLE_B, RESIZE_STABLE_RESTORE -> tickResize(overlayPresent, noRender);
            case RESOURCE_RELOAD_REQUEST, RESOURCE_RELOAD_WAIT, RESOURCE_RELOAD_STABLE,
                    POST_RELOAD_WORLD -> tickReload(overlayPresent, noRender);
            case LEAVE_WORLD_REQUEST, WAIT_TITLE, REENTER_WORLD_REQUEST,
                    REENTER_WORLD_WAIT, REENTER_WORLD_STABLE -> tickReconnect(overlayPresent, noRender);
            case FINAL_STABLE -> tickFinalStable(overlayPresent, noRender);
            case SHUTDOWN_REQUEST -> requestShutdown();
            default -> {
            }
        }
    }

    private void tickWorldStages(boolean overlayPresent, boolean noRender) {
        if (stage == LifecycleValidationContract.Stage.WAIT_WORLD) {
            if (minecraft.level != null && minecraft.player != null && !overlayPresent) {
                beginStage(LifecycleValidationContract.Stage.WORLD_STABLE);
            }
            return;
        }

        if (worldReady() && stableFrames(WORLD_STABLE_FRAMES)) {
            passStage("world_ready");
            switch (scenario) {
                case GUI -> startGui();
                case RESIZE -> startResize();
                case RESOURCE_RELOAD -> startReload();
                case RECONNECT -> startReconnect();
                case FULL -> startGui();
                case DIMENSION -> throw new IllegalStateException("dimension scenario must use dimension probe");
            }
        }
    }

    private void startGui() {
        guiIndex = 0;
        beginStage(guiStage(guiIndex));
    }

    private void tickGui(boolean overlayPresent, boolean noRender) {
        if (stage == LifecycleValidationContract.Stage.GUI_CLOSE) {
            if (!actionDone) {
                minecraft.setScreen(null);
                actionDone = true;
                Initializer.LOGGER.info("LIFECYCLE_ACTION name=gui_close actualAfter={}", screenName());
                return;
            }
            if (minecraft.screen == null && stableFrames(GUI_STABLE_FRAMES)) {
                passStage("gui_close");
                guiIndex++;
                if (guiIndex < GUI_EXPECTATIONS.length) {
                    beginStage(guiStage(guiIndex));
                } else {
                    afterGui();
                }
            }
            return;
        }

        if (!actionDone) {
            if (!worldReady() || overlayPresent || noRender) {
                return;
            }
            openGui(GUI_EXPECTATIONS[guiIndex]);
            actionDone = true;
            Initializer.LOGGER.info("LIFECYCLE_ACTION name={} expected={} actual={}",
                    stage.markerName(), GUI_EXPECTATIONS[guiIndex], screenName());
            return;
        }

        LifecycleValidationContract.ScreenExpectation expected = GUI_EXPECTATIONS[guiIndex];
        if (!LifecycleValidationContract.screenMatches(expected, screenName())) {
            if (ticks - stageStartedTick > 3 && !overlayPresent) {
                fail("unexpected_screen", "expected=" + expected + " actual=" + screenName(), overlayPresent, noRender);
            }
            return;
        }
        if (stableFrames(GUI_STABLE_FRAMES)) {
            passStage("gui_screen_stable");
            beginStage(LifecycleValidationContract.Stage.GUI_CLOSE);
        }
    }

    private void openGui(LifecycleValidationContract.ScreenExpectation expected) {
        switch (expected) {
            case INVENTORY -> {
                // The guarded validation world is commonly saved in creative mode. Force the
                // normal survival inventory path so this stage also exercises the player entity
                // preview and InventoryScreenM, rather than only CreativeModeInventoryScreen.
                if (Boolean.parseBoolean(System.getProperty("vulkanmod.devLifecycleSurvivalInventory", "true"))) {
                    minecraft.gameMode.setLocalMode(GameType.SURVIVAL);
                    MinecraftServer server = minecraft.getSingleplayerServer();
                    if (server != null && minecraft.player != null) {
                        java.util.UUID playerId = minecraft.player.getUUID();
                        server.execute(() -> {
                            ServerPlayer serverPlayer = server.getPlayerList().getPlayer(playerId);
                            if (serverPlayer != null && serverPlayer.gameMode.getGameModeForPlayer() != GameType.SURVIVAL) {
                                serverPlayer.setGameMode(GameType.SURVIVAL);
                            }
                        });
                    }
                }
                minecraft.setScreen(new InventoryScreen(minecraft.player));
                InventoryVisualFixture.prepare(minecraft);
            }
            case CHAT -> {
                minecraft.gui.getChat().addMessage(Component.literal("Helios lifecycle validation chat"));
                minecraft.setScreen(new ChatScreen(""));
            }
            case PAUSE -> {
                minecraft.pauseGame(false);
                minecraft.setScreen(new PauseScreen(true));
            }
            case OPTIONS -> minecraft.setScreen(new OptionsScreen(new PauseScreen(true), minecraft.options));
            default -> throw new IllegalArgumentException("not an openable GUI: " + expected);
        }
    }

    private void afterGui() {
        if (scenario == LifecycleValidationContract.Scenario.GUI) {
            startFinalStable();
        } else {
            startResize();
        }
    }

    private void startResize() {
        beginStage(LifecycleValidationContract.Stage.RESIZE_A);
    }

    private void tickResize(boolean overlayPresent, boolean noRender) {
        if (stage == LifecycleValidationContract.Stage.RESIZE_STABLE_A
                || stage == LifecycleValidationContract.Stage.RESIZE_STABLE_B
                || stage == LifecycleValidationContract.Stage.RESIZE_STABLE_RESTORE) {
            if (resizeStable(overlayPresent, noRender)) {
                passStage("resize_stable");
                if (stage == LifecycleValidationContract.Stage.RESIZE_STABLE_A) {
                    beginStage(LifecycleValidationContract.Stage.RESIZE_B);
                } else if (stage == LifecycleValidationContract.Stage.RESIZE_STABLE_B) {
                    beginStage(LifecycleValidationContract.Stage.RESIZE_RESTORE);
                } else {
                    afterResize();
                }
            }
            return;
        }

        if (!actionDone) {
            int targetWidth;
            int targetHeight;
            if (stage == LifecycleValidationContract.Stage.RESIZE_A) {
                targetWidth = 960;
                targetHeight = 540;
            } else if (stage == LifecycleValidationContract.Stage.RESIZE_B) {
                targetWidth = 1280;
                targetHeight = 720;
            } else {
                targetWidth = initialWindowWidth;
                targetHeight = initialWindowHeight;
            }
            resizeTargetWidth = targetWidth;
            resizeTargetHeight = targetHeight;
            resizePreviousWidth = minecraft.getWindow().getWidth();
            resizePreviousHeight = minecraft.getWindow().getHeight();
            resizeGenerationBefore = Renderer.getCurrentSwapchainGeneration();
            resizeGenerationExpected = resizePreviousWidth != targetWidth || resizePreviousHeight != targetHeight;
            try {
                minecraft.getWindow().setWindowed(targetWidth, targetHeight);
                Renderer.scheduleSwapChainUpdate();
                actionDone = true;
                Initializer.LOGGER.info(
                        "LIFECYCLE_ACTION name={} requested={}x{} old={}x{} generationBefore={}",
                        stage.markerName(), targetWidth, targetHeight,
                        resizePreviousWidth, resizePreviousHeight, resizeGenerationBefore);
                LifecycleValidationContract.Stage stableStage = stage == LifecycleValidationContract.Stage.RESIZE_A
                        ? LifecycleValidationContract.Stage.RESIZE_STABLE_A
                        : stage == LifecycleValidationContract.Stage.RESIZE_B
                        ? LifecycleValidationContract.Stage.RESIZE_STABLE_B
                        : LifecycleValidationContract.Stage.RESIZE_STABLE_RESTORE;
                passStage("resize_requested");
                beginStage(stableStage);
            } catch (RuntimeException exception) {
                fail("resize_request_exception", exception.toString(), overlayPresent, noRender);
            }
        }
    }

    private boolean resizeStable(boolean overlayPresent, boolean noRender) {
        boolean dimensionsMatch = minecraft.getWindow().getWidth() == resizeTargetWidth
                && minecraft.getWindow().getHeight() == resizeTargetHeight;
        boolean generationMatch = !resizeGenerationExpected
                || Renderer.getCurrentSwapchainGeneration() > resizeGenerationBefore;
        boolean frames = stableFrames(RESIZE_STABLE_FRAMES);
        if (!dimensionsMatch || !generationMatch || !frames || overlayPresent || noRender) {
            return false;
        }
        Initializer.LOGGER.info(
                "LIFECYCLE_RESIZE_STABLE requested={}x{} actual={}x{} oldGeneration={} newGeneration={} imageCount={} framesInFlight={} frameSerial={} acquiredImage={}",
                resizeTargetWidth, resizeTargetHeight, minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight(),
                resizeGenerationBefore, Renderer.getCurrentSwapchainGeneration(), swapchainImageCount(),
                Renderer.getFramesNum(), rendererFrame(), Renderer.hasAcquiredSwapchainImage() ? Renderer.getCurrentImage() : -1);
        return true;
    }

    private void afterResize() {
        if (scenario == LifecycleValidationContract.Scenario.RESIZE) {
            startFinalStable();
        } else {
            startReload();
        }
    }

    private void startReload() {
        beginStage(LifecycleValidationContract.Stage.RESOURCE_RELOAD_REQUEST);
    }

    private void tickReload(boolean overlayPresent, boolean noRender) {
        if (stage == LifecycleValidationContract.Stage.RESOURCE_RELOAD_REQUEST) {
            if (!actionDone) {
                try {
                    reloadGenerationBefore = Renderer.getCurrentSwapchainGeneration();
                    reloadFuture = minecraft.reloadResourcePacks();
                    if (reloadFuture == null) {
                        fail("reload_request_returned_null", "future=null", overlayPresent, noRender);
                        return;
                    }
                    actionDone = true;
                    Initializer.LOGGER.info("LIFECYCLE_RESOURCE_RELOAD_REQUEST accepted=true futureDone={} generationBefore={}",
                            reloadFuture.isDone(), reloadGenerationBefore);
                    passStage("reload_accepted");
                    beginStage(LifecycleValidationContract.Stage.RESOURCE_RELOAD_WAIT);
                } catch (RuntimeException exception) {
                    fail("reload_request_exception", exception.toString(), overlayPresent, noRender);
                }
            }
            return;
        }

        if (stage == LifecycleValidationContract.Stage.RESOURCE_RELOAD_WAIT) {
            if (!reloadFuture.isDone()) {
                return;
            }
            if (reloadFuture.isCompletedExceptionally()) {
                fail("reload_exceptional_completion", "futureExceptional=true", overlayPresent, noRender);
                return;
            }
            if (!reloadCompletionLogged) {
                reloadCompletionLogged = true;
                Initializer.LOGGER.info(
                        "LIFECYCLE_RESOURCE_RELOAD_FUTURE done=true exceptional=false generationAfter={} overlay={} screen={}",
                        Renderer.getCurrentSwapchainGeneration(), overlayPresent, screenName());
            }
            if (!overlayPresent) {
                beginStage(LifecycleValidationContract.Stage.RESOURCE_RELOAD_STABLE);
            }
            return;
        }

        if (stage == LifecycleValidationContract.Stage.RESOURCE_RELOAD_STABLE) {
            if (worldReady() && !overlayPresent && !noRender && stableFrames(RELOAD_STABLE_FRAMES)) {
                passStage("reload_stable");
                beginStage(LifecycleValidationContract.Stage.POST_RELOAD_WORLD);
            }
            return;
        }

        if (worldReady() && !overlayPresent && !noRender && stableFrames(RELOAD_STABLE_FRAMES)) {
            passStage("post_reload_world");
            reloadsCompleted++;
            Initializer.LOGGER.info("LIFECYCLE_RESOURCE_RELOAD_PASS ordinal={} target={} generation={}",
                    reloadsCompleted, RELOAD_TARGET, Renderer.getCurrentSwapchainGeneration());
            if (reloadsCompleted < RELOAD_TARGET) {
                startReload();
            } else if (scenario == LifecycleValidationContract.Scenario.RESOURCE_RELOAD) {
                startFinalStable();
            } else {
                startReconnect();
            }
        }
    }

    private void startReconnect() {
        beginStage(LifecycleValidationContract.Stage.LEAVE_WORLD_REQUEST);
    }

    private void tickReconnect(boolean overlayPresent, boolean noRender) {
        if (stage == LifecycleValidationContract.Stage.LEAVE_WORLD_REQUEST) {
            if (!actionDone) {
                disconnectingServer = minecraft.getSingleplayerServer();
                Initializer.LOGGER.info(
                        "LIFECYCLE_LEAVE_REQUEST normalClientFlow=clearLevel clientLevelBefore={} playerBefore={} serverRunningBefore={} dimensionBefore={}",
                        levelName(), minecraft.player != null, serverRunning(disconnectingServer),
                        levelDimension(minecraft.level));
                actionDone = true;
                insideVanillaLifecycleCall = true;
                try {
                    if (minecraft.level != null) {
                        minecraft.level.disconnect();
                    }
                    minecraft.clearLevel(new TitleScreen());
                    passStage("normal_leave_requested");
                    beginStage(LifecycleValidationContract.Stage.WAIT_TITLE);
                } catch (RuntimeException exception) {
                    fail("normal_leave_exception", exception.toString(), overlayPresent, noRender);
                } finally {
                    insideVanillaLifecycleCall = false;
                }
            }
            return;
        }

        if (stage == LifecycleValidationContract.Stage.WAIT_TITLE) {
            boolean rendererReset = WorldRenderer.getInstance() == null || WorldRenderer.getLevel() == null;
            if (minecraft.level == null && minecraft.player == null
                    && minecraft.screen instanceof TitleScreen
                    && !serverRunning(disconnectingServer) && rendererReset) {
                Initializer.LOGGER.info(
                        "LIFECYCLE_LEAVE_PASS clientLevelNull=true playerNull=true integratedServerRunning=false title=true rendererWorldReset=true");
                passStage("leave_to_title");
                beginStage(LifecycleValidationContract.Stage.REENTER_WORLD_REQUEST);
            }
            return;
        }

        if (stage == LifecycleValidationContract.Stage.REENTER_WORLD_REQUEST) {
            if (!actionDone) {
                actionDone = true;
                insideVanillaLifecycleCall = true;
                Initializer.LOGGER.info("LIFECYCLE_REENTER_REQUEST world={} screen={}", worldName, screenName());
                try {
                    minecraft.createWorldOpenFlows().loadLevel(minecraft.screen, worldName);
                    passStage("reenter_request_accepted");
                    beginStage(LifecycleValidationContract.Stage.REENTER_WORLD_WAIT);
                } catch (RuntimeException exception) {
                    fail("reenter_request_exception", exception.toString(), overlayPresent, noRender);
                } finally {
                    insideVanillaLifecycleCall = false;
                }
            }
            return;
        }

        if (stage == LifecycleValidationContract.Stage.REENTER_WORLD_WAIT) {
            if (worldReady() && levelDimension(minecraft.level).equals(Level.OVERWORLD.location().toString())
                    && !overlayPresent) {
                Initializer.LOGGER.info(
                        "LIFECYCLE_REENTER_LOADED level={} player=true integratedServerRunning={} rendererLevel={} swapchainGeneration={}",
                        levelName(), serverRunning(minecraft.getSingleplayerServer()),
                        WorldRenderer.getLevel() == minecraft.level, Renderer.getCurrentSwapchainGeneration());
                beginStage(LifecycleValidationContract.Stage.REENTER_WORLD_STABLE);
            }
            return;
        }

        if (worldReady() && !overlayPresent && !noRender && stableFrames(REENTRY_STABLE_FRAMES)) {
            passStage("second_stable_render");
            startFinalStable();
        }
    }

    private void startFinalStable() {
        beginStage(LifecycleValidationContract.Stage.FINAL_STABLE);
    }

    private void tickFinalStable(boolean overlayPresent, boolean noRender) {
        if (worldReady() && !overlayPresent && !noRender && stableFrames(REENTRY_STABLE_FRAMES)) {
            passStage("final_stable");
            beginStage(LifecycleValidationContract.Stage.SHUTDOWN_REQUEST);
        }
    }

    private void requestShutdown() {
        if (shutdownRequested) {
            return;
        }
        shutdownRequested = true;
        minecraft.setScreen(null);
        minecraft.options.pauseOnLostFocus = originalPauseOnLostFocus;
        if (minecraft.getWindow().getWidth() != initialWindowWidth
                || minecraft.getWindow().getHeight() != initialWindowHeight) {
            minecraft.getWindow().setWindowed(initialWindowWidth, initialWindowHeight);
            Renderer.scheduleSwapChainUpdate();
        }
        Initializer.LOGGER.info("LIFECYCLE_STAGE_PASS name=final_shutdown stableFrames={} validationDeltaErrors={} validationDeltaWarnings={}",
                LifecycleValidationContract.frameDelta(stageStartedFrame, rendererFrame()),
                validationErrorDelta(), validationWarningDelta());
        Initializer.LOGGER.info("VULKANMOD_LIFECYCLE_PASS scenario={} validationErrors={} validationWarnings={}",
                scenario, validationErrors(), validationWarnings());
        Initializer.LOGGER.info("VULKANMOD_RENDER_STATE_VALIDATION checks={} stateLeaks={} stackLeaks={}",
                RenderStateValidation.boundaryChecks(), RenderStateValidation.stateLeakDetections(),
                RenderStateValidation.stackLeakDetections());
        minecraft.stop();
    }

    private void tickDimensionProbe(long now, boolean overlayPresent, boolean noRender) {
        if (dimensionStage == DimensionStage.COMPLETE) {
            if (--dimensionShutdownDelayTicks <= 0) {
                shutdownRequested = true;
                minecraft.stop();
            }
            return;
        }
        if (dimensionStage == DimensionStage.SOURCE_STABLE) {
            if (worldReady() && !overlayPresent && stableFrames(WORLD_STABLE_FRAMES)) {
                dimensionSource = minecraft.level.dimension();
                dimensionInitialSource = dimensionSource;
                dimensionTarget = Level.NETHER;
                dimensionInitialX = minecraft.player.getX();
                dimensionInitialY = minecraft.player.getY();
                dimensionInitialZ = minecraft.player.getZ();
                dimensionInitialYaw = minecraft.player.getYRot();
                dimensionInitialPitch = minecraft.player.getXRot();
                Initializer.LOGGER.info("DIMENSION_EVENT source_stable timestampNanos={} dimension={}", now, dimensionSource.location());
                beginDimensionStage(DimensionStage.SERVER_TELEPORT_REQUESTED);
            }
            return;
        }

        MinecraftServer server = minecraft.getSingleplayerServer();
        ServerPlayer serverPlayer = server == null || minecraft.player == null
                ? null : server.getPlayerList().getPlayer(minecraft.player.getUUID());
        ResourceKey<Level> serverDimension = serverPlayer == null ? null : serverPlayer.serverLevel().dimension();

        if (dimensionStage == DimensionStage.SERVER_TELEPORT_REQUESTED) {
            if (!dimensionActionDone) {
                dimensionActionDone = true;
                dimensionRequestNanos = now;
                Initializer.LOGGER.info("DIMENSION_EVENT server_teleport_start timestampNanos={} leg={} source={} target={}",
                        now, dimensionLeg, dimensionSource.location(), dimensionTarget.location());
                if (server == null || serverPlayer == null) {
                    failDimension("VANILLA_TRANSITION_FAILURE", "integrated server/player unavailable", overlayPresent, noRender);
                    return;
                }
                ServerLevel targetLevel = server.getLevel(dimensionTarget);
                if (targetLevel == null) {
                    failDimension("VANILLA_TRANSITION_FAILURE", "target ServerLevel unavailable", overlayPresent, noRender);
                    return;
                }
                double targetX = dimensionReturnLeg ? dimensionInitialX : 0.5D;
                double targetY = dimensionReturnLeg ? dimensionInitialY : 80.0D;
                double targetZ = dimensionReturnLeg ? dimensionInitialZ : 0.5D;
                server.execute(() -> {
                    serverPlayer.teleportTo(targetLevel, targetX, targetY, targetZ,
                            dimensionReturnLeg ? dimensionInitialYaw : serverPlayer.getYRot(),
                            dimensionReturnLeg ? dimensionInitialPitch : serverPlayer.getXRot());
                    dimensionServerChangedNanos = System.nanoTime();
                    Initializer.LOGGER.info("DIMENSION_EVENT server_player_changed_dimension timestampNanos={} leg={} target={}",
                            dimensionServerChangedNanos, dimensionLeg, serverPlayer.serverLevel().dimension().location());
                });
            }
            if (dimensionTarget.equals(serverDimension)) {
                dimensionLastEvent = "server_player_changed_dimension";
                beginDimensionStage(DimensionStage.SERVER_PLAYER_CHANGED_DIMENSION);
            }
            return;
        }

        if (dimensionStage == DimensionStage.SERVER_PLAYER_CHANGED_DIMENSION) {
            if (minecraft.level == null || !dimensionSource.equals(minecraft.level.dimension())) {
                dimensionClientDetachObserved = minecraft.level == null;
                dimensionLastEvent = "client_transition_started";
                Initializer.LOGGER.info("DIMENSION_EVENT client_transition_started timestampNanos={} oldLevelDetached={} currentLevel={}",
                        now, dimensionClientDetachObserved, levelName());
                beginDimensionStage(DimensionStage.CLIENT_TRANSITION_STARTED);
            }
            return;
        }

        if (dimensionStage == DimensionStage.CLIENT_TRANSITION_STARTED) {
            if (minecraft.level != null && dimensionTarget.equals(minecraft.level.dimension())) {
                dimensionLastEvent = "client_level_target";
                Initializer.LOGGER.info("DIMENSION_EVENT client_level_target timestampNanos={} dimension={} oldLevelDetached={}",
                        now, minecraft.level.dimension().location(), dimensionClientDetachObserved);
                beginDimensionStage(DimensionStage.CLIENT_LEVEL_TARGET);
            }
            return;
        }

        if (dimensionStage == DimensionStage.CLIENT_LEVEL_TARGET) {
            if (minecraft.player != null && dimensionTarget.equals(minecraft.player.level().dimension())) {
                dimensionLastEvent = "player_target";
                Initializer.LOGGER.info("DIMENSION_EVENT player_target timestampNanos={} dimension={}",
                        now, minecraft.player.level().dimension().location());
                beginDimensionStage(DimensionStage.PLAYER_TARGET);
            }
            return;
        }

        if (dimensionStage == DimensionStage.PLAYER_TARGET) {
            ClientLevel rendererLevel = WorldRenderer.getInstance() == null ? null : WorldRenderer.getLevel();
            if (rendererLevel != null && dimensionTarget.equals(rendererLevel.dimension())) {
                dimensionRendererTargetObserved = true;
                dimensionLastEvent = "renderer_level_target";
                Initializer.LOGGER.info("DIMENSION_EVENT renderer_level_target timestampNanos={} dimension={} rendererGeneration={} swapchainGeneration={}",
                        now, rendererLevel.dimension().location(), Renderer.getCurrentSwapchainGeneration(),
                        Renderer.getCurrentSwapchainGeneration());
                dimensionTargetFrame = rendererFrame();
                beginDimensionStage(DimensionStage.RENDERER_LEVEL_TARGET);
            }
            return;
        }

        if (dimensionStage == DimensionStage.RENDERER_LEVEL_TARGET) {
            if (dimensionTargetFrame >= 0 && rendererFrame() > dimensionTargetFrame) {
                dimensionLastEvent = "first_target_render_submission";
                Initializer.LOGGER.info("DIMENSION_EVENT first_target_render_submission timestampNanos={} frameSerial={} dimension={}",
                        now, rendererFrame(), levelDimension(minecraft.level));
                beginDimensionStage(DimensionStage.TARGET_STABLE_FRAMES);
            }
            return;
        }

        if (dimensionStage == DimensionStage.TARGET_STABLE_FRAMES
                && !overlayPresent && !noRender && dimensionStableFrames(REENTRY_STABLE_FRAMES)) {
            dimensionLastEvent = "stable_target_render";
            Initializer.LOGGER.info("DIMENSION_EVENT stable_target_render timestampNanos={} stableFrames={} dimension={} lastEvent={}",
                    now, LifecycleValidationContract.frameDelta(dimensionStageStartedFrame, rendererFrame()),
                    levelDimension(minecraft.level), dimensionLastEvent);
            if (!dimensionReturnLeg) {
                dimensionReturnLeg = true;
                dimensionLeg = 2;
                dimensionSource = dimensionTarget;
                dimensionTarget = dimensionInitialSource;
                Initializer.LOGGER.info(
                        "DIMENSION_EVENT return_leg_start timestampNanos={} source={} target={} firstLegStable=true",
                        now, dimensionSource.location(), dimensionTarget.location());
                beginDimensionStage(DimensionStage.SERVER_TELEPORT_REQUESTED);
                return;
            }
            Initializer.LOGGER.info("DIMENSION_PROBE_RESULT classification=PASS lastConfirmedEvent={} requestTimestampNanos={} serverTeleportTimestampNanos={} clientTargetTimestampNanos={} firstRenderFrame={}",
                    dimensionLastEvent, dimensionRequestNanos, dimensionServerChangedNanos, now, dimensionTargetFrame);
            Initializer.LOGGER.info("DIMENSION_PROBE_CYCLE source={} via={} return={} legs=2",
                    dimensionInitialSource.location(), Level.NETHER.location(), dimensionInitialSource.location());
            Initializer.LOGGER.info("VULKANMOD_DIMENSION_PROBE_PASS");
            minecraft.options.pauseOnLostFocus = originalPauseOnLostFocus;
            // Let one completed world render settle before requesting normal
            // client shutdown. This is deliberately a tiny bounded drain:
            // the probe marker is already terminal, and a long frame-based
            // delay can outlive the launcher watchdog on slow validation
            // clients and turn a successful probe into a false process
            // timeout.
            dimensionShutdownDelayTicks = 2;
            dimensionStage = DimensionStage.COMPLETE;
        }
    }

    private void beginDimensionStage(DimensionStage next) {
        dimensionStage = next;
        dimensionStageStartedNanos = System.nanoTime();
        dimensionStageStartedFrame = rendererFrame();
        stageStartedFrame = dimensionStageStartedFrame;
        stageStartedNanos = dimensionStageStartedNanos;
        stageStartedTick = ticks;
        dimensionActionDone = false;
        if (next == DimensionStage.SERVER_TELEPORT_REQUESTED) {
            dimensionTargetFrame = -1L;
            dimensionServerChangedNanos = 0L;
        }
        Initializer.LOGGER.info("DIMENSION_STAGE_BEGIN name={} frameSerial={} level={} player={} rendererLevel={} serverRunning={}",
                next.markerName, rendererFrame(), levelName(), minecraft.player != null,
                WorldRenderer.getInstance() != null && WorldRenderer.getLevel() != null,
                serverRunning(minecraft.getSingleplayerServer()));
        GlCompatRuntime.lifecycleCheckpoint("dimension:" + next.markerName);
    }

    private void failDimension(String classification, String reason, boolean overlayPresent, boolean noRender) {
        Initializer.LOGGER.error("DIMENSION_PROBE_RESULT classification={} reason={} lastConfirmedEvent={} level={} player={} overlay={} noRender={}",
                classification, reason, dimensionLastEvent, levelName(), minecraft.player != null, overlayPresent, noRender);
        Initializer.LOGGER.info("DIMENSION_PROBE_CLASSIFICATION {}", classification);
        fail("dimension_probe", reason + " classification=" + classification, overlayPresent, noRender);
    }

    private String classifyDimensionTimeout() {
        if (dimensionStage == DimensionStage.SERVER_TELEPORT_REQUESTED
                || dimensionStage == DimensionStage.SERVER_PLAYER_CHANGED_DIMENSION) {
            return "VANILLA_TRANSITION_FAILURE";
        }
        if (dimensionStage == DimensionStage.CLIENT_TRANSITION_STARTED
                || dimensionStage == DimensionStage.CLIENT_LEVEL_TARGET) {
            return "VANILLA_TRANSITION_FAILURE";
        }
        if (dimensionStage == DimensionStage.PLAYER_TARGET
                || dimensionStage == DimensionStage.RENDERER_LEVEL_TARGET
                || dimensionStage == DimensionStage.TARGET_STABLE_FRAMES) {
            return "RENDERER_LIFECYCLE_FAILURE";
        }
        return "UNKNOWN";
    }

    private void beginStage(LifecycleValidationContract.Stage next) {
        stage = next;
        stageStartedNanos = System.nanoTime();
        stageStartedTick = ticks;
        stageStartedFrame = rendererFrame();
        actionDone = false;
        validationErrorsBefore = validationErrors();
        validationWarningsBefore = validationWarnings();
        Initializer.LOGGER.info(
                "LIFECYCLE_STAGE_BEGIN name={} scenario={} tick={} frameSerial={} validationErrorsBefore={} validationWarningsBefore={} state={}",
                next.markerName(), scenario, ticks, stageStartedFrame,
                validationErrorsBefore, validationWarningsBefore, compactState());
        GlCompatRuntime.lifecycleCheckpoint("stage-begin:" + next.markerName());
    }

    private void passStage(String reason) {
        Initializer.LOGGER.info(
                "LIFECYCLE_STAGE_PASS name={} reason={} stableFrames={} validationDeltaErrors={} validationDeltaWarnings={} frameSerial={} state={}",
                stage.markerName(), reason,
                LifecycleValidationContract.frameDelta(stageStartedFrame, rendererFrame()),
                validationErrorDelta(), validationWarningDelta(), rendererFrame(), compactState());
        GlCompatRuntime.lifecycleCheckpoint("stage-pass:" + stage.markerName());
    }

    private void heartbeatIfDue(long now, boolean overlayPresent, boolean noRender) {
        if (now - lastHeartbeatNanos < HEARTBEAT_INTERVAL_NANOS && lastHeartbeatNanos != 0L) {
            return;
        }
        lastHeartbeatNanos = now;
        String prefix = dimensionProbe ? "DIMENSION_HEARTBEAT" : "LIFECYCLE_HEARTBEAT";
        Initializer.LOGGER.info(
                "{} stage={} ticks={} wallMs={} screen={} overlay={} level={} player={} noRender={} window={}x{} swapchainGeneration={} imageCount={} framesInFlight={} rendererRecording={} acquiredImage={} frameSerial={} rendererGeneration={} integratedServerRunning={} serverPlayerDimension={} rendererLevel={} retirementPending={} liveBuffers={} liveImages={}",
                prefix, dimensionProbe ? dimensionStage.markerName : stage.markerName(), ticks,
                (now - startedNanos) / 1_000_000L, screenName(), overlayPresent, levelName(), minecraft.player != null,
                noRender, minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight(),
                Renderer.getCurrentSwapchainGeneration(), swapchainImageCount(), Renderer.getFramesNum(),
                Renderer.getInstance() != null && Renderer.isRecording(),
                Renderer.hasAcquiredSwapchainImage() ? Renderer.getCurrentImage() : -1,
                rendererFrame(), Renderer.getCurrentSwapchainGeneration(), serverRunning(minecraft.getSingleplayerServer()),
                serverPlayerDimension(), WorldRenderer.getInstance() != null && WorldRenderer.getLevel() != null,
                retirementPending(), liveBuffers(), liveImages());
    }

    private void fail(String reason, String details, boolean overlayPresent, boolean noRender) {
        if (failed || shutdownRequested) {
            return;
        }
        failed = true;
        Initializer.LOGGER.error("LIFECYCLE_STAGE_FAIL name={} reason={} details={} state={} overlay={} noRender={}",
                stage.markerName(), reason, details, compactState(), overlayPresent, noRender);
        Initializer.LOGGER.info("VULKANMOD_LIFECYCLE_FAIL scenario={} validationErrors={} validationWarnings={}",
                scenario, validationErrors(), validationWarnings());
        Initializer.LOGGER.info("VULKANMOD_RENDER_STATE_VALIDATION checks={} stateLeaks={} stackLeaks={}",
                RenderStateValidation.boundaryChecks(), RenderStateValidation.stateLeakDetections(),
                RenderStateValidation.stackLeakDetections());
        try {
            minecraft.setScreen(null);
            minecraft.options.pauseOnLostFocus = originalPauseOnLostFocus;
            if (minecraft.getWindow().getWidth() != initialWindowWidth
                    || minecraft.getWindow().getHeight() != initialWindowHeight) {
                minecraft.getWindow().setWindowed(initialWindowWidth, initialWindowHeight);
                Renderer.scheduleSwapChainUpdate();
            }
        } catch (RuntimeException cleanupException) {
            Initializer.LOGGER.warn("LIFECYCLE_CLEANUP_FAILED reason={}", cleanupException.toString());
        }
        minecraft.stop();
    }

    private boolean stableFrames(int requiredFrames) {
        return LifecycleValidationContract.frameProgressed(stageStartedFrame, rendererFrame(), requiredFrames);
    }

    private boolean dimensionStableFrames(int requiredFrames) {
        return LifecycleValidationContract.frameProgressed(
                dimensionStageStartedFrame, rendererFrame(), requiredFrames);
    }

    private boolean worldReady() {
        return minecraft.level != null && minecraft.player != null
                && minecraft.getSingleplayerServer() != null;
    }

    private long rendererFrame() {
        Renderer renderer = Renderer.getInstance();
        return renderer == null ? -1L : renderer.getFrameSerial();
    }

    private String screenName() {
        return minecraft.screen == null ? "null" : minecraft.screen.getClass().getName();
    }

    private String levelName() {
        return minecraft.level == null ? "<none>" : minecraft.level.dimension().location().toString();
    }

    private String levelDimension(ClientLevel level) {
        return level == null ? "<none>" : level.dimension().location().toString();
    }

    private String serverPlayerDimension() {
        MinecraftServer server = minecraft.getSingleplayerServer();
        ServerPlayer serverPlayer = server == null || minecraft.player == null
                ? null : server.getPlayerList().getPlayer(minecraft.player.getUUID());
        return serverPlayer == null ? "<none>" : serverPlayer.serverLevel().dimension().location().toString();
    }

    private static boolean serverRunning(MinecraftServer server) {
        return server != null && server.getRunningThread() != null && server.getRunningThread().isAlive();
    }

    private int swapchainImageCount() {
        Renderer renderer = Renderer.getInstance();
        if (renderer == null) {
            return -1;
        }
        SwapChain swapChain = renderer.getSwapChain();
        return swapChain == null ? -1 : swapChain.getImagesNum();
    }

    private int retirementPending() {
        MemoryManager manager = MemoryManager.getInstance();
        return manager == null ? -1 : manager.pendingRetirementCount();
    }

    private int liveBuffers() {
        MemoryManager manager = MemoryManager.getInstance();
        return manager == null ? -1 : manager.liveBufferCount();
    }

    private int liveImages() {
        MemoryManager manager = MemoryManager.getInstance();
        return manager == null ? -1 : manager.liveImageCount();
    }

    private String compactState() {
        return "screen=" + screenName() + ",level=" + levelName() + ",player=" + (minecraft.player != null)
                + ",frame=" + rendererFrame() + ",rendererGeneration=" + Renderer.getCurrentSwapchainGeneration()
                + ",stateLeaks=" + RenderStateValidation.stateLeakDetections()
                + ",stackLeaks=" + RenderStateValidation.stackLeakDetections();
    }

    private int validationErrors() {
        return VulkanValidationProbe.errorCount();
    }

    private int validationWarnings() {
        return VulkanValidationProbe.warningCount();
    }

    private int validationErrorDelta() {
        return Math.max(0, validationErrors() - (int) validationErrorsBefore);
    }

    private int validationWarningDelta() {
        return Math.max(0, validationWarnings() - (int) validationWarningsBefore);
    }

    private static LifecycleValidationContract.Stage guiStage(int index) {
        return switch (index) {
            case 0 -> LifecycleValidationContract.Stage.GUI_INVENTORY;
            case 1 -> LifecycleValidationContract.Stage.GUI_CHAT;
            case 2 -> LifecycleValidationContract.Stage.GUI_PAUSE;
            case 3 -> LifecycleValidationContract.Stage.GUI_OPTIONS;
            default -> throw new IllegalArgumentException("invalid GUI index " + index);
        };
    }
}
