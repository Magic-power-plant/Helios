package net.vulkanmod.render;

import net.vulkanmod.render.vertex.MeshUploadData;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.memory.*;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import net.vulkanmod.vulkan.memory.buffer.index.AutoIndexBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import net.vulkanmod.gl.VkGlProgram;
import net.vulkanmod.interfaces.ShaderMixed;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
import net.vulkanmod.vulkan.shader.Pipeline;
import net.vulkanmod.vulkan.VRenderSystem;
import net.vulkanmod.vulkan.texture.VTextureSelector;
import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;

import java.nio.ByteBuffer;

public class VBO {
    private final MemoryType memoryType;
    private VertexBuffer vertexBuffer;
    private VertexBuffer tangentVertexBuffer;
    private byte[] entityVertexBytes;
    private VertexFormat sourceVertexFormat;
    private IndexBuffer indexBuffer;

    private VertexFormat.Mode mode;
    private boolean autoIndexed = false;
    private int indexCount;
    private int vertexCount;
    private PipelineSelection lastBoundSelection;

    public VBO(boolean useGpuMem) {
       this.memoryType = useGpuMem ? MemoryTypes.GPU_MEM : MemoryTypes.HOST_MEM;
    }

    public void upload(MeshUploadData meshData) {
        MeshUploadData.DrawState parameters = meshData.drawState();

        this.indexCount = parameters.indexCount();
        this.vertexCount = parameters.vertexCount();
        this.mode = parameters.mode();

        this.uploadVertexBuffer(parameters, meshData.vertexBuffer());
        this.uploadIndexBuffer(parameters, meshData.indexBuffer());

        meshData.close();
    }

    private void uploadVertexBuffer(MeshUploadData.DrawState parameters, ByteBuffer data) {
        if (data != null) {
            if (this.tangentVertexBuffer != null) this.tangentVertexBuffer.scheduleFree();
            this.tangentVertexBuffer = null;
            this.entityVertexBytes = null;
            this.sourceVertexFormat = parameters.format();
            if (parameters.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY
                    || parameters.format() == com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK) {
                this.entityVertexBytes = new byte[data.remaining()];
                data.duplicate().get(this.entityVertexBytes);
            }
            if (this.vertexBuffer != null)
                this.vertexBuffer.scheduleFree();

            int size = data.remaining();
            this.vertexBuffer = new VertexBuffer(size, this.memoryType);
            this.vertexBuffer.copyBuffer(data, size);
        }
    }

    public void uploadIndexBuffer(MeshUploadData.DrawState parameters, ByteBuffer data) {
        if (data == null || !data.hasRemaining()) {

            AutoIndexBuffer autoIndexBuffer;
            switch (this.mode) {
                case TRIANGLE_FAN -> {
                    autoIndexBuffer = Renderer.getDrawer().getTriangleFanIndexBuffer();
                    this.indexCount = AutoIndexBuffer.DrawType.getTriangleStripIndexCount(this.vertexCount);
                }
                case TRIANGLE_STRIP, LINE_STRIP -> {
                    autoIndexBuffer = Renderer.getDrawer().getTriangleStripIndexBuffer();
                    this.indexCount = AutoIndexBuffer.DrawType.getTriangleStripIndexCount(this.vertexCount);
                }
                case QUADS -> {
                    autoIndexBuffer = Renderer.getDrawer().getQuadsIndexBuffer();
                }
                case LINES -> {
                    autoIndexBuffer = Renderer.getDrawer().getLinesIndexBuffer();
                }
                case DEBUG_LINE_STRIP -> {
                    autoIndexBuffer = Renderer.getDrawer().getDebugLineStripIndexBuffer();
                }
                case TRIANGLES, DEBUG_LINES -> {
                    autoIndexBuffer = null;
                }
                default -> throw new IllegalStateException("Unexpected draw mode: %s".formatted(this.mode));
            }

            if (this.indexBuffer != null && !this.autoIndexed) {
                this.indexBuffer.scheduleFree();
            }

            if (autoIndexBuffer != null) {
                autoIndexBuffer.checkCapacity(this.vertexCount);
                this.indexBuffer = autoIndexBuffer.getIndexBuffer();
            }

            this.autoIndexed = true;
        }
        else {
            if (this.indexBuffer != null && !this.autoIndexed) {
                this.indexBuffer.scheduleFree();
            }

            IndexBuffer.IndexType vkIndexType = switch (parameters.indexType()) {
                case SHORT -> IndexBuffer.IndexType.UINT16;
                case INT -> IndexBuffer.IndexType.UINT32;
            };

            this.indexBuffer = new IndexBuffer(data.remaining(), MemoryTypes.GPU_MEM, vkIndexType);
            this.indexBuffer.copyBuffer(data, data.remaining());
            this.autoIndexed = false;
        }
    }

