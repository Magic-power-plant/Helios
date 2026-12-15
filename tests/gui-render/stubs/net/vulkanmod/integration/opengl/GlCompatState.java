package net.vulkanmod.integration.opengl;
import net.vulkanmod.integration.render.RenderStateSnapshot.State;
/** Plain storage only. No capture, restoration, scope, pending, or flush algorithm lives here. */
public final class GlCompatState {
    public State value=State.builder().build();
    // Payload shape only; actual indexed validation/restoration runs against real GlCompatState
    // in tests/indexed-scope. This fixture remains plain storage for GUI lifecycle tests.
    public record IndexedColorState(java.util.List<Boolean> blends,java.util.List<Integer> masks){
        public IndexedColorState {blends=java.util.List.copyOf(blends);masks=java.util.List.copyOf(masks);}
        public boolean blend(int index) { return blends.get(index); }
        public int mask(int index) { return masks.get(index); }
        public static IndexedColorState packed(int blendBits, int maskBits) {
            var blends = new java.util.ArrayList<Boolean>(8);
            var masks = new java.util.ArrayList<Integer>(8);
            for (int i = 0; i < 8; i++) {
                blends.add((blendBits & (1 << i)) != 0);
                masks.add((maskBits >>> (4 * i)) & 15);
            }
            return new IndexedColorState(blends, masks);
        }
    }
    public IndexedColorState indexedColorState(){return value.indexedColorState();}
    public boolean blendEnabled(){return value.blendEnabled();}
    public int blendSrcRgb(){return value.blendSrcRgb();} public int blendDstRgb(){return value.blendDstRgb();}
    public int blendSrcAlpha(){return value.blendSrcAlpha();} public int blendDstAlpha(){return value.blendDstAlpha();}
    public int blendEquationRgb(){return value.blendEquationRgb();} public int blendEquationAlpha(){return value.blendEquationAlpha();}
    public boolean depthTestEnabled(){return value.depthTestEnabled();} public boolean depthWriteMask(){return value.depthWriteMask();}
    public int depthCompareFunction(){return value.depthCompareFunction();} public boolean stencilTestEnabled(){return value.stencilTestEnabled();}
    public record StencilFaceState(int compareFunction,int reference,int compareMask,int writeMask,int failOperation,int depthFailOperation,int passOperation){}
    private StencilFaceState stencil(net.vulkanmod.integration.render.RenderStateSnapshot.StencilFaceState s){return new StencilFaceState(s.compareFunction(),s.reference(),s.compareMask(),s.writeMask(),s.failOperation(),s.depthFailOperation(),s.passOperation());}
    public StencilFaceState frontStencil(){return stencil(value.frontStencil());} public StencilFaceState backStencil(){return stencil(value.backStencil());}
    public boolean cullEnabled(){return value.cullEnabled();} public int cullFace(){return value.cullFace();} public int frontFace(){return value.frontFace();}
    public int polygonMode(){return value.polygonMode();} public boolean polygonOffsetEnabled(){return value.polygonOffsetEnabled();}
    public boolean colorMaskRed(){return value.colorMaskRed();} public boolean colorMaskGreen(){return value.colorMaskGreen();}
    public boolean colorMaskBlue(){return value.colorMaskBlue();} public boolean colorMaskAlpha(){return value.colorMaskAlpha();}
    public boolean logicOpEnabled(){return value.logicOpEnabled();} public int logicOpFunction(){return value.logicOpFunction();}
    public boolean scissorEnabled(){return value.scissorEnabled();} public int scissorX(){return value.scissorX();} public int scissorY(){return value.scissorY();}
    public int scissorWidth(){return value.scissorWidth();} public int scissorHeight(){return value.scissorHeight();}
    public int viewportX(){return value.viewportX();} public int viewportY(){return value.viewportY();}
    public int viewportWidth(){return value.viewportWidth();} public int viewportHeight(){return value.viewportHeight();}
}
