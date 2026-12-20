package net.vulkanmod.dev;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.invalidation.ExternalVisualInvalidationService;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Development-only real client/server invalidation scenarios. It is inert unless
 * explicitly enabled and never references Create classes directly.
 */
public final class ExternalVisualInvalidationRuntimeProbe {
    private static final boolean ACTIVE = Boolean.getBoolean("vulkanmod.devExternalInvalidationProbe");
    private static final String CASE = System.getProperty("vulkanmod.devExternalInvalidationCase", "chest")
            .trim().toLowerCase(Locale.ROOT);
    private static final String STAGE = System.getProperty("vulkanmod.devExternalInvalidationStage", "after")
            .trim().toLowerCase(Locale.ROOT);

    private static boolean fixtureRequested;
    private static boolean fixtureReady;
    private static boolean mutationRequested;
    private static boolean completed;
    private static int frames;
    private static BlockPos origin;
    private static BlockEntity fixtureBlockEntity;
    private static ExternalVisualInvalidationService.Snapshot baseline;
    private static long buildGenerationBefore = -1L;
    private static int compiledBeBefore = -1;
    private static BlockPos serviceTarget;

    private ExternalVisualInvalidationRuntimeProbe() {
    }

    public static void tick() {
        if (!ACTIVE || completed) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            return;
        }
        MinecraftServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            fail("an integrated server is required for the real mutation path");
        }
        if (!fixtureRequested) {
            requestFixture(server, minecraft);
            return;
        }
        if (!fixtureReady) {
            if (fixtureVisible(minecraft.level)) {
                fixtureReady = true;
                baseline = ExternalVisualInvalidationService.snapshot();
                RenderSection section = WorldRenderer.getInstance().getSectionGrid() == null ? null
                        : WorldRenderer.getInstance().getSectionGrid().getSectionAtBlockPos(origin);
                RenderSection residentSection = WorldRenderer.getInstance().getSectionGrid() == null ? null
                        : WorldRenderer.getInstance().getSectionGrid().getSectionIfResident(
                        sectionX(origin), sectionY(origin), sectionZ(origin));
                if (section != null) {
                    buildGenerationBefore = section.buildGeneration();
                    compiledBeBefore = section.getCompiledSection().getBlockEntities().size();
                }
                fixtureBlockEntity = minecraft.level.getBlockEntity(origin);
                Initializer.LOGGER.info("VULKANMOD_INVALIDATION_FIXTURE_READY case={} pos={} section={},{},{} be={} state={}",
                        CASE, origin, sectionX(origin), sectionY(origin), sectionZ(origin),
                        describe(minecraft.level.getBlockEntity(origin)), blockId(minecraft.level.getBlockState(origin)));
                Initializer.LOGGER.info("VULKANMOD_INVALIDATION_RESIDENT_DIAGNOSTIC requested={},{},{} unsafe={} strict={}",
                        sectionX(origin), sectionY(origin), sectionZ(origin), describeSection(section), describeSection(residentSection));
            }
            return;
        }

        if (minecraft.screen != null) {
            return;
        }
        focusFixture(minecraft);
        frames++;
        if ("before".equals(STAGE) && frames >= 90) {
            finish(minecraft, "before");
            return;
        }
        if ("dedup".equals(CASE) || "offgrid".equals(CASE) || "worker".equals(CASE)) {
            runServiceContract(minecraft);
            return;
        }

        if (!mutationRequested && frames >= 45) {
            mutationRequested = true;
            requestMutation(server, minecraft.player.getUUID());
            return;
        }
        if (mutationRequested && frames >= 90 && mutationVisible(minecraft.level)) {
            if (frames % 30 == 0) {
                logCleanupWait();
            }
            if (!isBlockEntityCase() || !compiledOldIdentityPresent()) {
                finish(minecraft, "after");
            } else if (frames >= 300) {
                fail("compiled block-entity list retained the removed identity after 300 frames");
            }
        }
    }

    private static void requestFixture(MinecraftServer server, Minecraft minecraft) {
        ServerPlayer clientPlayer = server.getPlayerList().getPlayer(minecraft.player.getUUID());
        if (clientPlayer == null) {
            return;
        }
        int sectionX = Math.floorDiv(clientPlayer.blockPosition().getX(), 16);
        int sectionZ = Math.floorDiv(clientPlayer.blockPosition().getZ(), 16);
        origin = new BlockPos(sectionX * 16 + 8, clientPlayer.blockPosition().getY() + 1, sectionZ * 16 + 8);
        ExternalVisualInvalidationService.setDiagnosticCenter(origin);
        fixtureRequested = true;
        String playerId = clientPlayer.getStringUUID();
        server.execute(() -> placeFixture(server, playerId));
    }

    private static void placeFixture(MinecraftServer server, String playerId) {
        ServerPlayer player = server.getPlayerList().getPlayer(java.util.UUID.fromString(playerId));
        if (player == null) {
            return;
        }
        ServerLevel level = player.serverLevel();
        clearArea(level, origin);
        if ("stone".equals(CASE) || "dedup".equals(CASE) || "offgrid".equals(CASE)
                || "worker".equals(CASE)) {
            level.setBlock(origin, Blocks.STONE.defaultBlockState(), 3);
        } else if ("chest".equals(CASE)) {
            level.setBlock(origin.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(origin, Blocks.CHEST.defaultBlockState(), 3);
        } else {
            placeCreateFixture(level, CASE, origin);
        }
        player.setYRot(180.0F);
        player.setXRot(8.0F);
        Initializer.LOGGER.info("VULKANMOD_INVALIDATION_FIXTURE_PLACED case={} pos={} state={} be={}",
                CASE, origin, blockId(level.getBlockState(origin)), describe(level.getBlockEntity(origin)));
    }

    private static void placeCreateFixture(ServerLevel level, String name, BlockPos pos) {
        Block block = registeredBlock(name);
        if (block == Blocks.AIR) {
            fail("missing Create fixture block create:" + name);
        }
        if ("belt".equals(name)) {
            BlockState start = setProperty(block.defaultBlockState(), "part", "start");
            start = setProperty(start, "slope", "horizontal");
            start = setProperty(start, "facing", "east");
            BlockState end = setProperty(block.defaultBlockState(), "part", "end");
            end = setProperty(end, "slope", "horizontal");
            end = setProperty(end, "facing", "east");
            level.setBlock(pos, start, 3);
            level.setBlock(pos.east(), end, 3);
            try {
                Class<?> beltBlock = Class.forName("com.simibubi.create.content.kinetics.belt.BeltBlock");
                Method initBelt = beltBlock.getMethod("initBelt", Level.class, BlockPos.class);
                initBelt.invoke(null, level, pos);
            } catch (ReflectiveOperationException exception) {
                fail("Create belt construction API failed: " + exception);
            }
            BlockEntity controller = level.getBlockEntity(pos);
            Initializer.LOGGER.info("VULKANMOD_INVALIDATION_BELT_STATE controller={} lengthField={}",
                    describe(controller), readField(controller, "beltLength"));
            return;
        }
        if ("mechanical_mixer".equals(name)) {
            Block basin = registeredBlock("basin");
            if (basin != Blocks.AIR) {
                level.setBlock(pos.below(), basin.defaultBlockState(), 3);
            }
        }
        if ("mechanical_press".equals(name)) {
            Block basin = registeredBlock("basin");
            if (basin != Blocks.AIR) {
                level.setBlock(pos.below(), basin.defaultBlockState(), 3);
            }
        }
        level.setBlock(pos, block.defaultBlockState(), 3);
        if ("rope_pulley".equals(name)) {
            Block rope = registeredBlock("rope");
            if (rope != Blocks.AIR) {
                level.setBlock(pos.below(), rope.defaultBlockState(), 3);
            }
        }
    }

    private static void requestMutation(MinecraftServer server, java.util.UUID playerId) {
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                return;
            }
            ServerLevel level = player.serverLevel();
            BlockEntity old = level.getBlockEntity(origin);
            boolean replace = "replace".equals(STAGE);
            level.setBlock(origin, replace ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
            Initializer.LOGGER.info("VULKANMOD_INVALIDATION_MUTATION case={} pos={} replacement={} oldBE={} oldRemoved={} newState={} newBE={}",
                    CASE, origin, replace, describe(old), old != null && old.isRemoved(),
                    blockId(level.getBlockState(origin)), describe(level.getBlockEntity(origin)));
        });
    }

    private static void focusFixture(Minecraft minecraft) {
        minecraft.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(origin));
    }

    private static void runServiceContract(Minecraft minecraft) {
        if (frames != 1) {
            if (frames >= 4) {
                finish(minecraft, CASE);
            }
            return;
        }
        if ("dedup".equals(CASE)) {
            serviceTarget = residentDiagnosticTarget(minecraft);
            for (int i = 0; i < 100; i++) {
                ExternalVisualInvalidationService.invalidateBlock(minecraft.level, serviceTarget);
            }
        } else if ("offgrid".equals(CASE)) {
            int x = sectionX(origin) + 10000;
            int z = sectionZ(origin) - 10000;
            ExternalVisualInvalidationService.invalidateSection(minecraft.level, x, sectionY(origin), z);
        } else {
            serviceTarget = residentDiagnosticTarget(minecraft);
            Thread worker = new Thread(() -> ExternalVisualInvalidationService.invalidateBlock(minecraft.level, serviceTarget),
                    "vulkanmod-phase7-invalidation-worker");
            worker.start();
            try {
                worker.join(1000L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                fail("worker invalidation interrupted");
            }
        }
    }

    private static BlockPos residentDiagnosticTarget(Minecraft minecraft) {
        return origin;
    }

    private static String describeSection(RenderSection section) {
        return section == null ? "null" : (section.xOffset() >> 4) + "," + (section.yOffset() >> 4) + "," + (section.zOffset() >> 4);
    }

    private static boolean fixtureVisible(Level level) {
        if ("belt".equals(CASE)) {
            BlockEntity controller = level.getBlockEntity(origin);
            return controller != null && readField(controller, "beltLength") instanceof Number number && number.intValue() > 0;
        }
        return !level.getBlockState(origin).isAir() && level.getBlockEntity(origin) != null
                || ("stone".equals(CASE) || "dedup".equals(CASE) || "offgrid".equals(CASE)
                || "worker".equals(CASE)) && !level.getBlockState(origin).isAir();
    }

    private static boolean mutationVisible(Level level) {
        boolean removed = level.getBlockState(origin).isAir() && level.getBlockEntity(origin) == null;
        if ("replace".equals(STAGE)) {
            removed = level.getBlockState(origin).is(Blocks.STONE) && level.getBlockEntity(origin) == null;
        }
        return removed;
    }

    private static boolean isBlockEntityCase() {
        return fixtureBlockEntity != null;
    }

    private static boolean compiledOldIdentityPresent() {
        if (fixtureBlockEntity == null || WorldRenderer.getInstance().getSectionGrid() == null) {
            return false;
        }
        RenderSection section = WorldRenderer.getInstance().getSectionGrid().getSectionAtBlockPos(origin);
        if (section == null) {
            return false;
        }
        for (BlockEntity entity : section.getCompiledSection().getBlockEntities()) {
            if (entity == fixtureBlockEntity) {
                return true;
            }
        }
        return false;
    }

    private static void logCleanupWait() {
        if (WorldRenderer.getInstance().getSectionGrid() == null) {
            return;
        }
        RenderSection section = WorldRenderer.getInstance().getSectionGrid().getSectionAtBlockPos(origin);
        if (section != null) {
            Initializer.LOGGER.info("VULKANMOD_INVALIDATION_CLEANUP_WAIT frame={} generation={} dirty={} containsBE={} compiledBE={} oldIdentityPresent={}",
                    frames, section.buildGeneration(), section.isDirty(), section.containsBlockEntities(),
                    section.getCompiledSection().getBlockEntities().size(), compiledOldIdentityPresent());
        }
    }

    private static void finish(Minecraft minecraft, String resultStage) {
        if (completed) {
            return;
        }
        completed = true;
        RenderSection section = null;
        if (WorldRenderer.getInstance().getSectionGrid() != null) {
            section = WorldRenderer.getInstance().getSectionGrid().getSectionAtBlockPos(origin);
        }
        ExternalVisualInvalidationService.Snapshot snapshot = ExternalVisualInvalidationService.snapshot();
        int compiledBeCount = section == null ? -1 : section.getCompiledSection().getBlockEntities().size();
        boolean oldInCompiled = false;
        String compiledTypes = "none";
        if (section != null) {
            StringBuilder types = new StringBuilder();
            for (BlockEntity entity : section.getCompiledSection().getBlockEntities()) {
                oldInCompiled |= entity == fixtureBlockEntity;
                if (types.length() > 0) {
                    types.append(',');
                }
                types.append(entity.getClass().getSimpleName()).append('@')
                        .append(entity.getBlockPos());
            }
            compiledTypes = types.toString();
        }
        Initializer.LOGGER.info("VULKANMOD_INVALIDATION_CASE_PASS case={} stage={} frames={} sectionGenerationBefore={} sectionGenerationAfter={} compiledBECount={} staleAttempts={} staleSuppressed={} requestsBlock={} requestsBE={} deduplicated={} resident={} notResident={}",
                CASE, resultStage, frames, buildGenerationBefore,
                section == null ? -1 : section.buildGeneration(), compiledBeCount,
                snapshot.staleBeRenderAttempts(), snapshot.staleBeRendersSuppressed(),
                snapshot.requestsBlock(), snapshot.requestsBlockEntity(), snapshot.deduplicatedRequests(),
                snapshot.residentSectionsDirtied(), snapshot.notResidentSections());
        Initializer.LOGGER.info("VULKANMOD_INVALIDATION_COMPILED_BE oldIdentityPresent={} entries={}", oldInCompiled, compiledTypes);
        Initializer.LOGGER.info("VULKANMOD_EXTERNAL_INVALIDATION_SUMMARY requestsBlock={} requestsSection={} requestsArea={} requestsBlockEntity={} requestsChunk={} deduplicated={} uniqueQueueMax={} residentSectionsDirtied={} notResidentSections={} staleWorldRequestsDropped={} staleBeRenderAttempts={} staleBeRendersSuppressed={} fullRebuildFallbacks={} drainCount={} virtualWorldIgnored={} nonRenderThreadDrainAttempts={}",
                snapshot.requestsBlock(), snapshot.requestsSection(), snapshot.requestsArea(), snapshot.requestsBlockEntity(),
                snapshot.requestsChunk(), snapshot.deduplicatedRequests(), snapshot.maxQueueSize(),
                snapshot.residentSectionsDirtied(), snapshot.notResidentSections(), snapshot.staleWorldRequestsDropped(),
                snapshot.staleBeRenderAttempts(), snapshot.staleBeRendersSuppressed(), snapshot.fullRebuildFallbacks(),
                snapshot.drainCount(), snapshot.virtualWorldIgnored(), snapshot.nonRenderThreadDrainAttempts());
        System.setProperty("vulkanmod.devScreenCaptureReady", "true");
        Initializer.LOGGER.info("VULKANMOD_INVALIDATION_VISUAL_CAPTURE_READY case={} stage={}", CASE, resultStage);
        if (!Boolean.getBoolean("vulkanmod.devScreenCapture")) {
            minecraft.stop();
            System.exit(0);
        }
    }

    private static void clearArea(ServerLevel level, BlockPos center) {
        for (int x = -3; x <= 4; x++) {
            for (int y = -2; y <= 4; y++) {
                for (int z = -3; z <= 4; z++) {
                    level.setBlock(center.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static Block registeredBlock(String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("create", path);
        Block block = BuiltInRegistries.BLOCK.get(id);
        return BuiltInRegistries.BLOCK.getKey(block).equals(id) ? block : Blocks.AIR;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setProperty(BlockState state, String name, String value) {
        Property property = state.getBlock().getStateDefinition().getProperty(name);
        if (property == null) {
            fail("fixture block has no property " + name + ": " + blockId(state));
        }
        java.util.Optional<?> selectedValue = property.getValue(value);
        if (selectedValue.isEmpty()) {
            fail("invalid " + name + "=" + value);
        }
        Comparable selected = (Comparable) selectedValue.get();
        return state.setValue(property, selected);
    }

    private static String blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    private static String describe(BlockEntity entity) {
        return entity == null ? "null" : entity.getClass().getSimpleName()
                + "@" + Integer.toHexString(System.identityHashCode(entity));
    }

    private static Object readField(Object object, String name) {
        if (object == null) {
            return null;
        }
        try {
            java.lang.reflect.Field field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException exception) {
            return "unavailable";
        }
    }

    private static int sectionX(BlockPos pos) {
        return Math.floorDiv(pos.getX(), 16);
    }

    private static int sectionY(BlockPos pos) {
        return Math.floorDiv(pos.getY(), 16);
    }

    private static int sectionZ(BlockPos pos) {
        return Math.floorDiv(pos.getZ(), 16);
    }

    private static void fail(String reason) {
        Initializer.LOGGER.error("VULKANMOD_EXTERNAL_INVALIDATION_FAIL reason={}", reason);
        throw new IllegalStateException(reason);
    }
}