    public void bind(GraphicsPipeline pipeline) {
        PipelineSelection selection = selectPipeline(pipeline);
        this.lastBoundSelection = selection;
        pipeline = selection.pipeline;
        if (pipeline == null) return;
        Renderer renderer = Renderer.getInstance();
        renderer.bindGraphicsPipeline(pipeline);
        VTextureSelector.bindShaderTextures(pipeline);
        renderer.uploadAndBindUBOs(pipeline);
    }

    private VertexBuffer verticesFor(Pipeline pipeline) {
        if (!(pipeline instanceof GraphicsPipeline graphics)
                || !net.vulkanmod.render.vertex.ShaderEntityVertices.extended(graphics.getVertexFormat())) return this.vertexBuffer;
        if (this.tangentVertexBuffer == null) {
            if (this.entityVertexBytes == null) {
                throw new IllegalStateException("Missing entity vertices for tangent pipeline"
                        + "; pipeline=" + pipeline.name
                        + "; sourceFormat=" + this.sourceVertexFormat
                        + "; sourceVertexSize=" + (this.sourceVertexFormat == null ? -1 : this.sourceVertexFormat.getVertexSize())
                        + "; vertexCount=" + this.vertexCount
                        + "; mode=" + this.mode);
            }
            ByteBuffer expanded = net.vulkanmod.render.vertex.ShaderEntityVertices.expand(ByteBuffer.wrap(this.entityVertexBytes), this.mode, this.vertexCount, this.sourceVertexFormat);
            try {
                this.tangentVertexBuffer = new VertexBuffer(expanded.remaining(), this.memoryType);
                this.tangentVertexBuffer.copyBuffer(expanded, expanded.remaining());
            } finally { org.lwjgl.system.MemoryUtil.memFree(expanded); }
        }
        return this.tangentVertexBuffer;
    }

    private PipelineSelection selectPipeline(GraphicsPipeline pipeline) {
        if (pipeline == null || this.sourceVertexFormat == null) {
            return new PipelineSelection(pipeline, pipeline == null ? VboRouteDiagnostics.Route.SKIPPED
                    : VboRouteDiagnostics.Route.EXACT_NATIVE, null, "missing_source_format");
        }
        boolean extended = net.vulkanmod.render.vertex.ShaderEntityVertices.extended(pipeline.getVertexFormat());
        boolean entitySource = this.sourceVertexFormat == com.mojang.blaze3d.vertex.DefaultVertexFormat.NEW_ENTITY
                || this.sourceVertexFormat == com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK;
        if (pipeline.getVertexFormat() == this.sourceVertexFormat) {
            return new PipelineSelection(pipeline, VboRouteDiagnostics.Route.EXACT_NATIVE, pipeline,
                    "exact_vertex_format");
        }
        if (extended && entitySource && this.entityVertexBytes != null) {
            return new PipelineSelection(pipeline, VboRouteDiagnostics.Route.EXPANDED_NATIVE, pipeline,
                    "generated_entity_tangent_vertices");
        }

        GraphicsPipeline fallback = PipelineManager.getImmediatePipeline(this.sourceVertexFormat);
        if (fallback != null && (fallback.getVertexFormat() == this.sourceVertexFormat
                || (net.vulkanmod.render.vertex.ShaderEntityVertices.extended(fallback.getVertexFormat())
                && entitySource && this.entityVertexBytes != null))) {
            return new PipelineSelection(fallback,
                    VboRouteDiagnostics.Route.STOCK_FALLBACK,
                    pipeline,
                    "immediate_stock_route");
        }
        return new PipelineSelection(null, VboRouteDiagnostics.Route.SKIPPED, fallback,
                fallback == null ? "no_immediate_pipeline" : "incompatible_immediate_pipeline");
    }

    private void recordRoute(PipelineSelection selection, String shaderName) {
        String category = "STOCK";
        String requestedName = selection.requested == null ? "<none>" : selection.requested.name;
        VboRouteDiagnostics.record(category, "<none>",
                this.sourceVertexFormat == null ? "<none>" : this.sourceVertexFormat.toString(),
                selection.requested == null ? "<none>" : selection.requested.name,
                selection.requested == null || selection.requested.getVertexFormat() == null
                        ? "<none>" : selection.requested.getVertexFormat().toString(),
                selection.route, this.vertexCount, this.indexCount);
    }

