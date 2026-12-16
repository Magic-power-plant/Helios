package net.vulkanmod.dev;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.PipelineManager;
import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.buffer.AreaBuffer;
import net.vulkanmod.render.chunk.WorldRenderer;
import net.vulkanmod.render.chunk.buffer.DrawBuffers;
import net.vulkanmod.render.chunk.build.UploadBuffer;
import net.vulkanmod.render.vertex.TerrainGeometryEncoding;
import net.vulkanmod.render.vertex.TerrainRenderType;
import net.vulkanmod.vulkan.Renderer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** One-ice-block fixture and observations, restricted to an isolated DEV world. */
public final class IceWaterProbe {
    private static final String KIND = System.getProperty("vulkanmod.devCameraSequenceKind", "");
    public static final boolean USERLIKE = Boolean.getBoolean("vulkanmod.devMode")
            && "water_surface_ice_userlike".equals(KIND);
    public static final boolean BORDER = Boolean.getBoolean("vulkanmod.devMode")
            && ("water_surface_ice_border".equals(KIND) || USERLIKE);
    public static final boolean ACTIVE = Boolean.getBoolean("vulkanmod.devMode")
            && ("water_surface_ice".equals(KIND) || BORDER);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Set<String> BINDINGS = new HashSet<>();
    private static final Set<String> VERTEX_AUDITS = new HashSet<>();
    private static final Set<String> SUBMISSION_AUDITS = new HashSet<>();
    private static final Set<String> AREA_AUDITS = new HashSet<>();
    private static final boolean DEBUG_CHUNK_PARITY = Boolean.parseBoolean(
            System.getProperty("vulkanmod.devIceChunkParity", "false"));
    private static BlockPos ice;
    private static String step = "initial";
    private static long submissionFrame = Long.MIN_VALUE;
    private static boolean chunkBordersOn;

