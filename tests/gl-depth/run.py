"""Compile REAL depth API and run CPU-only tests, never Gradle/native GPU or downloads."""
from pathlib import Path
import subprocess
import uuid

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'build' / 'gl-depth-tests' / ('run-' + uuid.uuid4().hex)
STUBS = {
 'net/vulkanmod/integration/opengl/GlFrameSync.java': '''package net.vulkanmod.integration.opengl;
public final class GlFrameSync {
    public static <T> T submitAndWait(java.util.function.Supplier<T> read) {
        throw new AssertionError("CPU test must not submit GPU work");
    }
}''',
 'com/mojang/blaze3d/systems/RenderSystem.java': '''package com.mojang.blaze3d.systems; public final class RenderSystem { public static boolean isOnRenderThread(){return true;} }''',
 'net/vulkanmod/integration/opengl/GlCompatState.java': '''package net.vulkanmod.integration.opengl; public final class GlCompatState { public int getInteger(int p){return 0;} public int readFramebuffer(){return 0;} public int drawFramebuffer(){return 0;} public int viewportX(){return 0;} public int viewportY(){return 0;} public int viewportWidth(){return 0;} public int viewportHeight(){return 0;} public int scissorX(){return 0;} public int scissorY(){return 0;} public int scissorWidth(){return 0;} public int scissorHeight(){return 0;} public boolean scissorEnabled(){return false;} public boolean cullEnabled(){return false;} }''',
 'net/vulkanmod/gl/VkGlBuffer.java': '''package net.vulkanmod.gl; public final class VkGlBuffer { public static Object getPixelPackBufferBound(){return null;} }''',
 'net/vulkanmod/gl/VkGlFramebuffer.java': '''package net.vulkanmod.gl; import net.vulkanmod.vulkan.texture.VulkanImage; public final class VkGlFramebuffer { public static boolean readUsesGlRows(){return false;} public static VulkanImage getReadDepthAttachment(){VulkanImage image=new VulkanImage(); image.width=854; image.height=480; image.format=126; return image;} public static void bindFramebuffer(int t,int id){throw new AssertionError("CPU test must not bind GPU");} }''',
 'net/vulkanmod/vulkan/texture/VulkanImage.java': '''package net.vulkanmod.vulkan.texture; public final class VulkanImage { public int width,height,format; public long getId(){return 0;} }''',
 'net/vulkanmod/vulkan/texture/ImageUtil.java': '''package net.vulkanmod.vulkan.texture; import java.nio.ByteBuffer; public final class ImageUtil { public static ByteBuffer downloadDepthPixel(VulkanImage i,int x,int y){throw new AssertionError("CPU test must not call GPU copy");} }''',
 'net/vulkanmod/vulkan/shader/Pipeline.java': '''package net.vulkanmod.vulkan.shader; public class Pipeline {}''',
 'net/vulkanmod/vulkan/Renderer.java': '''package net.vulkanmod.vulkan; import net.vulkanmod.vulkan.shader.Pipeline; public final class Renderer { public static Renderer getInstance(){return new Renderer();} public static boolean isRecording(){return false;} public Pipeline getBoundPipeline(){return null;} public void flushForReadback(){throw new AssertionError("CPU test must not submit GPU");} public void restoreGraphicsPipeline(Pipeline p){} public long getFrameSerial(){return 0;} public MainPass getMainPass(){return new MainPass();} public static Scissor getScissor(){return null;} public static void restoreScissor(Scissor s){} public record Scissor(){} public static final class MainPass { public void rebindMainTarget(){} } }''',
 'net/vulkanmod/vulkan/VRenderSystem.java': '''package net.vulkanmod.vulkan; import net.vulkanmod.integration.opengl.GlCompatState; public final class VRenderSystem { public static GlCompatState getCompatState(){return new GlCompatState();} public static void setViewport(int x,int y,int w,int h){} public static void setScissorBox(int x,int y,int w,int h){} public static void enableScissor(){} public static void disableScissor(){} public static void enableCull(){} public static void disableCull(){} }''',
}
paths = []
for relative, text in STUBS.items():
    path = OUT / 'stubs' / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8')
    paths.append(str(path))
classes = OUT / 'classes'
classes.mkdir(parents=True)
source = ROOT / 'src/main/java/net/vulkanmod/integration/opengl/GlDepthReadback.java'
test = Path(__file__).with_name('GlDepthConversionTest.java')
subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', str(classes), *paths, str(source), str(test)], check=True)
subprocess.run(['java', '-ea', '-cp', str(classes), 'net.vulkanmod.integration.opengl.GlDepthConversionTest'], check=True)
print('CPU-only output:', OUT)