    public void drawWithShader(Matrix4f modelView, Matrix4f projection, ShaderInstance shader) {
        if (this.indexCount == 0) {
            return;
        }

        RenderSystem.assertOnRenderThread();
        RenderSystem.setShader(() -> shader);
        net.vulkanmod.gpu.VanillaShaders.applyRenderSystemSamplers(shader);
        net.vulkanmod.gpu.VanillaShaders.applyRenderSystemUniforms(shader);
        shader.apply();

        GraphicsPipeline graphicsPipeline = ShaderMixed.of(shader).getPipeline();
        if (graphicsPipeline == null) {
            VkGlProgram program = VkGlProgram.getBoundProgram();
            if (program != null && program.getPipeline() instanceof GraphicsPipeline boundPipeline) {
                graphicsPipeline = boundPipeline;
            }
        }

        if (graphicsPipeline == null) {
            shader.clear();
            return;
        }

        if (shader.MODEL_VIEW_MATRIX != null) {
            shader.MODEL_VIEW_MATRIX.set(modelView);
        }

        if (shader.PROJECTION_MATRIX != null) {
            shader.PROJECTION_MATRIX.set(projection);
        }

        drawWithShader(modelView, projection, graphicsPipeline, shader.getName(),
                graphicsPipeline == ShaderMixed.of(shader).getPipeline());
        shader.clear();
    }

    public void drawWithShader(Matrix4f modelView, Matrix4f projection, GraphicsPipeline pipeline) {
        drawWithShader(modelView, projection, pipeline, null, false);
    }

    private void drawWithShader(Matrix4f modelView, Matrix4f projection, GraphicsPipeline pipeline,
                                String shaderName, boolean shaderResourcesPrepared) {
        if (this.indexCount == 0) {
            return;
        }

        RenderSystem.assertOnRenderThread();

        PipelineSelection selection = selectPipeline(pipeline);
        recordRoute(selection, shaderName);
        boolean prepareTextures = !shaderResourcesPrepared || selection.pipeline != pipeline;
        pipeline = selection.pipeline;
        if (pipeline == null) return;

        VRenderSystem.applyMVP(modelView, projection);
        VRenderSystem.setPrimitiveTopologyGL(this.mode.asGLMode);

        Renderer renderer = Renderer.getInstance();
        renderer.bindGraphicsPipeline(pipeline);
        if (prepareTextures) {
            VTextureSelector.bindShaderTextures(pipeline);
        }
        renderer.uploadAndBindUBOs(pipeline);

        if (this.indexBuffer != null) {
            Renderer.getDrawer().drawIndexed(verticesFor(pipeline), this.indexBuffer, this.indexCount);
        } else {
            Renderer.getDrawer().draw(verticesFor(pipeline), this.vertexCount);
        }

        VRenderSystem.applyMVP(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix());
    }

    public void draw() {
        if (this.indexCount != 0) {
            Renderer renderer = Renderer.getInstance();
            PipelineSelection selection = null;
            Pipeline pipeline;
            Pipeline rendererBoundPipeline = renderer.getBoundPipeline();
            ShaderInstance shader = RenderSystem.getShader();
            String shaderName = shader == null ? null : shader.getName();
            if (this.lastBoundSelection != null
                    && VboPipelineBindingSemantics.isExplicitBindingCurrent(this.lastBoundSelection.pipeline,
                    rendererBoundPipeline)) {
                selection = this.lastBoundSelection;
                pipeline = selection.pipeline;
            } else {
                pipeline = rendererBoundPipeline;
                if (pipeline == null && shader != null) {
                    pipeline = ShaderMixed.of(shader).getPipeline();
                }
                if (pipeline instanceof GraphicsPipeline graphics) {
                    selection = selectPipeline(graphics);
                    pipeline = selection.pipeline;
                }
            }
            if (selection != null) {
                recordRoute(selection, shaderName);
            }
            if (!(pipeline instanceof GraphicsPipeline graphicsPipeline)) return;
            VRenderSystem.setPrimitiveTopologyGL(this.mode.asGLMode);
            renderer.bindGraphicsPipeline(graphicsPipeline);
            if (graphicsPipeline != rendererBoundPipeline) {
                VTextureSelector.bindShaderTextures(graphicsPipeline);
            }
            renderer.uploadAndBindUBOs(graphicsPipeline);

            if (this.indexBuffer != null) {
                Renderer.getDrawer().drawIndexed(verticesFor(graphicsPipeline), this.indexBuffer, this.indexCount);
            } else {
                Renderer.getDrawer().draw(verticesFor(graphicsPipeline), this.vertexCount);
            }
        }
    }

    private record PipelineSelection(GraphicsPipeline pipeline, VboRouteDiagnostics.Route route,
                                     GraphicsPipeline requested, String reason) {
    }

    public void close() {
        if (this.tangentVertexBuffer != null) this.tangentVertexBuffer.scheduleFree();
        this.tangentVertexBuffer = null;
        this.entityVertexBytes = null;
        if (this.vertexCount <= 0)
            return;

        this.vertexBuffer.scheduleFree();
        this.vertexBuffer = null;

        if (!this.autoIndexed) {
            this.indexBuffer.scheduleFree();
            this.indexBuffer = null;
        }

        this.vertexCount = 0;
        this.indexCount = 0;
    }

}
