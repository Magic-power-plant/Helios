package test.glredirect;

import net.vulkanmod.vulkan.texture.GlCompressedFormats;
import net.vulkanmod.vulkan.texture.ImageSubresourcePlan;
import net.vulkanmod.vulkan.texture.ImageTransferPlan;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK11.VK_IMAGE_CREATE_2D_ARRAY_COMPATIBLE_BIT;

/** Real production descriptors and real host Vulkan structs. Does not initialize any Vulkan device. */
public final class ImageTransferRegressionTest {
    private static int assertions;
    private static void check(boolean condition) { assertions++; if (!condition) throw new AssertionError("assertion " + assertions); }
    private static void invalid(Runnable action) {
        assertions++;
        try { action.run(); } catch (IllegalArgumentException | ArithmeticException expected) { return; }
        throw new AssertionError("expected rejected image geometry " + assertions);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        var array = new ImageSubresourcePlan.Image(32,16,1,9,6,VK_IMAGE_VIEW_TYPE_2D_ARRAY);
        var cube = new ImageSubresourcePlan.Image(32,32,1,6,6,VK_IMAGE_VIEW_TYPE_CUBE);
        var volume = new ImageSubresourcePlan.Image(32,16,8,1,6,VK_IMAGE_VIEW_TYPE_3D);
        check(array.mipWidth(5)==1 && array.mipHeight(5)==1 && array.layers()==9);
        check(volume.mipDepth(0)==8 && volume.mipDepth(1)==4 && volume.mipDepth(5)==1);
        check((volume.flags() & VK_IMAGE_CREATE_2D_ARRAY_COMPATIBLE_BIT)!=0);
        check(cube.type()==VK_IMAGE_TYPE_2D && cube.flags()==VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT);
        invalid(()->new ImageSubresourcePlan.Image(8,4,1,6,1,VK_IMAGE_VIEW_TYPE_CUBE));
        invalid(()->new ImageSubresourcePlan.Image(8,8,1,5,1,VK_IMAGE_VIEW_TYPE_CUBE));
        invalid(()->new ImageSubresourcePlan.Image(8,8,2,2,1,VK_IMAGE_VIEW_TYPE_3D));
        invalid(()->new ImageSubresourcePlan.Image(8,8,1,2,1,VK_IMAGE_VIEW_TYPE_2D));
        invalid(()->new ImageSubresourcePlan.Image(8,8,1,1,5,VK_IMAGE_VIEW_TYPE_2D));
        invalid(()->new ImageSubresourcePlan.Image(8,0,1,1,1,VK_IMAGE_VIEW_TYPE_2D));
        try(MemoryStack stack=MemoryStack.stackPush()) {
            var allocated=volume.describe(VkImageCreateInfo.calloc(stack),VK_FORMAT_R8G8B8A8_UNORM,VK_IMAGE_TILING_OPTIMAL,VK_IMAGE_USAGE_SAMPLED_BIT);
            check(allocated.sType()==VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO);
            check(allocated.imageType()==VK_IMAGE_TYPE_3D && allocated.extent().depth()==8);
            check(allocated.arrayLayers()==1 && allocated.mipLevels()==6);
            check(allocated.samples()==VK_SAMPLE_COUNT_1_BIT && allocated.flags()==VK_IMAGE_CREATE_2D_ARRAY_COMPATIBLE_BIT);
            var view=new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_2D,VK_IMAGE_ASPECT_COLOR_BIT,1,1,3,1,
                    VK_COMPONENT_SWIZZLE_B,VK_COMPONENT_SWIZZLE_G,VK_COMPONENT_SWIZZLE_R,VK_COMPONENT_SWIZZLE_ONE);
            var info=view.describe(VkImageViewCreateInfo.calloc(stack),volume,123,VK_FORMAT_R8G8B8A8_UNORM);
            check(info.image()==123 && info.viewType()==VK_IMAGE_VIEW_TYPE_2D);
            check(info.subresourceRange().baseMipLevel()==1 && info.subresourceRange().baseArrayLayer()==3);
            check(info.subresourceRange().layerCount()==1 && info.components().r()==VK_COMPONENT_SWIZZLE_B && info.components().a()==VK_COMPONENT_SWIZZLE_ONE);
            invalid(()->new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_2D,VK_IMAGE_ASPECT_COLOR_BIT,1,2,0,1,0,0,0,0).validate(volume));
            invalid(()->new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_2D,VK_IMAGE_ASPECT_COLOR_BIT,1,1,4,1,0,0,0,0).validate(volume));
            invalid(()->new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_CUBE,VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,6,0,0,0,0).validate(array));
            for(int face=0;face<6;face++) {
                var faceView=new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_2D,VK_IMAGE_ASPECT_COLOR_BIT,0,1,face,1,0,0,0,0);
                faceView.validate(cube);
                check(faceView.describe(info,cube,45,VK_FORMAT_R8G8B8A8_UNORM).subresourceRange().baseArrayLayer()==face);
            }
            var region=new ImageTransferPlan(1,2,4,1,2,0,7,5,1);
            region.validate(array,null);
            var copy=region.describe(VkBufferImageCopy.calloc(stack),VK_IMAGE_ASPECT_COLOR_BIT,128);
            check(copy.bufferOffset()==128 && copy.bufferRowLength()==0 && copy.bufferImageHeight()==0);
            check(copy.imageSubresource().baseArrayLayer()==2 && copy.imageSubresource().layerCount()==4);
            check(copy.imageOffset().x()==1 && copy.imageOffset().y()==2 && copy.imageExtent().depth()==1);
            check(region.byteSize(4,null)==7*5*4*4);
            var volumetric=new ImageTransferPlan(1,0,1,1,1,1,5,3,2);
            volumetric.validate(volume,null);
            volumetric.describe(copy,VK_IMAGE_ASPECT_COLOR_BIT,0);
            check(copy.imageOffset().z()==1 && copy.imageExtent().depth()==2 && copy.imageSubresource().layerCount()==1);
            invalid(()->new ImageTransferPlan(0,0,1,0,0,1,1,1,1).validate(array,null));
            invalid(()->new ImageTransferPlan(0,0,2,0,0,0,1,1,1).validate(volume,null));
            invalid(()->new ImageTransferPlan(1,8,2,0,0,0,1,1,1).validate(array,null));
            invalid(()->new ImageTransferPlan(0,0,1,Integer.MAX_VALUE,0,0,1,1,1).validate(array,null));
            var source=new ImageTransferPlan(0,0,1,2,3,0,4,4,1);
            var dest=new ImageTransferPlan(1,0,1,0,0,2,4,4,1);
            var imageCopy=ImageTransferPlan.describeCopy(VkImageCopy.calloc(stack),source,dest,VK_IMAGE_ASPECT_COLOR_BIT,VK_IMAGE_ASPECT_COLOR_BIT);
            check(imageCopy.srcOffset().x()==2 && imageCopy.dstOffset().z()==2 && imageCopy.extent().depth()==1);
            check(imageCopy.dstSubresource().mipLevel()==1 && imageCopy.srcSubresource().layerCount()==1);
            check(source.overlaps(new ImageTransferPlan(0,0,1,3,3,0,4,4,1)));
            check(!source.overlaps(new ImageTransferPlan(0,1,1,2,3,0,4,4,1)));
            check(!source.overlaps(new ImageTransferPlan(1,0,1,2,3,0,4,4,1)));
            invalid(()->source.describe(copy,VK_IMAGE_ASPECT_DEPTH_BIT|VK_IMAGE_ASPECT_STENCIL_BIT,0));
            invalid(()->ImageTransferPlan.describeCopy(imageCopy,source,dest,VK_IMAGE_ASPECT_COLOR_BIT,VK_IMAGE_ASPECT_DEPTH_BIT));
            var barrier=ImageTransferPlan.visibility(VkMemoryBarrier.calloc(stack),true);
            check(barrier.sType()==VK_STRUCTURE_TYPE_MEMORY_BARRIER && barrier.srcAccessMask()==VK_ACCESS_MEMORY_WRITE_BIT);
            check(barrier.dstAccessMask()==(VK_ACCESS_TRANSFER_READ_BIT|VK_ACCESS_TRANSFER_WRITE_BIT));
            ImageTransferPlan.visibility(barrier,false);
            check(barrier.srcAccessMask()==VK_ACCESS_TRANSFER_WRITE_BIT && barrier.dstAccessMask()==(VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT));
            long oldHandle=info.image();
            invalid(()->new ImageSubresourcePlan.View(VK_IMAGE_VIEW_TYPE_2D,VK_IMAGE_ASPECT_COLOR_BIT,1,1,4,1,0,0,0,0)
                .describe(info,volume,999,VK_FORMAT_R8G8B8A8_UNORM));
            check(info.image()==oldHandle);

        }
        for(var block:GlCompressedFormats.formats()) {
            check(GlCompressedFormats.forGl(block.glFormat()).equals(block));
            check(GlCompressedFormats.forVk(block.vkFormat()).equals(block));
            check(block.byteSize(7,5,2,3)==(long)2*2*2*3*block.bytesPerBlock());
            var edgeImage=new ImageSubresourcePlan.Image(7,5,1,2,3,VK_IMAGE_VIEW_TYPE_2D_ARRAY);
            var edge=new ImageTransferPlan(0,1,1,4,4,0,3,1,1);
            edge.validate(edgeImage,block);
            check(edge.byteSize(0,block)==block.bytesPerBlock());
            check(ImageTransferPlan.stagingAlignment(0,block)==block.bytesPerBlock());
            check(!GlCompressedFormats.compressionEnabled(block.vkFormat(),false,false));
            check(GlCompressedFormats.compressionEnabled(block.vkFormat(),true,true));
            invalid(()->new ImageTransferPlan(0,0,1,1,0,0,4,4,1).validate(edgeImage,block));
            invalid(()->new ImageTransferPlan(0,0,1,0,0,0,3,4,1).validate(edgeImage,block));
        }
        check(GlCompressedFormats.forGl(0x8DBB).vkFormat()==VK_FORMAT_BC4_UNORM_BLOCK);
        check(GlCompressedFormats.forGl(0x8DBC).vkFormat()==VK_FORMAT_BC4_SNORM_BLOCK);
        check(GlCompressedFormats.forGl(0x8DBD).vkFormat()==VK_FORMAT_BC5_UNORM_BLOCK);
        check(GlCompressedFormats.forGl(0x8DBE).vkFormat()==VK_FORMAT_BC5_SNORM_BLOCK);
        check(GlCompressedFormats.forGl(-1)==null && GlCompressedFormats.forVk(-1)==null);
        invalid(()->new ImageTransferPlan(0,0,Integer.MAX_VALUE,0,0,0,Integer.MAX_VALUE,Integer.MAX_VALUE,2).byteSize(16,null));
        check(!GlCompressedFormats.compressionEnabled(VK_FORMAT_BC4_UNORM_BLOCK,false,true));
        check(GlCompressedFormats.compressionEnabled(VK_FORMAT_BC4_UNORM_BLOCK,true,false));
        check(!GlCompressedFormats.compressionEnabled(VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK,true,false));
        check(GlCompressedFormats.compressionEnabled(VK_FORMAT_ETC2_R8G8B8_UNORM_BLOCK,false,true));
        check(GlCompressedFormats.compressionEnabled(VK_FORMAT_R8G8B8A8_UNORM,false,false));
        for(int texelBytes:new int[]{1,2,3,4,6,8,12,16}) {
            int alignment=ImageTransferPlan.stagingAlignment(texelBytes,null);
            check(alignment%4==0 && alignment%texelBytes==0);
        }
        invalid(()->ImageTransferPlan.stagingAlignment(0,null));
        for(boolean nativeSource:new boolean[]{false,true}) {
            java.nio.ByteBuffer source=nativeSource?org.lwjgl.system.MemoryUtil.memAlloc(16):java.nio.ByteBuffer.allocate(16);
            try {
                for(int i=0;i<16;i++)source.put(i,(byte)(i+7));
                source.position(3).limit(12);
                java.nio.ByteBuffer copy=ImageTransferPlan.copyDownloadedBytes(source.asReadOnlyBuffer());
                try {
                    check(copy.isDirect() && copy.remaining()==9 && copy.order()==java.nio.ByteOrder.nativeOrder());
                    check(source.position()==3 && source.limit()==12);
                    for(int i=0;i<9;i++)check(copy.get(i)==(byte)(i+10));
                    source.put(3,(byte)0);
                    check(copy.get(0)==10); // Independent caller-owned native allocation, not a view of staging.
                } finally { org.lwjgl.system.MemoryUtil.memFree(copy); }
            } finally { if(nativeSource)org.lwjgl.system.MemoryUtil.memFree(source); }
        }
        System.out.println("PASS image allocation/view/transfer/block descriptors assertions="+assertions);
    }
}
