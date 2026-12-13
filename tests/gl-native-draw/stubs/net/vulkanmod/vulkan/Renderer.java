package net.vulkanmod.vulkan;
import java.nio.*;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.vulkanmod.vulkan.shader.GraphicsPipeline;
/** Device boundary only: captures what REAL runtime sends, without duplicating its gates. */
public final class Renderer {
    public static final Renderer INSTANCE=new Renderer();
    public static boolean available=true,recording=true;
    public static final Drawer DRAWER=new Drawer();
    public final Pass pass=new Pass();
    public Object restored;
    public static Renderer getInstance(){return available?INSTANCE:null;}
    public static boolean isRecording(){return recording;}
    public Pass getBoundRenderPass(){return pass.present?pass:null;}
    public void restoreGraphicsPipeline(Object pipeline){restored=pipeline;}
    public static Drawer getDrawer(){return DRAWER;}
    public void bindGraphicsPipeline(GraphicsPipeline pipeline) { throw new AssertionError("Unexpected device bind"); }
    public void uploadAndBindUBOs(GraphicsPipeline pipeline) { throw new AssertionError("Unexpected UBO upload"); }
    public void uploadAndBindUBOsScoped(GraphicsPipeline pipeline) { throw new AssertionError("Unexpected GL upload"); }
    public static final class Pass { public boolean present=true,active=true;public boolean isActive(){return active;} }
    public static final class Drawer {
        public int nativeCalls,mcCalls;
        public boolean fail,vertexBinding,instanceBinding;
        public int vertexCount,firstVertex,indexCount,indexType,instanceCount;
        public ByteBuffer vertices,instances,indices,mcVertices,mcIndices;
        public VertexFormat mcFormat;
        public VertexFormat.Mode mcMode;
        public VertexFormat.IndexType mcIndexType;
        private static ByteBuffer snapshot(ByteBuffer data){
            if(data==null)return null;
            ByteBuffer copy=ByteBuffer.allocate(data.remaining()).order(ByteOrder.nativeOrder());
            copy.put(data.duplicate()).flip();return copy;
        }
        public void drawExplicit(ByteBuffer vertices,ByteBuffer instances,ByteBuffer indices,
                                 int vertexCount,int firstVertex,int indexCount,int indexType,
                                 int instanceCount,boolean vertexBinding,boolean instanceBinding){
            nativeCalls++;
            if(fail)throw new IllegalStateException("injected backend failure");
            this.vertices=snapshot(vertices);this.instances=snapshot(instances);this.indices=snapshot(indices);
            this.vertexCount=vertexCount;this.firstVertex=firstVertex;this.indexCount=indexCount;
            this.indexType=indexType;this.instanceCount=instanceCount;
            this.vertexBinding=vertexBinding;this.instanceBinding=instanceBinding;
        }
        public void draw(ByteBuffer vertices,ByteBuffer indices,VertexFormat.Mode mode,VertexFormat format,
                         int vertexCount,int indexCount,VertexFormat.IndexType indexType){
            mcCalls++;mcVertices=vertices;mcIndices=indices;mcFormat=format;mcMode=mode;mcIndexType=indexType;
        }
    }
}
