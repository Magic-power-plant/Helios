package net.vulkanmod.integration.opengl;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPipelineMultisampleStateCreateInfo;
import org.lwjgl.vulkan.VkViewport;
import org.lwjgl.vulkan.VkPipelineRasterizationStateCreateInfo;
import static org.lwjgl.vulkan.VK10.*;

/** Actual command/struct descriptions shared by production and context-free regressions. */
public final class GlSmallStateDescription {
    public interface DynamicCommands {
        default float[] blendScratch() { return new float[4]; }
        void blendConstants(float[] values);
        void lineWidth(float width);
        void viewport(VkViewport.Buffer viewport);
    }
    public static int[] dynamicStates(boolean lineWidth) {
        return lineWidth ? new int[]{VK_DYNAMIC_STATE_DEPTH_BIAS,VK_DYNAMIC_STATE_VIEWPORT,VK_DYNAMIC_STATE_SCISSOR,VK_DYNAMIC_STATE_BLEND_CONSTANTS,VK_DYNAMIC_STATE_LINE_WIDTH} :
            new int[]{VK_DYNAMIC_STATE_DEPTH_BIAS,VK_DYNAMIC_STATE_VIEWPORT,VK_DYNAMIC_STATE_SCISSOR,VK_DYNAMIC_STATE_BLEND_CONSTANTS};
    }
    /** Rect is already in Vulkan coordinates; only depth mapping is supplied by GL context state. */
    public static VkViewport viewport(VkViewport out,GlSmallState state,float x,float y,float width,float height) {
        return out.x(x).y(y).width(width).height(height).minDepth((float)state.depthRangeNear()).maxDepth((float)state.depthRangeFar());
    }
    /** The caller's command sink uses these exact parameters for vkCmdSetBlendConstants/vkCmdSetViewport. */
    public static void recordDynamic(GlSmallState state,boolean knownViewport,float x,float y,float width,float height,DynamicCommands commands) {
        recordDynamic(state,knownViewport,x,y,width,height,1.0f,commands);
    }
    public static void recordDynamic(GlSmallState state,boolean knownViewport,float x,float y,float width,float height,float lineWidth,DynamicCommands commands) {
        float[] constants = commands.blendScratch();
        state.copyBlendColor(constants);
        commands.blendConstants(constants);
        commands.lineWidth(lineWidth);
        if(knownViewport)try(MemoryStack stack=MemoryStack.stackPush()) {
            VkViewport.Buffer viewport=VkViewport.calloc(1,stack);
            viewport(viewport.get(0),state,x,y,width,height);
            commands.viewport(viewport);
        }
    }
    public static VkPipelineMultisampleStateCreateInfo multisampling(VkPipelineMultisampleStateCreateInfo out,
            GlSmallState.SampleState state,MemoryStack stack) {
        int count=(state.samples()+31)/32;
        int[] words=state.words();
        return out.sType$Default().rasterizationSamples(state.samples()).sampleShadingEnable(false)
            .pSampleMask(count==1?stack.ints(words[0]):stack.ints(words[0],words[1]));
    }
    public static int polygonError(int face,int mode,boolean nonSolidEnabled) {
        if (face!=0x0408 || mode!=0x1B00 && mode!=0x1B01 && mode!=0x1B02) return 0x500;
        return mode!=0x1B02 && !nonSolidEnabled?0x502:0;
    }
    public static boolean validPolygon(int face,int mode,boolean nonSolidEnabled) {
        return polygonError(face,mode,nonSolidEnabled)==0;
    }
    public static VkPipelineRasterizationStateCreateInfo rasterization(VkPipelineRasterizationStateCreateInfo out,int vkPolygonMode) {
        if (vkPolygonMode!=VK_POLYGON_MODE_FILL && vkPolygonMode!=VK_POLYGON_MODE_LINE && vkPolygonMode!=VK_POLYGON_MODE_POINT)
            throw new IllegalArgumentException("Invalid Vulkan polygon mode");
        return out.polygonMode(vkPolygonMode);
    }
    private GlSmallStateDescription() { }
}