    public static void prepare(double x,double y,double z) {
        if (!Files.isRegularFile(Path.of(System.getProperty("vulkanmod.devWorldSnapshot","missing"),"level.dat")))
            throw new IllegalStateException("Ice fixture requires world snapshot");
        ice = new BlockPos(Math.floorDiv((int)Math.floor(x),128)*128+64,
                (int)Math.floor(y)+32,Math.floorDiv((int)Math.floor(z),128)*128+64);
        var server=Minecraft.getInstance().getSingleplayerServer();
        server.submit(()->{
            var world=server.overworld();
            world.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING).set(0,server);
            world.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false,server);
            world.setDayTime(6000);
            int naturalFrozenBefore = 0;
            for (int dx = -128; dx <= 128; dx++) for (int dz = -128; dz <= 128; dz++) {
                if (world.getBlockState(ice.offset(dx, 0, dz)).is(Blocks.ICE)) naturalFrozenBefore++;
            }
            for(int dx=-80;dx<80;dx++) for(int dz=-80;dz<80;dz++) {
                var pos=ice.offset(dx,0,dz);
                world.setBlock(pos.below(),Blocks.STONE.defaultBlockState(),2);
                world.setBlock(pos,Math.abs(dx)==80 || Math.abs(dz)==80 || dx==79 || dz==79
                        ? Blocks.STONE.defaultBlockState() : Blocks.WATER.defaultBlockState(),2);
                for(int dy=1;dy<=8;dy++) world.setBlock(pos.above(dy),Blocks.AIR.defaultBlockState(),2);
            }
            if (USERLIKE) {
                // One continuous surface crossing several real X/Z chunk borders.
                // Every ice block has identical water support below it.
                for (int dx = -32; dx < 32; dx++) for (int dz = -32; dz < 32; dz++) {
                    var pos = ice.offset(dx, 0, dz);
                    world.setBlock(pos.below(), Blocks.WATER.defaultBlockState(), 3);
                    world.setBlock(pos, Blocks.ICE.defaultBlockState(), 3);
                }
                Initializer.LOGGER.info("ICE_USERLIKE_FIXTURE surface=64x64 x={}..{} z={}..{} xChunks={} zChunks={} waterBelow=true naturalFrozenBefore={}",
                        ice.getX() - 32, ice.getX() + 31, ice.getZ() - 32, ice.getZ() + 31,
                        ((ice.getX() - 32) >> 4) + ".." + ((ice.getX() + 31) >> 4),
                        ((ice.getZ() - 32) >> 4) + ".." + ((ice.getZ() + 31) >> 4), naturalFrozenBefore);
            }
            if (BORDER) {
                // Four isolated cases share the same flat water/stone environment:
                // A: an 8x4 patch entirely inside one chunk;
                // B: the same 8x4 patch crossing exactly one X boundary;
                // C: a 32x4 strip crossing two X boundaries;
                // D: a 4x4 patch straddling one X boundary.
                for (int dx = -12; dx <= -5; dx++) for (int dz = -24; dz <= -21; dz++)
                    world.setBlock(ice.offset(dx, 0, dz), Blocks.ICE.defaultBlockState(), 3);
                for (int dx = -4; dx <= 3; dx++) for (int dz = -8; dz <= -5; dz++)
                    world.setBlock(ice.offset(dx, 0, dz), Blocks.ICE.defaultBlockState(), 3);
                for (int dx = -15; dx <= 16; dx++) for (int dz = 8; dz <= 11; dz++)
                    world.setBlock(ice.offset(dx, 0, dz), Blocks.ICE.defaultBlockState(), 3);
                for (int dx = -2; dx <= 1; dx++) for (int dz = 20; dz <= 23; dz++)
                    world.setBlock(ice.offset(dx, 0, dz), Blocks.ICE.defaultBlockState(), 3);

                int naturalFrozen = 0;
                for (int dx = -80; dx <= 80; dx++) for (int dz = -80; dz <= 80; dz++) {
                    if (world.getBlockState(ice.offset(dx, 0, dz)).is(Blocks.ICE)
                            && !((dx >= -15 && dx <= 16 && dz >= 8 && dz <= 11)
                            || (dx >= -12 && dx <= -5 && dz >= -24 && dz <= -21)
                            || (dx >= -4 && dx <= 3 && dz >= -8 && dz <= -5)
                            || (dx >= -2 && dx <= 1 && dz >= 20 && dz <= 23))) {
                        naturalFrozen++;
                    }
                }
                Initializer.LOGGER.info("ICE_FIXTURE_CASES anchorX={} boundaryX={} A=8x4@(-12,-24) sameChunk={} B=8x4@(-4,-8) crossingOne={} C=32x4@(-15,8) crossingTwo={} D=4x4@(-2,20) straddle={} naturalFrozen={}",
                        ice.getX(), ice.getX(), (ice.getX() - 12) >> 4,
                        ((ice.getX() - 4) >> 4) + ".." + ((ice.getX() + 3) >> 4),
                        ((ice.getX() - 15) >> 4) + ".." + ((ice.getX() + 16) >> 4),
                        ((ice.getX() - 2) >> 4) + ".." + ((ice.getX() + 1) >> 4), naturalFrozen);
            }
            Initializer.LOGGER.info("ICE_FIXTURE center={} iceChunk={},{} areaWidth=160 initiallyIce={} mode={} parityDiagnostic={}",
                    ice,ice.getX()>>4,ice.getZ()>>4,BORDER ? 208 : 0,KIND,DEBUG_CHUNK_PARITY);
        }).join();
    }
    public static double xOffset(double base) { return ice.getX()+.5-base; }
    public static double yOffset(double base) { return ice.getY()-base; }
    public static double zOffset(double base) { return ice.getZ()+.5-base; }
    public static double userLikeXOffset(double base) { return ice.getX()+.5-base; }
    public static double userLikeYOffset(double base) { return ice.getY()+96.0-base; }
    public static double userLikeZOffset(double base) { return ice.getZ()-96.0-base; }
    public static double caseXOffset(String name, double base) { return caseWorldX(name) - base; }
    public static double caseZOffset(String name, double base) { return caseWorldZ(name) - 45.0 - base; }
    public static boolean debugChunkParity(BlockPos statePos) {
        return BORDER && DEBUG_CHUNK_PARITY && statePos != null;
    }
    public static int diagnosticChunkColor(BlockPos statePos) {
        int parity = ((statePos.getX() >> 4) ^ (statePos.getZ() >> 4)) & 1;
        // Distinct saturated colors make ownership discontinuities visible while
        // retaining alpha. This path is DEV-only and never runs in normal builds.
        return parity == 0 ? 0xFFFF3030 : 0xFF30FF30;
    }
    private static double caseWorldX(String name) {
        return switch (caseName(name)) {
            case "A" -> ice.getX() - 7.5;
            case "B" -> ice.getX() - 0.5;
            case "C" -> ice.getX() + 0.5;
            case "D" -> ice.getX() - 0.5;
            default -> ice.getX() + 0.5;
        };
    }
    private static double caseWorldZ(String name) {
        return switch (caseName(name)) {
            case "A" -> ice.getZ() - 22.5;
            case "B" -> ice.getZ() - 6.5;
            case "C" -> ice.getZ() + 9.5;
            case "D" -> ice.getZ() + 21.5;
            default -> ice.getZ() + 0.5;
        };
    }
    private static String caseName(String name) {
        if (name.startsWith("ice_case_a")) return "A";
        if (name.startsWith("ice_case_b")) return "B";
        if (name.startsWith("ice_case_c")) return "C";
        if (name.startsWith("ice_case_d")) return "D";
        return "";
    }
    private static int caseMinX(String name) {
        return switch (caseName(name)) {
            case "A" -> ice.getX() - 12;
            case "B" -> ice.getX() - 4;
            case "C" -> ice.getX() - 15;
            case "D" -> ice.getX() - 2;
            default -> ice.getX();
        };
    }
    private static int caseMaxX(String name) {
        return switch (caseName(name)) {
            case "A" -> ice.getX() - 5;
            case "B" -> ice.getX() + 3;
            case "C" -> ice.getX() + 16;
            case "D" -> ice.getX() + 1;
            default -> ice.getX();
        };
    }
    private static void setChunkBorders(boolean desired) {
        if (chunkBordersOn != desired) {
            Minecraft.getInstance().debugRenderer.switchRenderChunkborder();
            chunkBordersOn = desired;
        }
        Initializer.LOGGER.info("ICE_CHUNK_BORDER_DIAGNOSTIC step={} enabled={}", step, chunkBordersOn);
    }
    public static void step(String name) {
        if(name.equals(step)) return;
        step=name;
        BINDINGS.clear();
        SUBMISSION_AUDITS.clear();
        AREA_AUDITS.clear();
        submissionFrame = Long.MIN_VALUE;
        if (BORDER) {
            setChunkBorders(USERLIKE ? name.contains("_borders_on") : name.endsWith("_on"));
            if (USERLIKE) {
                var mc = Minecraft.getInstance();
                Initializer.LOGGER.info("ICE_USERLIKE_SHADER_TOGGLE ignored=builtin_shader_loader_removed");
            }
            Initializer.LOGGER.info("ICE_BORDER_STEP step={} case={} patch={}..{} chunkRange={}..{} bordersOn={}",
                    name, caseName(name), caseMinX(name), caseMaxX(name),
                    caseMinX(name) >> 4, caseMaxX(name) >> 4, chunkBordersOn);
            return;
        }
        var server=Minecraft.getInstance().getSingleplayerServer();
        if(name.equals("ice_0") || name.equals("ice_close")
                || name.equals("removed_overview") || name.equals("removed_close")) server.submit(()->{
            boolean placeIce=name.equals("ice_0") || name.equals("ice_close");
            if (placeIce && Boolean.getBoolean("vulkanmod.devIceAir")) {
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        server.overworld().setBlock(ice.offset(dx, 0, dz), Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            server.overworld().setBlock(ice,placeIce ? Blocks.ICE.defaultBlockState() : Blocks.WATER.defaultBlockState(),3);
            Initializer.LOGGER.info("ICE_CHANGE step={} pos={} state={}",name,ice,server.overworld().getBlockState(ice));
        }).join();
    }
    public static void binding(DrawBuffers buffers,TerrainRenderType layer,long id,String kind) {
        if(layer!=TerrainRenderType.WATER && layer!=TerrainRenderType.TRANSLUCENT) return;
        String key=System.identityHashCode(buffers)+":"+layer+":"+id+":"+kind;
        if(BINDINGS.add(key)) Initializer.LOGGER.info("ICE_BIND step={} areaIdentity={} layer={} boundIndexBuffer={} kind={}",step,System.identityHashCode(buffers),layer,id,kind);
    }

    /**
     * Records the actual section submission tuple used by the direct or
     * indirect terrain path. This is intentionally limited to the controlled
     * border sections and is never enabled outside the DEV fixture.
     */
    public static void submission(RenderSection section, TerrainRenderType layer, int order,
                                  boolean reverseOrder, int sectionMask, DrawBuffers.DrawParameters params,
                                  AreaBuffer vertexBuffer, AreaBuffer indexBuffer, String path) {
        if (!BORDER || ice == null || (layer != TerrainRenderType.WATER && layer != TerrainRenderType.TRANSLUCENT)
                || section.yOffset() != (ice.getY() >> 4 << 4)
                || Math.abs(section.zOffset() - (ice.getZ() >> 4 << 4)) > 80
                || section.xOffset() < ice.getX() - (USERLIKE ? 64 : 32)
                || section.xOffset() > ice.getX() + (USERLIKE ? 64 : 16)) return;
        long frame = Renderer.getInstance().getFrameSerial();
        if (frame != submissionFrame) {
            submissionFrame = frame;
            SUBMISSION_AUDITS.clear();
        }
        String key = frame + ":" + path + ":" + layer + ":" + section.xOffset() + ":" + section.zOffset();
        if (!SUBMISSION_AUDITS.add(key)) return;
        var area = section.getChunkArea();
        String visibility = String.format(Locale.ROOT, "%016x", section.getVisibility());
        Initializer.LOGGER.info(
                "ICE_SUBMISSION step={} frame={} path={} order={} reverse={} section={},{},{} chunk={},{}, sectionGeneration={} renderRegion={} area={} areaOrigin={} areaIdentity={} inAreaIndex={} layer={} sectionMask=0x{} faceVisibilityMask=0x{} visibilityDirs=0x{} neighborOcclusion=0x{} directions=0x{} sourceDirs=0x{} mainDir={} steps={} directionChanges={} adjDirs=0x{} vertexBuffer={} vboOffsetBytes={} indexBuffer={} indexCount={} firstIndex={} indexOffsetBytes={} vertexOffset={} baseVertex={} baseInstance={} effectiveFirstIndex={}",
                step, frame, path, order, reverseOrder, section.xOffset() >> 4, section.yOffset() >> 4, section.zOffset() >> 4,
                section.xOffset() >> 4, section.zOffset() >> 4, System.identityHashCode(section.getCompiledSection()),
                area == null ? "null" : area.getPosition(), area == null ? -1 : area.index,
                area == null ? "null" : area.getPosition(), area == null ? 0 : System.identityHashCode(area.getDrawBuffers()),
                section.inAreaIndex, layer, String.format(Locale.ROOT, "%02x", sectionMask & 0xff), visibility,
                String.format(Locale.ROOT, "%02x", section.getVisibilityDirs() & 0xff),
                String.format(Locale.ROOT, "%02x", section.adjDirs & 0xff),
                String.format(Locale.ROOT, "%02x", section.getDirections() & 0xff),
                String.format(Locale.ROOT, "%02x", section.sourceDirs & 0xff), section.mainDir & 0xff,
                section.steps & 0xff, section.directionChanges & 0xff, section.adjDirs & 0xff,
                vertexBuffer == null ? 0 : vertexBuffer.getId(),
                params.getVertexOffset() < 0 ? -1 : params.getVertexOffset() * PipelineManager.terrainEncoding().vertexStride(),
                indexBuffer == null ? 0 : indexBuffer.getId(), params.getIndexCount(), params.getFirstIndex(),
                params.getFirstIndex() < 0 ? -1 : params.getFirstIndex() * DrawBuffers.INDEX_SIZE,
                params.getVertexOffset(), params.getVertexOffset(), params.getBaseInstance(),
                params.getFirstIndex() < 0 ? 0 : params.getFirstIndex());
    }
    public static void sortOrigin(RenderSection section, float x, float y, float z) {
        if (!BORDER || ice == null || Math.abs(section.xOffset() - ice.getX()) > (USERLIKE ? 64 : 32)
                || Math.abs(section.zOffset() - ice.getZ()) > 80
                || section.yOffset() != (ice.getY() >> 4 << 4)) return;
        Initializer.LOGGER.info("ICE_SORT_ORIGIN step={} section={},{},{} cameraAbsolute=({},{},{}) cameraRelative=({},{},{})",
                step, section.xOffset() >> 4, section.yOffset() >> 4, section.zOffset() >> 4,
                x + section.xOffset(), y + section.yOffset(), z + section.zOffset(), x, y, z);
    }
    public static void areaOrigin(DrawBuffers buffers, TerrainRenderType layer, double camX, double camY, double camZ) {
        if (!BORDER || ice == null || buffers == null) return;
        String key = layer + ":" + buffers.getPositionForProbe() + ":" + camX + ":" + camY + ":" + camZ;
        if (!AREA_AUDITS.add(key)) return;
        Initializer.LOGGER.info("ICE_AREA_PUSH step={} layer={} areaOrigin={} cameraAbsolute=({},{},{}) cameraRelativePush=({},{},{})",
                step, layer, buffers.getPositionForProbe(), camX, camY, camZ,
                buffers.getPositionForProbe().x() + DrawBuffers.POS_OFFSET - camX,
                buffers.getPositionForProbe().y() + DrawBuffers.POS_OFFSET - camY,
                buffers.getPositionForProbe().z() + DrawBuffers.POS_OFFSET - camZ);
    }
    public static void upload(RenderSection section, UploadBuffer buffer,TerrainRenderType layer) {
        if(ice==null || (layer!=TerrainRenderType.WATER && layer!=TerrainRenderType.TRANSLUCENT)
                || section.yOffset()!=(ice.getY()>>4<<4) || Math.abs(section.xOffset()-ice.getX())>80 || Math.abs(section.zOffset()-ice.getZ())>80) return;
        int bytes=0;
        if(buffer.getVertexBuffers()!=null) for(var vertices:buffer.getVertexBuffers()) if(vertices!=null) bytes+=vertices.remaining();
        int min=65535,max=-1;
        String indexHash="none";
        var indices=buffer.getIndexBuffer();
        if(indices!=null) {
            var data=indices.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
            byte[] raw=new byte[data.remaining()];
            data.duplicate().get(raw);
            try {
                indexHash=hex(MessageDigest.getInstance("SHA-256").digest(raw));
            } catch (java.security.NoSuchAlgorithmException exception) {
                throw new IllegalStateException("SHA-256 unavailable",exception);
            }
            while(data.remaining()>=2){int value=Short.toUnsignedInt(data.getShort());min=Math.min(min,value);max=Math.max(max,value);}
        }
        int stride = buffer.vertexSize();
        int vertexCount = bytes / stride;
        boolean indicesInRange=buffer.indexOnly || buffer.autoIndices || max < vertexCount;
        Initializer.LOGGER.info("ICE_UPLOAD step={} section={},{},{} layer={} vertexBytes={} stride={} vertices={} indexCount={} autoIndices={} indexOnly={} indexMin={} indexMax={}",
                step,section.xOffset()>>4,section.yOffset()>>4,section.zOffset()>>4,layer,bytes,stride,vertexCount,buffer.indexCount(),buffer.autoIndices,buffer.indexOnly,min,max);
        Initializer.LOGGER.info("ICE_INDEX_AUDIT step={} section={},{},{} layer={} hash={} indicesInWaterVertexRange={} vertexCount={}",
                step,section.xOffset()>>4,section.yOffset()>>4,section.zOffset()>>4,layer,indexHash,indicesInRange,vertexCount);
        String auditKey=step+":"+section.xOffset()+":"+section.yOffset()+":"+section.zOffset()+":"+layer;
        if(vertexCount>0 && VERTEX_AUDITS.add(auditKey)
                && buffer.getVertexBuffers()!=null) {
            int vertex=0;
            for(var vertices:buffer.getVertexBuffers()) {
                if(vertices==null) continue;
                var data=vertices.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
                while (data.remaining() >= stride && vertex < 32) {
                    Initializer.LOGGER.info("ICE_VERTEX_AUDIT step={} section={},{},{} vertex={} {} layer={}",
                            step, section.xOffset() >> 4, section.yOffset() >> 4, section.zOffset() >> 4,
                            vertex, describeVertex(data, buffer.geometryEncoding()), layer);
                    data.position(data.position() + stride);
                    vertex++;
                }
            }
        }
    }
    static String describeVertex(java.nio.ByteBuffer data, TerrainGeometryEncoding encoding) {
        int p = data.position();
        if (!encoding.compressed()) {
            return String.format(Locale.ROOT, "pos=(%f,%f,%f) light=0x%08x uv=(%f, %f) color=0x%08x normal=0x%08x",
                    data.getFloat(p), data.getFloat(p + 4), data.getFloat(p + 8), data.getInt(p + 24),
                    data.getFloat(p + 16), data.getFloat(p + 20), data.getInt(p + 12), data.getInt(p + 28));
        }
        String fields = String.format(Locale.ROOT, "posShort=(%d,%d,%d) light=0x%04x uv=(%d, %d) color=0x%08x",
                data.getShort(p), data.getShort(p + 2), data.getShort(p + 4), Short.toUnsignedInt(data.getShort(p + 6)),
                Short.toUnsignedInt(data.getShort(p + 8)), Short.toUnsignedInt(data.getShort(p + 10)), data.getInt(p + 12));
        if (encoding == TerrainGeometryEncoding.COMPRESSED_SHORT_XYZ) {
            fields += String.format(Locale.ROOT, " material=0x%08x normal=0x%08x", data.getInt(p + 16), data.getInt(p + 20));
        }
        return fields;
    }

    public static void capture(Path directory,String name) throws java.io.IOException {
        var root=new JsonObject();
        root.addProperty("ice",ice.toShortString());
        root.addProperty("iceState",Minecraft.getInstance().level.getBlockState(ice).toString());
        root.addProperty("stride",PipelineManager.terrainEncoding().vertexStride());
        var rows=new JsonArray();
        var grid=WorldRenderer.getInstance().getSectionGrid();
        for(int dx=-5;dx<=4;dx++) for(int dz=-5;dz<=4;dz++) {
            var s=grid.getSectionAtBlockPos(ice.offset(dx*16,0,dz*16));
            if(s==null) continue;
            var area=s.getChunkArea();
            if(area==null) continue;
            var buffers=area.getDrawBuffers();
            var row=new JsonObject();
            row.addProperty("chunkX",s.xOffset()>>4);row.addProperty("chunkZ",s.zOffset()>>4);
            row.addProperty("area",area.index);row.addProperty("areaOrigin",area.getPosition().toString());
            row.addProperty("areaIdentity",System.identityHashCode(buffers));
            row.addProperty("sectionGeneration",System.identityHashCode(s.getCompiledSection()));
            row.addProperty("renderRegion",area.getPosition().toString());
            row.addProperty("visibility",String.format(Locale.ROOT,"%016x",s.getVisibility()));
            row.addProperty("faceVisibilityMask",String.format(Locale.ROOT,"%02x",s.getVisibilityDirs() & 0xff));
            row.addProperty("neighborOcclusion",String.format(Locale.ROOT,"%02x",s.adjDirs & 0xff));
            row.addProperty("visibilityDirs",s.getVisibilityDirs() & 0xff);
            row.addProperty("directions",s.getDirections() & 0xff);
            row.addProperty("sourceDirs",s.sourceDirs & 0xff);
            row.addProperty("mainDir",s.mainDir & 0xff);
            row.addProperty("steps",s.steps & 0xff);
            row.addProperty("directionChanges",s.directionChanges & 0xff);
            row.addProperty("adjDirs",s.adjDirs & 0xff);
            row.addProperty("inAreaIndex",s.inAreaIndex);
            row.addProperty("compiled",s.isCompiled());
            row.addProperty("completelyEmpty",s.isCompletelyEmpty());
            row.addProperty("sortedIndexBuffer",buffers.getIndexBuffer()==null ? 0 : buffers.getIndexBuffer().getId());
            for(var layer:List.of(TerrainRenderType.WATER,TerrainRenderType.TRANSLUCENT)) {
                var params=GSON.toJsonTree(s.getDrawParameters(layer,DrawBuffers.UNDEFINED_FACING_IDX)).getAsJsonObject();
                var vb=buffers.getAreaBuffer(layer);
                params.addProperty("vertexBuffer",vb==null ? 0 : vb.getId());
                row.add(layer.name(),params);
            }
            rows.add(row);
        }
        root.add("sections",rows);
        var materials=new JsonArray();
        for(var block:List.of(Blocks.WATER,Blocks.ICE,Blocks.GLASS)) {
            var state=block.defaultBlockState();
            var render=block==Blocks.WATER ? ItemBlockRenderTypes.getRenderLayer(state.getFluidState())
                    : ItemBlockRenderTypes.getChunkRenderType(state);
            var layer=block==Blocks.WATER ? TerrainRenderType.WATER : TerrainRenderType.get(render);
            var row=new JsonObject();row.addProperty("material",state.toString());row.addProperty("minecraftRenderType",render.toString());
            row.addProperty("layer",layer.name());
            row.addProperty("shaderProgram",PipelineManager.getTerrainShader(layer).name);
            row.addProperty("vertexFormat",PipelineManager.terrainEncoding().format().toString());
            row.add("drawTargets",GSON.toJsonTree(new int[] {0}));materials.add(row);
        }
        root.add("materials",materials);
        if (BORDER) {
            root.addProperty("mode", "chunk_border_compare");
            root.addProperty("crossingPatch", (ice.getX() - 15) + ".." + (ice.getX() + 16));
            root.addProperty("sameChunkPatch", (ice.getX() - 40) + ".." + (ice.getX() - 33));
            root.addProperty("crossingChunkRange", ((ice.getX() - 15) >> 4) + ".." + ((ice.getX() + 16) >> 4));
            root.addProperty("sameChunk", (ice.getX() - 40) >> 4);
        }
        Files.writeString(directory.resolve(name+"_ice.json"),GSON.toJson(root),StandardOpenOption.CREATE_NEW);
    }

    private static String hex(byte[] bytes) {
        var result=new StringBuilder(bytes.length*2);
        for(byte value:bytes) result.append(String.format(Locale.ROOT,"%02x",value));
        return result.toString();
    }
}
