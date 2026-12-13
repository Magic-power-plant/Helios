package net.vulkanmod.integration.opengl;

import com.mojang.blaze3d.systems.RenderSystem;
import net.vulkanmod.vulkan.Renderer;
import net.vulkanmod.vulkan.VRenderSystem;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Java entry points used by the Forge GL call-site coremod. */
public final class GlCallsiteDispatch {
    private static final Logger LOGGER = LogManager.getLogger("VulkanModGLRedirect");
    // Only audited fixed functions are admitted. Call counts never grow a per-call diagnostic map.
    private static final Counters BIND = new Counters();
    private static final Counters STATUS = new Counters();
    private static final Counters SCISSOR = new Counters();

    private static final java.util.Map<String, Counters> SERVICE_COUNTERS = java.util.Map.ofEntries(
            java.util.Map.entry("glEnable", new Counters()),
            java.util.Map.entry("glDisable", new Counters()),
            java.util.Map.entry("glLogicOp", new Counters()),
            java.util.Map.entry("glCreateShader", new Counters()),
            java.util.Map.entry("nglShaderSource", new Counters()),
            java.util.Map.entry("glCompileShader", new Counters()),
            java.util.Map.entry("glGetShaderi", new Counters()),
            java.util.Map.entry("glGetShaderInfoLog", new Counters()),
            java.util.Map.entry("glDeleteShader", new Counters()),
            java.util.Map.entry("glAttachShader", new Counters()),
            java.util.Map.entry("glCreateProgram", new Counters()),
            java.util.Map.entry("glLinkProgram", new Counters()),
            java.util.Map.entry("glGetProgrami", new Counters()),
            java.util.Map.entry("glGetProgramInfoLog", new Counters()),
            java.util.Map.entry("glUseProgram", new Counters()),
            java.util.Map.entry("glDeleteProgram", new Counters()),
            java.util.Map.entry("glGetUniformLocation", new Counters()),
            java.util.Map.entry("glUniform1f", new Counters()),
            java.util.Map.entry("glUniform2f", new Counters()),
            java.util.Map.entry("glUniform3f", new Counters()),
            java.util.Map.entry("glUniform4f", new Counters()),
            java.util.Map.entry("glUniform1i", new Counters()),
            java.util.Map.entry("glUniform2i", new Counters()),
            java.util.Map.entry("glUniform3i", new Counters()),
            java.util.Map.entry("glUniform4i", new Counters()),
            java.util.Map.entry("glUniformMatrix2fv", new Counters()),
            java.util.Map.entry("glUniformMatrix4fv", new Counters()),
            java.util.Map.entry("glReadPixels", new Counters()),
            java.util.Map.entry("getCapabilities", new Counters()),
            java.util.Map.entry("glGetIntegerv", new Counters()),
            // BEGIN generated core counters
            java.util.Map.entry("glActiveTexture", new Counters()),
            java.util.Map.entry("glBeginQuery", new Counters()),
            java.util.Map.entry("glBindAttribLocation", new Counters()),
            java.util.Map.entry("glBindBuffer", new Counters()),
            java.util.Map.entry("glBindBufferBase", new Counters()),
            java.util.Map.entry("glBindBufferRange", new Counters()),
            java.util.Map.entry("glBindFragDataLocation", new Counters()),
            java.util.Map.entry("glBindFragDataLocationIndexed", new Counters()),
            java.util.Map.entry("glBindRenderbuffer", new Counters()),
            java.util.Map.entry("glBindSampler", new Counters()),
            java.util.Map.entry("glBindTexture", new Counters()),
            java.util.Map.entry("glBindVertexArray", new Counters()),
            java.util.Map.entry("glBlendColor", new Counters()),
            java.util.Map.entry("glBlendEquation", new Counters()),
            java.util.Map.entry("glBlendEquationSeparate", new Counters()),
            java.util.Map.entry("glBlendFunc", new Counters()),
            java.util.Map.entry("glBlendFuncSeparate", new Counters()),
            java.util.Map.entry("glBlitFramebuffer", new Counters()),
            java.util.Map.entry("glBufferData", new Counters()),
            java.util.Map.entry("glBufferSubData", new Counters()),
            java.util.Map.entry("glClampColor", new Counters()),
            java.util.Map.entry("glClear", new Counters()),
            java.util.Map.entry("glClearBufferfi", new Counters()),
            java.util.Map.entry("glClearBufferfv", new Counters()),
            java.util.Map.entry("glClearBufferiv", new Counters()),
            java.util.Map.entry("glClearBufferuiv", new Counters()),
            java.util.Map.entry("glClearColor", new Counters()),
            java.util.Map.entry("glClearDepth", new Counters()),
            java.util.Map.entry("glClearStencil", new Counters()),
            java.util.Map.entry("glClientWaitSync", new Counters()),
            java.util.Map.entry("glColorMask", new Counters()),
            java.util.Map.entry("glColorMaski", new Counters()),
            java.util.Map.entry("glCompressedTexImage1D", new Counters()),
            java.util.Map.entry("glCompressedTexImage2D", new Counters()),
            java.util.Map.entry("glCompressedTexImage3D", new Counters()),
            java.util.Map.entry("glCompressedTexSubImage1D", new Counters()),
            java.util.Map.entry("glCompressedTexSubImage2D", new Counters()),
            java.util.Map.entry("glCompressedTexSubImage3D", new Counters()),
            java.util.Map.entry("glCopyBufferSubData", new Counters()),
            java.util.Map.entry("glCopyTexImage1D", new Counters()),
            java.util.Map.entry("glCopyTexImage2D", new Counters()),
            java.util.Map.entry("glCopyTexSubImage1D", new Counters()),
            java.util.Map.entry("glCopyTexSubImage2D", new Counters()),
            java.util.Map.entry("glCopyTexSubImage3D", new Counters()),
            java.util.Map.entry("glCreateBuffers", new Counters()),
            java.util.Map.entry("glCullFace", new Counters()),
            java.util.Map.entry("glDebugMessageCallback", new Counters()),
            java.util.Map.entry("glDeleteBuffers", new Counters()),
            java.util.Map.entry("glDeleteFramebuffers", new Counters()),
            java.util.Map.entry("glDeleteQueries", new Counters()),
            java.util.Map.entry("glDeleteRenderbuffers", new Counters()),
            java.util.Map.entry("glDeleteSamplers", new Counters()),
            java.util.Map.entry("glDeleteSync", new Counters()),
            java.util.Map.entry("glDeleteTextures", new Counters()),
            java.util.Map.entry("glDeleteVertexArrays", new Counters()),
            java.util.Map.entry("glDepthFunc", new Counters()),
            java.util.Map.entry("glDepthMask", new Counters()),
            java.util.Map.entry("glDepthRange", new Counters()),
            java.util.Map.entry("glDetachShader", new Counters()),
            java.util.Map.entry("glDisableVertexAttribArray", new Counters()),
            java.util.Map.entry("glDisablei", new Counters()),
            java.util.Map.entry("glDrawArrays", new Counters()),
            java.util.Map.entry("glDrawArraysInstanced", new Counters()),
            java.util.Map.entry("glDrawBuffer", new Counters()),
            java.util.Map.entry("glDrawBuffers", new Counters()),
            java.util.Map.entry("glDrawElements", new Counters()),
            java.util.Map.entry("glDrawElementsBaseVertex", new Counters()),
            java.util.Map.entry("glDrawElementsInstanced", new Counters()),
            java.util.Map.entry("glDrawElementsInstancedBaseVertex", new Counters()),
            java.util.Map.entry("glDrawRangeElements", new Counters()),
            java.util.Map.entry("glDrawRangeElementsBaseVertex", new Counters()),
            java.util.Map.entry("glEnableVertexAttribArray", new Counters()),
            java.util.Map.entry("glEnablei", new Counters()),
            java.util.Map.entry("glEndQuery", new Counters()),
            java.util.Map.entry("glFenceSync", new Counters()),
            java.util.Map.entry("glFinish", new Counters()),
            java.util.Map.entry("glFlush", new Counters()),
            java.util.Map.entry("glFlushMappedBufferRange", new Counters()),
            java.util.Map.entry("glFramebufferRenderbuffer", new Counters()),
            java.util.Map.entry("glFramebufferTexture", new Counters()),
            java.util.Map.entry("glFramebufferTexture1D", new Counters()),
            java.util.Map.entry("glFramebufferTexture2D", new Counters()),
            java.util.Map.entry("glFramebufferTexture3D", new Counters()),
            java.util.Map.entry("glFramebufferTextureLayer", new Counters()),
            java.util.Map.entry("glFrontFace", new Counters()),
            java.util.Map.entry("glGenBuffers", new Counters()),
            java.util.Map.entry("glGenFramebuffers", new Counters()),
            java.util.Map.entry("glGenQueries", new Counters()),
            java.util.Map.entry("glGenRenderbuffers", new Counters()),
            java.util.Map.entry("glGenSamplers", new Counters()),
            java.util.Map.entry("glGenTextures", new Counters()),
            java.util.Map.entry("glGenVertexArrays", new Counters()),
            java.util.Map.entry("glGenerateMipmap", new Counters()),
            java.util.Map.entry("glGetActiveAttrib", new Counters()),
            java.util.Map.entry("glGetActiveUniform", new Counters()),
            java.util.Map.entry("glGetActiveUniformBlockName", new Counters()),
            java.util.Map.entry("glGetActiveUniformBlocki", new Counters()),
            java.util.Map.entry("glGetActiveUniformBlockiv", new Counters()),
            java.util.Map.entry("glGetActiveUniformName", new Counters()),
            java.util.Map.entry("glGetActiveUniformsi", new Counters()),
            java.util.Map.entry("glGetActiveUniformsiv", new Counters()),
            java.util.Map.entry("glGetAttachedShaders", new Counters()),
            java.util.Map.entry("glGetAttribLocation", new Counters()),
            java.util.Map.entry("glGetBoolean", new Counters()),
            java.util.Map.entry("glGetBooleani", new Counters()),
            java.util.Map.entry("glGetBooleani_v", new Counters()),
            java.util.Map.entry("glGetBooleanv", new Counters()),
            java.util.Map.entry("glGetBufferParameteri", new Counters()),
            java.util.Map.entry("glGetBufferParameteri64", new Counters()),
            java.util.Map.entry("glGetBufferParameteri64v", new Counters()),
            java.util.Map.entry("glGetBufferParameteriv", new Counters()),
            java.util.Map.entry("glGetBufferPointer", new Counters()),
            java.util.Map.entry("glGetBufferPointerv", new Counters()),
            java.util.Map.entry("glGetBufferSubData", new Counters()),
            java.util.Map.entry("glGetCompressedTexImage", new Counters()),
            java.util.Map.entry("glGetDouble", new Counters()),
            java.util.Map.entry("glGetDoublev", new Counters()),
            java.util.Map.entry("glGetError", new Counters()),
            java.util.Map.entry("glGetFloat", new Counters()),
            java.util.Map.entry("glGetFloatv", new Counters()),
            java.util.Map.entry("glGetFragDataIndex", new Counters()),
            java.util.Map.entry("glGetFragDataLocation", new Counters()),
            java.util.Map.entry("glGetFramebufferAttachmentParameteri", new Counters()),
            java.util.Map.entry("glGetFramebufferAttachmentParameteriv", new Counters()),
            java.util.Map.entry("glGetInteger", new Counters()),
            java.util.Map.entry("glGetInteger64", new Counters()),
            java.util.Map.entry("glGetInteger64i", new Counters()),
            java.util.Map.entry("glGetInteger64i_v", new Counters()),
            java.util.Map.entry("glGetInteger64v", new Counters()),
            java.util.Map.entry("glGetIntegeri", new Counters()),
            java.util.Map.entry("glGetIntegeri_v", new Counters()),
            java.util.Map.entry("glGetMultisamplef", new Counters()),
            java.util.Map.entry("glGetMultisamplefv", new Counters()),
            java.util.Map.entry("glGetPointer", new Counters()),
            java.util.Map.entry("glGetPointerv", new Counters()),
            java.util.Map.entry("glGetProgramiv", new Counters()),
            java.util.Map.entry("glGetQueryObjecti", new Counters()),
            java.util.Map.entry("glGetQueryObjecti64", new Counters()),
            java.util.Map.entry("glGetQueryObjecti64v", new Counters()),
            java.util.Map.entry("glGetQueryObjectiv", new Counters()),
            java.util.Map.entry("glGetQueryObjectui", new Counters()),
            java.util.Map.entry("glGetQueryObjectui64", new Counters()),
            java.util.Map.entry("glGetQueryObjectui64v", new Counters()),
            java.util.Map.entry("glGetQueryObjectuiv", new Counters()),
            java.util.Map.entry("glGetQueryi", new Counters()),
            java.util.Map.entry("glGetQueryiv", new Counters()),
            java.util.Map.entry("glGetRenderbufferParameteri", new Counters()),
            java.util.Map.entry("glGetRenderbufferParameteriv", new Counters()),
            java.util.Map.entry("glGetSamplerParameterIi", new Counters()),
            java.util.Map.entry("glGetSamplerParameterIiv", new Counters()),
            java.util.Map.entry("glGetSamplerParameterIui", new Counters()),
            java.util.Map.entry("glGetSamplerParameterIuiv", new Counters()),
            java.util.Map.entry("glGetSamplerParameterf", new Counters()),
            java.util.Map.entry("glGetSamplerParameterfv", new Counters()),
            java.util.Map.entry("glGetSamplerParameteri", new Counters()),
            java.util.Map.entry("glGetSamplerParameteriv", new Counters()),
            java.util.Map.entry("glGetShaderSource", new Counters()),
            java.util.Map.entry("glGetShaderiv", new Counters()),
            java.util.Map.entry("glGetString", new Counters()),
            java.util.Map.entry("glGetStringi", new Counters()),
            java.util.Map.entry("glGetSynci", new Counters()),
            java.util.Map.entry("glGetSynciv", new Counters()),
            java.util.Map.entry("glGetTexImage", new Counters()),
            java.util.Map.entry("glGetTexLevelParameterf", new Counters()),
            java.util.Map.entry("glGetTexLevelParameterfv", new Counters()),
            java.util.Map.entry("glGetTexLevelParameteri", new Counters()),
            java.util.Map.entry("glGetTexLevelParameteriv", new Counters()),
            java.util.Map.entry("glGetTexParameterIi", new Counters()),
            java.util.Map.entry("glGetTexParameterIiv", new Counters()),
            java.util.Map.entry("glGetTexParameterIui", new Counters()),
            java.util.Map.entry("glGetTexParameterIuiv", new Counters()),
            java.util.Map.entry("glGetTexParameterf", new Counters()),
            java.util.Map.entry("glGetTexParameterfv", new Counters()),
            java.util.Map.entry("glGetTexParameteri", new Counters()),
            java.util.Map.entry("glGetTexParameteriv", new Counters()),
            java.util.Map.entry("glGetUniformBlockIndex", new Counters()),
            java.util.Map.entry("glGetUniformIndices", new Counters()),
            java.util.Map.entry("glGetUniformf", new Counters()),
            java.util.Map.entry("glGetUniformfv", new Counters()),
            java.util.Map.entry("glGetUniformi", new Counters()),
            java.util.Map.entry("glGetUniformiv", new Counters()),
            java.util.Map.entry("glGetUniformui", new Counters()),
            java.util.Map.entry("glGetUniformuiv", new Counters()),
            java.util.Map.entry("glGetVertexAttribIi", new Counters()),
            java.util.Map.entry("glGetVertexAttribIiv", new Counters()),
            java.util.Map.entry("glGetVertexAttribIui", new Counters()),
            java.util.Map.entry("glGetVertexAttribIuiv", new Counters()),
            java.util.Map.entry("glGetVertexAttribPointer", new Counters()),
            java.util.Map.entry("glGetVertexAttribPointerv", new Counters()),
            java.util.Map.entry("glGetVertexAttribdv", new Counters()),
            java.util.Map.entry("glGetVertexAttribfv", new Counters()),
            java.util.Map.entry("glGetVertexAttribi", new Counters()),
            java.util.Map.entry("glGetVertexAttribiv", new Counters()),
            java.util.Map.entry("glHint", new Counters()),
            java.util.Map.entry("glIsBuffer", new Counters()),
            java.util.Map.entry("glIsEnabled", new Counters()),
            java.util.Map.entry("glIsEnabledi", new Counters()),
            java.util.Map.entry("glIsFramebuffer", new Counters()),
            java.util.Map.entry("glIsProgram", new Counters()),
            java.util.Map.entry("glIsQuery", new Counters()),
            java.util.Map.entry("glIsRenderbuffer", new Counters()),
            java.util.Map.entry("glIsSampler", new Counters()),
            java.util.Map.entry("glIsShader", new Counters()),
            java.util.Map.entry("glIsSync", new Counters()),
            java.util.Map.entry("glIsTexture", new Counters()),
            java.util.Map.entry("glIsVertexArray", new Counters()),
            java.util.Map.entry("glLineWidth", new Counters()),
            java.util.Map.entry("glLoadIdentity", new Counters()),
            java.util.Map.entry("glLoadMatrixf", new Counters()),
            java.util.Map.entry("glMapBuffer", new Counters()),
            java.util.Map.entry("glMapBufferRange", new Counters()),
            java.util.Map.entry("glBeginConditionalRender", new Counters()),
            java.util.Map.entry("glEndConditionalRender", new Counters()),
            java.util.Map.entry("glBeginTransformFeedback", new Counters()),
            java.util.Map.entry("glEndTransformFeedback", new Counters()),
            java.util.Map.entry("nglTransformFeedbackVaryings", new Counters()),
            java.util.Map.entry("glTransformFeedbackVaryings", new Counters()),
            java.util.Map.entry("nglGetTransformFeedbackVarying", new Counters()),
            java.util.Map.entry("glGetTransformFeedbackVarying", new Counters()),
            java.util.Map.entry("glTexImage2DMultisample", new Counters()),
            java.util.Map.entry("glTexImage3DMultisample", new Counters()),
            java.util.Map.entry("glBegin", new Counters()),
            java.util.Map.entry("glEnd", new Counters()),
            java.util.Map.entry("glVertex2f", new Counters()),
            java.util.Map.entry("glVertex3f", new Counters()),
            java.util.Map.entry("glVertex4f", new Counters()),
            java.util.Map.entry("glVertex2d", new Counters()),
            java.util.Map.entry("glVertex3d", new Counters()),
            java.util.Map.entry("glVertex2i", new Counters()),
            java.util.Map.entry("glColor3f", new Counters()),
            java.util.Map.entry("glColor4f", new Counters()),
            java.util.Map.entry("glNormal3f", new Counters()),
            java.util.Map.entry("glTexCoord2f", new Counters()),
            java.util.Map.entry("glTexCoord2d", new Counters()),
            java.util.Map.entry("glShadeModel", new Counters()),
            java.util.Map.entry("glAlphaFunc", new Counters()),
            java.util.Map.entry("glTexEnvi", new Counters()),
            java.util.Map.entry("glFogf", new Counters()),
            java.util.Map.entry("glFogi", new Counters()),
            java.util.Map.entry("glGenLists", new Counters()),
            java.util.Map.entry("glNewList", new Counters()),
            java.util.Map.entry("glEndList", new Counters()),
            java.util.Map.entry("glCallList", new Counters()),
            java.util.Map.entry("glIsList", new Counters()),
            java.util.Map.entry("glDeleteLists", new Counters()),
            java.util.Map.entry("glMatrixMode", new Counters()),
            java.util.Map.entry("glMultMatrixf", new Counters()),
            java.util.Map.entry("glMultiDrawArrays", new Counters()),
            java.util.Map.entry("glMultiDrawElements", new Counters()),
            java.util.Map.entry("glMultiDrawElementsBaseVertex", new Counters()),
            java.util.Map.entry("glOrtho", new Counters()),
            java.util.Map.entry("glPixelStoref", new Counters()),
            java.util.Map.entry("glPixelStorei", new Counters()),
            java.util.Map.entry("glPointParameterf", new Counters()),
            java.util.Map.entry("glPointParameterfv", new Counters()),
            java.util.Map.entry("glPointParameteri", new Counters()),
            java.util.Map.entry("glPointParameteriv", new Counters()),
            java.util.Map.entry("glPointSize", new Counters()),
            java.util.Map.entry("glPolygonMode", new Counters()),
            java.util.Map.entry("glPolygonOffset", new Counters()),
            java.util.Map.entry("glPopDebugGroup", new Counters()),
            java.util.Map.entry("glPopMatrix", new Counters()),
            java.util.Map.entry("glPrimitiveRestartIndex", new Counters()),
            java.util.Map.entry("glProvokingVertex", new Counters()),
            java.util.Map.entry("glPushDebugGroup", new Counters()),
            java.util.Map.entry("glPushMatrix", new Counters()),
            java.util.Map.entry("glQueryCounter", new Counters()),
            java.util.Map.entry("glReadBuffer", new Counters()),
            java.util.Map.entry("glRenderbufferStorage", new Counters()),
            java.util.Map.entry("glRenderbufferStorageMultisample", new Counters()),
            java.util.Map.entry("glRotated", new Counters()),
            java.util.Map.entry("glRotatef", new Counters()),
            java.util.Map.entry("glSampleCoverage", new Counters()),
            java.util.Map.entry("glSampleMaski", new Counters()),
            java.util.Map.entry("glSamplerParameterIiv", new Counters()),
            java.util.Map.entry("glSamplerParameterIuiv", new Counters()),
            java.util.Map.entry("glSamplerParameterf", new Counters()),
            java.util.Map.entry("glSamplerParameterfv", new Counters()),
            java.util.Map.entry("glSamplerParameteri", new Counters()),
            java.util.Map.entry("glSamplerParameteriv", new Counters()),
            java.util.Map.entry("glScaled", new Counters()),
            java.util.Map.entry("glScalef", new Counters()),
            java.util.Map.entry("glShaderSource", new Counters()),
            java.util.Map.entry("glShaderStorageBlockBinding", new Counters()),
            java.util.Map.entry("glStencilFunc", new Counters()),
            java.util.Map.entry("glStencilFuncSeparate", new Counters()),
            java.util.Map.entry("glStencilMask", new Counters()),
            java.util.Map.entry("glStencilMaskSeparate", new Counters()),
            java.util.Map.entry("glStencilOp", new Counters()),
            java.util.Map.entry("glStencilOpSeparate", new Counters()),
            java.util.Map.entry("glTexBuffer", new Counters()),
            java.util.Map.entry("glTexImage1D", new Counters()),
            java.util.Map.entry("glTexImage2D", new Counters()),
            java.util.Map.entry("glTexImage3D", new Counters()),
            java.util.Map.entry("glTexParameterIi", new Counters()),
            java.util.Map.entry("glTexParameterIiv", new Counters()),
            java.util.Map.entry("glTexParameterIui", new Counters()),
            java.util.Map.entry("glTexParameterIuiv", new Counters()),
            java.util.Map.entry("glTexParameterf", new Counters()),
            java.util.Map.entry("glTexParameterfv", new Counters()),
            java.util.Map.entry("glTexParameteri", new Counters()),
            java.util.Map.entry("glTexParameteriv", new Counters()),
            java.util.Map.entry("glTexSubImage1D", new Counters()),
            java.util.Map.entry("glTexSubImage2D", new Counters()),
            java.util.Map.entry("glTexSubImage3D", new Counters()),
            java.util.Map.entry("glTranslated", new Counters()),
            java.util.Map.entry("glTranslatef", new Counters()),
            java.util.Map.entry("glUniform1fv", new Counters()),
            java.util.Map.entry("glUniform1iv", new Counters()),
            java.util.Map.entry("glUniform1ui", new Counters()),
            java.util.Map.entry("glUniform1uiv", new Counters()),
            java.util.Map.entry("glUniform2fv", new Counters()),
            java.util.Map.entry("glUniform2iv", new Counters()),
            java.util.Map.entry("glUniform2ui", new Counters()),
            java.util.Map.entry("glUniform2uiv", new Counters()),
            java.util.Map.entry("glUniform3fv", new Counters()),
            java.util.Map.entry("glUniform3iv", new Counters()),
            java.util.Map.entry("glUniform3ui", new Counters()),
            java.util.Map.entry("glUniform3uiv", new Counters()),
            java.util.Map.entry("glUniform4fv", new Counters()),
            java.util.Map.entry("glUniform4iv", new Counters()),
            java.util.Map.entry("glUniform4ui", new Counters()),
            java.util.Map.entry("glUniform4uiv", new Counters()),
            java.util.Map.entry("glUniformBlockBinding", new Counters()),
            java.util.Map.entry("glUniformMatrix2x3fv", new Counters()),
            java.util.Map.entry("glUniformMatrix2x4fv", new Counters()),
            java.util.Map.entry("glUniformMatrix3fv", new Counters()),
            java.util.Map.entry("glUniformMatrix3x2fv", new Counters()),
            java.util.Map.entry("glUniformMatrix3x4fv", new Counters()),
            java.util.Map.entry("glUniformMatrix4x2fv", new Counters()),
            java.util.Map.entry("glUniformMatrix4x3fv", new Counters()),
            java.util.Map.entry("glUnmapBuffer", new Counters()),
            java.util.Map.entry("glValidateProgram", new Counters()),
            java.util.Map.entry("glVertexAttrib1d", new Counters()),
            java.util.Map.entry("glVertexAttrib1dv", new Counters()),
            java.util.Map.entry("glVertexAttrib1f", new Counters()),
            java.util.Map.entry("glVertexAttrib1fv", new Counters()),
            java.util.Map.entry("glVertexAttrib1s", new Counters()),
            java.util.Map.entry("glVertexAttrib1sv", new Counters()),
            java.util.Map.entry("glVertexAttrib2d", new Counters()),
            java.util.Map.entry("glVertexAttrib2dv", new Counters()),
            java.util.Map.entry("glVertexAttrib2f", new Counters()),
            java.util.Map.entry("glVertexAttrib2fv", new Counters()),
            java.util.Map.entry("glVertexAttrib2s", new Counters()),
            java.util.Map.entry("glVertexAttrib2sv", new Counters()),
            java.util.Map.entry("glVertexAttrib3d", new Counters()),
            java.util.Map.entry("glVertexAttrib3dv", new Counters()),
            java.util.Map.entry("glVertexAttrib3f", new Counters()),
            java.util.Map.entry("glVertexAttrib3fv", new Counters()),
            java.util.Map.entry("glVertexAttrib3s", new Counters()),
            java.util.Map.entry("glVertexAttrib3sv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nbv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Niv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nsv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nub", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nubv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nuiv", new Counters()),
            java.util.Map.entry("glVertexAttrib4Nusv", new Counters()),
            java.util.Map.entry("glVertexAttrib4bv", new Counters()),
            java.util.Map.entry("glVertexAttrib4d", new Counters()),
            java.util.Map.entry("glVertexAttrib4dv", new Counters()),
            java.util.Map.entry("glVertexAttrib4f", new Counters()),
            java.util.Map.entry("glVertexAttrib4fv", new Counters()),
            java.util.Map.entry("glVertexAttrib4iv", new Counters()),
            java.util.Map.entry("glVertexAttrib4s", new Counters()),
            java.util.Map.entry("glVertexAttrib4sv", new Counters()),
            java.util.Map.entry("glVertexAttrib4ubv", new Counters()),
            java.util.Map.entry("glVertexAttrib4uiv", new Counters()),
            java.util.Map.entry("glVertexAttrib4usv", new Counters()),
            java.util.Map.entry("glVertexAttribDivisor", new Counters()),
            java.util.Map.entry("glVertexAttribI1i", new Counters()),
            java.util.Map.entry("glVertexAttribI1iv", new Counters()),
            java.util.Map.entry("glVertexAttribI1ui", new Counters()),
            java.util.Map.entry("glVertexAttribI1uiv", new Counters()),
            java.util.Map.entry("glVertexAttribI2i", new Counters()),
            java.util.Map.entry("glVertexAttribI2iv", new Counters()),
            java.util.Map.entry("glVertexAttribI2ui", new Counters()),
            java.util.Map.entry("glVertexAttribI2uiv", new Counters()),
            java.util.Map.entry("glVertexAttribI3i", new Counters()),
            java.util.Map.entry("glVertexAttribI3iv", new Counters()),
            java.util.Map.entry("glVertexAttribI3ui", new Counters()),
            java.util.Map.entry("glVertexAttribI3uiv", new Counters()),
            java.util.Map.entry("glVertexAttribI4bv", new Counters()),
            java.util.Map.entry("glVertexAttribI4i", new Counters()),
            java.util.Map.entry("glVertexAttribI4iv", new Counters()),
            java.util.Map.entry("glVertexAttribI4sv", new Counters()),
            java.util.Map.entry("glVertexAttribI4ubv", new Counters()),
            java.util.Map.entry("glVertexAttribI4ui", new Counters()),
            java.util.Map.entry("glVertexAttribI4uiv", new Counters()),
            java.util.Map.entry("glVertexAttribI4usv", new Counters()),
            java.util.Map.entry("glVertexAttribIPointer", new Counters()),
            java.util.Map.entry("glVertexAttribP1ui", new Counters()),
            java.util.Map.entry("glVertexAttribP1uiv", new Counters()),
            java.util.Map.entry("glVertexAttribP2ui", new Counters()),
            java.util.Map.entry("glVertexAttribP2uiv", new Counters()),
            java.util.Map.entry("glVertexAttribP3ui", new Counters()),
            java.util.Map.entry("glVertexAttribP3uiv", new Counters()),
            java.util.Map.entry("glVertexAttribP4ui", new Counters()),
            java.util.Map.entry("glVertexAttribP4uiv", new Counters()),
            java.util.Map.entry("glVertexAttribPointer", new Counters()),
            java.util.Map.entry("glVertexBindingDivisor", new Counters()),
            java.util.Map.entry("glViewport", new Counters()),
            java.util.Map.entry("glWaitSync", new Counters()),
            java.util.Map.entry("nglBindAttribLocation", new Counters()),
            java.util.Map.entry("nglBindFragDataLocation", new Counters()),
            java.util.Map.entry("nglBindFragDataLocationIndexed", new Counters()),
            java.util.Map.entry("nglBufferData", new Counters()),
            java.util.Map.entry("nglBufferSubData", new Counters()),
            java.util.Map.entry("nglClearBufferfv", new Counters()),
            java.util.Map.entry("nglClearBufferiv", new Counters()),
            java.util.Map.entry("nglClearBufferuiv", new Counters()),
            java.util.Map.entry("nglClientWaitSync", new Counters()),
            java.util.Map.entry("nglCompressedTexImage1D", new Counters()),
            java.util.Map.entry("nglCompressedTexImage2D", new Counters()),
            java.util.Map.entry("nglCompressedTexImage3D", new Counters()),
            java.util.Map.entry("nglCompressedTexSubImage1D", new Counters()),
            java.util.Map.entry("nglCompressedTexSubImage2D", new Counters()),
            java.util.Map.entry("nglCompressedTexSubImage3D", new Counters()),
            java.util.Map.entry("nglDeleteBuffers", new Counters()),
            java.util.Map.entry("nglDeleteFramebuffers", new Counters()),
            java.util.Map.entry("nglDeleteQueries", new Counters()),
            java.util.Map.entry("nglDeleteRenderbuffers", new Counters()),
            java.util.Map.entry("nglDeleteSamplers", new Counters()),
            java.util.Map.entry("nglDeleteSync", new Counters()),
            java.util.Map.entry("nglDeleteTextures", new Counters()),
            java.util.Map.entry("nglDeleteVertexArrays", new Counters()),
            java.util.Map.entry("nglDrawBuffers", new Counters()),
            java.util.Map.entry("nglDrawElements", new Counters()),
            java.util.Map.entry("nglDrawElementsBaseVertex", new Counters()),
            java.util.Map.entry("nglDrawElementsInstanced", new Counters()),
            java.util.Map.entry("nglDrawElementsInstancedBaseVertex", new Counters()),
            java.util.Map.entry("nglDrawRangeElements", new Counters()),
            java.util.Map.entry("nglDrawRangeElementsBaseVertex", new Counters()),
            java.util.Map.entry("nglGenBuffers", new Counters()),
            java.util.Map.entry("nglGenFramebuffers", new Counters()),
            java.util.Map.entry("nglGenQueries", new Counters()),
            java.util.Map.entry("nglGenRenderbuffers", new Counters()),
            java.util.Map.entry("nglGenSamplers", new Counters()),
            java.util.Map.entry("nglGenTextures", new Counters()),
            java.util.Map.entry("nglGenVertexArrays", new Counters()),
            java.util.Map.entry("nglGetActiveAttrib", new Counters()),
            java.util.Map.entry("nglGetActiveUniform", new Counters()),
            java.util.Map.entry("nglGetActiveUniformBlockName", new Counters()),
            java.util.Map.entry("nglGetActiveUniformBlockiv", new Counters()),
            java.util.Map.entry("nglGetActiveUniformName", new Counters()),
            java.util.Map.entry("nglGetActiveUniformsiv", new Counters()),
            java.util.Map.entry("nglGetAttachedShaders", new Counters()),
            java.util.Map.entry("nglGetAttribLocation", new Counters()),
            java.util.Map.entry("nglGetBooleani_v", new Counters()),
            java.util.Map.entry("nglGetBooleanv", new Counters()),
            java.util.Map.entry("nglGetBufferParameteri64v", new Counters()),
            java.util.Map.entry("nglGetBufferParameteriv", new Counters()),
            java.util.Map.entry("nglGetBufferPointerv", new Counters()),
            java.util.Map.entry("nglGetBufferSubData", new Counters()),
            java.util.Map.entry("nglGetCompressedTexImage", new Counters()),
            java.util.Map.entry("nglGetDoublev", new Counters()),
            java.util.Map.entry("nglGetFloatv", new Counters()),
            java.util.Map.entry("nglGetFragDataIndex", new Counters()),
            java.util.Map.entry("nglGetFragDataLocation", new Counters()),
            java.util.Map.entry("nglGetFramebufferAttachmentParameteriv", new Counters()),
            java.util.Map.entry("nglGetInteger64i_v", new Counters()),
            java.util.Map.entry("nglGetInteger64v", new Counters()),
            java.util.Map.entry("nglGetIntegeri_v", new Counters()),
            java.util.Map.entry("nglGetIntegerv", new Counters()),
            java.util.Map.entry("nglGetMultisamplefv", new Counters()),
            java.util.Map.entry("nglGetPointerv", new Counters()),
            java.util.Map.entry("nglGetProgramInfoLog", new Counters()),
            java.util.Map.entry("nglGetProgramiv", new Counters()),
            java.util.Map.entry("nglGetQueryObjecti64v", new Counters()),
            java.util.Map.entry("nglGetQueryObjectiv", new Counters()),
            java.util.Map.entry("nglGetQueryObjectui64v", new Counters()),
            java.util.Map.entry("nglGetQueryObjectuiv", new Counters()),
            java.util.Map.entry("nglGetQueryiv", new Counters()),
            java.util.Map.entry("nglGetRenderbufferParameteriv", new Counters()),
            java.util.Map.entry("nglGetSamplerParameterIiv", new Counters()),
            java.util.Map.entry("nglGetSamplerParameterIuiv", new Counters()),
            java.util.Map.entry("nglGetSamplerParameterfv", new Counters()),
            java.util.Map.entry("nglGetSamplerParameteriv", new Counters()),
            java.util.Map.entry("nglGetShaderInfoLog", new Counters()),
            java.util.Map.entry("nglGetShaderSource", new Counters()),
            java.util.Map.entry("nglGetShaderiv", new Counters()),
            java.util.Map.entry("nglGetString", new Counters()),
            java.util.Map.entry("nglGetStringi", new Counters()),
            java.util.Map.entry("nglGetSynciv", new Counters()),
            java.util.Map.entry("nglGetTexImage", new Counters()),
            java.util.Map.entry("nglGetTexLevelParameterfv", new Counters()),
            java.util.Map.entry("nglGetTexLevelParameteriv", new Counters()),
            java.util.Map.entry("nglGetTexParameterIiv", new Counters()),
            java.util.Map.entry("nglGetTexParameterIuiv", new Counters()),
            java.util.Map.entry("nglGetTexParameterfv", new Counters()),
            java.util.Map.entry("nglGetTexParameteriv", new Counters()),
            java.util.Map.entry("nglGetUniformBlockIndex", new Counters()),
            java.util.Map.entry("nglGetUniformIndices", new Counters()),
            java.util.Map.entry("nglGetUniformLocation", new Counters()),
            java.util.Map.entry("nglGetUniformfv", new Counters()),
            java.util.Map.entry("nglGetUniformiv", new Counters()),
            java.util.Map.entry("nglGetUniformuiv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribIiv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribIuiv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribPointerv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribdv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribfv", new Counters()),
            java.util.Map.entry("nglGetVertexAttribiv", new Counters()),
            java.util.Map.entry("nglIsSync", new Counters()),
            java.util.Map.entry("nglMapBuffer", new Counters()),
            java.util.Map.entry("nglMapBufferRange", new Counters()),
            java.util.Map.entry("nglMultiDrawArrays", new Counters()),
            java.util.Map.entry("nglMultiDrawElements", new Counters()),
            java.util.Map.entry("nglMultiDrawElementsBaseVertex", new Counters()),
            java.util.Map.entry("nglPointParameterfv", new Counters()),
            java.util.Map.entry("nglPointParameteriv", new Counters()),
            java.util.Map.entry("nglReadPixels", new Counters()),
            java.util.Map.entry("nglSamplerParameterIiv", new Counters()),
            java.util.Map.entry("nglSamplerParameterIuiv", new Counters()),
            java.util.Map.entry("nglSamplerParameterfv", new Counters()),
            java.util.Map.entry("nglSamplerParameteriv", new Counters()),
            java.util.Map.entry("nglTexImage1D", new Counters()),
            java.util.Map.entry("nglTexImage2D", new Counters()),
            java.util.Map.entry("nglTexImage3D", new Counters()),
            java.util.Map.entry("nglTexParameterIiv", new Counters()),
            java.util.Map.entry("nglTexParameterIuiv", new Counters()),
            java.util.Map.entry("nglTexParameterfv", new Counters()),
            java.util.Map.entry("nglTexParameteriv", new Counters()),
            java.util.Map.entry("nglTexSubImage1D", new Counters()),
            java.util.Map.entry("nglTexSubImage2D", new Counters()),
            java.util.Map.entry("nglTexSubImage3D", new Counters()),
            java.util.Map.entry("nglUniform1fv", new Counters()),
            java.util.Map.entry("nglUniform1iv", new Counters()),
            java.util.Map.entry("nglUniform1uiv", new Counters()),
            java.util.Map.entry("nglUniform2fv", new Counters()),
            java.util.Map.entry("nglUniform2iv", new Counters()),
            java.util.Map.entry("nglUniform2uiv", new Counters()),
            java.util.Map.entry("nglUniform3fv", new Counters()),
            java.util.Map.entry("nglUniform3iv", new Counters()),
            java.util.Map.entry("nglUniform3uiv", new Counters()),
            java.util.Map.entry("nglUniform4fv", new Counters()),
            java.util.Map.entry("nglUniform4iv", new Counters()),
            java.util.Map.entry("nglUniform4uiv", new Counters()),
            java.util.Map.entry("nglUniformMatrix2fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix2x3fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix2x4fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix3fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix3x2fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix3x4fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix4fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix4x2fv", new Counters()),
            java.util.Map.entry("nglUniformMatrix4x3fv", new Counters()),
            java.util.Map.entry("nglVertexAttrib1dv", new Counters()),
            java.util.Map.entry("nglVertexAttrib1fv", new Counters()),
            java.util.Map.entry("nglVertexAttrib1sv", new Counters()),
            java.util.Map.entry("nglVertexAttrib2dv", new Counters()),
            java.util.Map.entry("nglVertexAttrib2fv", new Counters()),
            java.util.Map.entry("nglVertexAttrib2sv", new Counters()),
            java.util.Map.entry("nglVertexAttrib3dv", new Counters()),
            java.util.Map.entry("nglVertexAttrib3fv", new Counters()),
            java.util.Map.entry("nglVertexAttrib3sv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Nbv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Niv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Nsv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Nubv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Nuiv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4Nusv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4bv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4dv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4fv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4iv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4sv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4ubv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4uiv", new Counters()),
            java.util.Map.entry("nglVertexAttrib4usv", new Counters()),
            java.util.Map.entry("nglVertexAttribI1iv", new Counters()),
            java.util.Map.entry("nglVertexAttribI1uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribI2iv", new Counters()),
            java.util.Map.entry("nglVertexAttribI2uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribI3iv", new Counters()),
            java.util.Map.entry("nglVertexAttribI3uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4bv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4iv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4sv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4ubv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribI4usv", new Counters()),
            java.util.Map.entry("nglVertexAttribIPointer", new Counters()),
            java.util.Map.entry("nglVertexAttribP1uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribP2uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribP3uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribP4uiv", new Counters()),
            java.util.Map.entry("nglVertexAttribPointer", new Counters()),
            java.util.Map.entry("nglWaitSync", new Counters())
            // END generated core counters
    );
    private static final Set<String> REPORTED_REASONS = ConcurrentHashMap.newKeySet();

    private GlCallsiteDispatch() {
    }

    public static void glBindFramebuffer(int target, int framebuffer) {
        BIND.entered.incrementAndGet();
        if (canDispatch("glBindFramebuffer", BIND)) {
            try {
                GlCompatFunctions.bindFramebuffer(target, framebuffer);
                BIND.delegatedReturned.incrementAndGet();
            } catch (RuntimeException e) {
                recordFault("glBindFramebuffer", BIND, e);
            }
        }
    }

    public static int glCheckFramebufferStatus(int target) {
        STATUS.entered.incrementAndGet();
        if (canDispatch("glCheckFramebufferStatus", STATUS)) {
            try {
                int result = GlCompatFunctions.checkFramebufferStatus(target);
                STATUS.delegatedReturned.incrementAndGet();
                return result;
            } catch (RuntimeException e) {
                recordFault("glCheckFramebufferStatus", STATUS, e);
            }
        }
        return 0;
    }

    public static void glScissor(int x, int y, int width, int height) {
        SCISSOR.entered.incrementAndGet();
        if (canDispatch("glScissor", SCISSOR)) {
            try {
                GlCompatFunctions.scissor(x, y, width, height);
                SCISSOR.delegatedReturned.incrementAndGet();
            } catch (RuntimeException e) {
                recordFault("glScissor", SCISSOR, e);
            }
        }
    }

    public static void glEnable(int cap) {
        runService("glEnable", () -> GlCompatFunctions.enable(cap));
    }

    public static void glDisable(int cap) {
        runService("glDisable", () -> GlCompatFunctions.disable(cap));
    }

    public static void glLogicOp(int operation) {
        runService("glLogicOp", () -> VRenderSystem.logicOp(operation));
    }

    public static int glCreateShader(int type) {
        return callService("glCreateShader", () -> GlProgramRuntime.glCreateShader(type));
    }

    public static void nglShaderSource(int shader, int count, long strings, long lengths) {
        runService("nglShaderSource", () -> GlCoreFunctions.nglShaderSource(shader, count, strings, lengths));
    }

    public static void glCompileShader(int shader) {
        runService("glCompileShader", () -> GlProgramRuntime.glCompileShader(shader));
    }

    public static int glGetShaderi(int shader, int pname) {
        return callService("glGetShaderi", () -> GlCoreFunctions.glGetShaderi(shader, pname));
    }

    public static String glGetShaderInfoLog(int shader, int maxLength) {
        return callService("glGetShaderInfoLog", () -> GlCoreFunctions.glGetShaderInfoLog(shader, maxLength));
    }

    public static void glDeleteShader(int shader) {
        runService("glDeleteShader", () -> GlProgramRuntime.glDeleteShader(shader));
    }

    public static void glAttachShader(int program, int shader) {
        runService("glAttachShader", () -> GlProgramRuntime.glAttachShader(program, shader));
    }

    public static int glCreateProgram() {
        return callService("glCreateProgram", () -> GlProgramRuntime.glCreateProgram());
    }

    public static void glLinkProgram(int program) {
        runService("glLinkProgram", () -> GlProgramRuntime.glLinkProgram(program));
    }

    public static int glGetProgrami(int program, int pname) {
        return callService("glGetProgrami", () -> GlCoreFunctions.glGetProgrami(program, pname));
    }

    public static String glGetProgramInfoLog(int program, int maxLength) {
        return callService("glGetProgramInfoLog", () -> GlCoreFunctions.glGetProgramInfoLog(program, maxLength));
    }

    public static void glUseProgram(int program) {
        runService("glUseProgram", () -> GlProgramRuntime.glUseProgram(program));
    }

    public static void glDeleteProgram(int program) {
        runService("glDeleteProgram", () -> GlProgramRuntime.glDeleteProgram(program));
    }

    public static int glGetUniformLocation(int program, CharSequence name) {
        return callService("glGetUniformLocation", () -> GlCoreFunctions.glGetUniformLocation(program, name));
    }

    public static void glUniform1f(int location, float v0) {
        runService("glUniform1f", () -> GlCoreFunctions.glUniform1f(location, v0));
    }

    public static void glUniform2f(int location, float v0, float v1) {
        runService("glUniform2f", () -> GlCoreFunctions.glUniform2f(location, v0, v1));
    }

    public static void glUniform3f(int location, float v0, float v1, float v2) {
        runService("glUniform3f", () -> GlCoreFunctions.glUniform3f(location, v0, v1, v2));
    }

    public static void glUniform4f(int location, float v0, float v1, float v2, float v3) {
        runService("glUniform4f", () -> GlCoreFunctions.glUniform4f(location, v0, v1, v2, v3));
    }

    public static void glUniform1i(int location, int v0) {
        runService("glUniform1i", () -> GlCoreFunctions.glUniform1i(location, v0));
    }

    public static void glUniform2i(int location, int v0, int v1) {
        runService("glUniform2i", () -> GlCoreFunctions.glUniform2i(location, v0, v1));
    }

    public static void glUniform3i(int location, int v0, int v1, int v2) {
        runService("glUniform3i", () -> GlCoreFunctions.glUniform3i(location, v0, v1, v2));
    }

    public static void glUniform4i(int location, int v0, int v1, int v2, int v3) {
        runService("glUniform4i", () -> GlCoreFunctions.glUniform4i(location, v0, v1, v2, v3));
    }

    public static void glUniformMatrix2fv(int location, boolean transpose, java.nio.FloatBuffer values) {
        runService("glUniformMatrix2fv", () -> GlCoreFunctions.glUniformMatrix2fv(location, transpose, values));
    }

    public static void glUniformMatrix4fv(int location, boolean transpose, java.nio.FloatBuffer values) {
        runService("glUniformMatrix4fv", () -> GlCoreFunctions.glUniformMatrix4fv(location, transpose, values));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glReadPixels", () -> GlDepthReadback.readPixels(x, y, width, height, format, type, pixels));
    }

    public static void glGetIntegerv(int pname, java.nio.IntBuffer values) {
        runService("glGetIntegerv", () -> GlCoreFunctions.glGetIntegerv(pname, values));
    }

    /** Return the installed semantic table, including addresses for unrewritten consumers. */
    public static org.lwjgl.opengl.GLCapabilities getCapabilities() {
        Counters counters = SERVICE_COUNTERS.get("getCapabilities");
        counters.entered.incrementAndGet();
        try {
            var installed = GlCompatRuntime.capabilities();
            counters.delegatedReturned.incrementAndGet();
            if (installed != null) return installed;
            reportEarlyProbe("getCapabilities");
            return EmptyCapabilities.INSTANCE;
        } catch (RuntimeException | LinkageError failure) {
            recordFault("getCapabilities", counters, failure);
            throw failure;
        }
    }

    /** Allocated without running the constructor, which needs a live context: all fields keep their zero value. */
    private static final class EmptyCapabilities {
        static final org.lwjgl.opengl.GLCapabilities INSTANCE = allocate();

        private static org.lwjgl.opengl.GLCapabilities allocate() {
            try {
                java.lang.reflect.Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
                field.setAccessible(true);
                sun.misc.Unsafe unsafe = (sun.misc.Unsafe) field.get(null);
                return (org.lwjgl.opengl.GLCapabilities) unsafe.allocateInstance(org.lwjgl.opengl.GLCapabilities.class);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot create the empty GL capabilities object", failure);
            }
        }
    }

    /**
     * Target of rewritten {@code GLCapabilities} boolean field reads in redirected classes. The answer describes the
     * compatibility layer, never the native driver, whichever capabilities object the mod read the field from.
     * Pure and thread-safe: it reads no render state.
     */
    public static boolean capability(String name) {
        if (!GlCompatCapabilities.frozen()) reportEarlyProbe(name);
        return GlCompatCapabilities.isSupported(name);
    }

    private static void reportEarlyProbe(String name) {
        if (!REPORTED_REASONS.add("early-capabilities")) return;
        StackWalker.getInstance().walk(frames -> frames
                .filter(frame -> !frame.getClassName().equals(GlCallsiteDispatch.class.getName()))
                .findFirst()).ifPresent(frame -> LOGGER.warn(
                        "VULKANMOD_GL_REDIRECT stage=before-provider firstProbe={} class={} method={} descriptor={}",
                        name, frame.getClassName(), frame.getMethodName(), frame.getDescriptor()));
    }

    // BEGIN generated core functions (GlCoreFunctions)
    public static void nglUniform1fv(int p0, int p1, long p2) {
        runService("nglUniform1fv", () -> GlCoreFunctions.nglUniform1fv(p0, p1, p2));
    }

    public static void glUniform1fv(int p0, java.nio.FloatBuffer p1) {
        runService("glUniform1fv", () -> GlCoreFunctions.glUniform1fv(p0, p1));
    }

    public static void nglUniform2fv(int p0, int p1, long p2) {
        runService("nglUniform2fv", () -> GlCoreFunctions.nglUniform2fv(p0, p1, p2));
    }

    public static void glUniform2fv(int p0, java.nio.FloatBuffer p1) {
        runService("glUniform2fv", () -> GlCoreFunctions.glUniform2fv(p0, p1));
    }

    public static void nglUniform3fv(int p0, int p1, long p2) {
        runService("nglUniform3fv", () -> GlCoreFunctions.nglUniform3fv(p0, p1, p2));
    }

    public static void glUniform3fv(int p0, java.nio.FloatBuffer p1) {
        runService("glUniform3fv", () -> GlCoreFunctions.glUniform3fv(p0, p1));
    }

    public static void nglUniform4fv(int p0, int p1, long p2) {
        runService("nglUniform4fv", () -> GlCoreFunctions.nglUniform4fv(p0, p1, p2));
    }

    public static void glUniform4fv(int p0, java.nio.FloatBuffer p1) {
        runService("glUniform4fv", () -> GlCoreFunctions.glUniform4fv(p0, p1));
    }

    public static void nglUniform1iv(int p0, int p1, long p2) {
        runService("nglUniform1iv", () -> GlCoreFunctions.nglUniform1iv(p0, p1, p2));
    }

    public static void glUniform1iv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform1iv", () -> GlCoreFunctions.glUniform1iv(p0, p1));
    }

    public static void nglUniform2iv(int p0, int p1, long p2) {
        runService("nglUniform2iv", () -> GlCoreFunctions.nglUniform2iv(p0, p1, p2));
    }

    public static void glUniform2iv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform2iv", () -> GlCoreFunctions.glUniform2iv(p0, p1));
    }

    public static void nglUniform3iv(int p0, int p1, long p2) {
        runService("nglUniform3iv", () -> GlCoreFunctions.nglUniform3iv(p0, p1, p2));
    }

    public static void glUniform3iv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform3iv", () -> GlCoreFunctions.glUniform3iv(p0, p1));
    }

    public static void nglUniform4iv(int p0, int p1, long p2) {
        runService("nglUniform4iv", () -> GlCoreFunctions.nglUniform4iv(p0, p1, p2));
    }

    public static void glUniform4iv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform4iv", () -> GlCoreFunctions.glUniform4iv(p0, p1));
    }

    public static void nglUniformMatrix2fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix2fv", () -> GlCoreFunctions.nglUniformMatrix2fv(p0, p1, p2, p3));
    }

    public static void nglUniformMatrix3fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix3fv", () -> GlCoreFunctions.nglUniformMatrix3fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix3fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix3fv", () -> GlCoreFunctions.glUniformMatrix3fv(p0, p1, p2));
    }

    public static void nglUniformMatrix4fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix4fv", () -> GlCoreFunctions.nglUniformMatrix4fv(p0, p1, p2, p3));
    }

    public static void nglGetUniformfv(int p0, int p1, long p2) {
        runService("nglGetUniformfv", () -> GlCoreFunctions.nglGetUniformfv(p0, p1, p2));
    }

    public static void glGetUniformfv(int p0, int p1, java.nio.FloatBuffer p2) {
        runService("glGetUniformfv", () -> GlCoreFunctions.glGetUniformfv(p0, p1, p2));
    }

    public static float glGetUniformf(int p0, int p1) {
        return callService("glGetUniformf", () -> GlCoreFunctions.glGetUniformf(p0, p1));
    }

    public static void nglGetUniformiv(int p0, int p1, long p2) {
        runService("nglGetUniformiv", () -> GlCoreFunctions.nglGetUniformiv(p0, p1, p2));
    }

    public static void glGetUniformiv(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetUniformiv", () -> GlCoreFunctions.glGetUniformiv(p0, p1, p2));
    }

    public static int glGetUniformi(int p0, int p1) {
        return callService("glGetUniformi", () -> GlCoreFunctions.glGetUniformi(p0, p1));
    }

    public static void glUniform1fv(int p0, float[] p1) {
        runService("glUniform1fv", () -> GlCoreFunctions.glUniform1fv(p0, p1));
    }

    public static void glUniform2fv(int p0, float[] p1) {
        runService("glUniform2fv", () -> GlCoreFunctions.glUniform2fv(p0, p1));
    }

    public static void glUniform3fv(int p0, float[] p1) {
        runService("glUniform3fv", () -> GlCoreFunctions.glUniform3fv(p0, p1));
    }

    public static void glUniform4fv(int p0, float[] p1) {
        runService("glUniform4fv", () -> GlCoreFunctions.glUniform4fv(p0, p1));
    }

    public static void glUniform1iv(int p0, int[] p1) {
        runService("glUniform1iv", () -> GlCoreFunctions.glUniform1iv(p0, p1));
    }

    public static void glUniform2iv(int p0, int[] p1) {
        runService("glUniform2iv", () -> GlCoreFunctions.glUniform2iv(p0, p1));
    }

    public static void glUniform3iv(int p0, int[] p1) {
        runService("glUniform3iv", () -> GlCoreFunctions.glUniform3iv(p0, p1));
    }

    public static void glUniform4iv(int p0, int[] p1) {
        runService("glUniform4iv", () -> GlCoreFunctions.glUniform4iv(p0, p1));
    }

    public static void glUniformMatrix2fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix2fv", () -> GlCoreFunctions.glUniformMatrix2fv(p0, p1, p2));
    }

    public static void glUniformMatrix3fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix3fv", () -> GlCoreFunctions.glUniformMatrix3fv(p0, p1, p2));
    }

    public static void glUniformMatrix4fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix4fv", () -> GlCoreFunctions.glUniformMatrix4fv(p0, p1, p2));
    }

    public static void glGetUniformfv(int p0, int p1, float[] p2) {
        runService("glGetUniformfv", () -> GlCoreFunctions.glGetUniformfv(p0, p1, p2));
    }

    public static void glGetUniformiv(int p0, int p1, int[] p2) {
        runService("glGetUniformiv", () -> GlCoreFunctions.glGetUniformiv(p0, p1, p2));
    }

    public static void nglUniformMatrix2x3fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix2x3fv", () -> GlCoreFunctions.nglUniformMatrix2x3fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix2x3fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix2x3fv", () -> GlCoreFunctions.glUniformMatrix2x3fv(p0, p1, p2));
    }

    public static void nglUniformMatrix3x2fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix3x2fv", () -> GlCoreFunctions.nglUniformMatrix3x2fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix3x2fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix3x2fv", () -> GlCoreFunctions.glUniformMatrix3x2fv(p0, p1, p2));
    }

    public static void nglUniformMatrix2x4fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix2x4fv", () -> GlCoreFunctions.nglUniformMatrix2x4fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix2x4fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix2x4fv", () -> GlCoreFunctions.glUniformMatrix2x4fv(p0, p1, p2));
    }

    public static void nglUniformMatrix4x2fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix4x2fv", () -> GlCoreFunctions.nglUniformMatrix4x2fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix4x2fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix4x2fv", () -> GlCoreFunctions.glUniformMatrix4x2fv(p0, p1, p2));
    }

    public static void nglUniformMatrix3x4fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix3x4fv", () -> GlCoreFunctions.nglUniformMatrix3x4fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix3x4fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix3x4fv", () -> GlCoreFunctions.glUniformMatrix3x4fv(p0, p1, p2));
    }

    public static void nglUniformMatrix4x3fv(int p0, int p1, boolean p2, long p3) {
        runService("nglUniformMatrix4x3fv", () -> GlCoreFunctions.nglUniformMatrix4x3fv(p0, p1, p2, p3));
    }

    public static void glUniformMatrix4x3fv(int p0, boolean p1, java.nio.FloatBuffer p2) {
        runService("glUniformMatrix4x3fv", () -> GlCoreFunctions.glUniformMatrix4x3fv(p0, p1, p2));
    }

    public static void glUniformMatrix2x3fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix2x3fv", () -> GlCoreFunctions.glUniformMatrix2x3fv(p0, p1, p2));
    }

    public static void glUniformMatrix3x2fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix3x2fv", () -> GlCoreFunctions.glUniformMatrix3x2fv(p0, p1, p2));
    }

    public static void glUniformMatrix2x4fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix2x4fv", () -> GlCoreFunctions.glUniformMatrix2x4fv(p0, p1, p2));
    }

    public static void glUniformMatrix4x2fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix4x2fv", () -> GlCoreFunctions.glUniformMatrix4x2fv(p0, p1, p2));
    }

    public static void glUniformMatrix3x4fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix3x4fv", () -> GlCoreFunctions.glUniformMatrix3x4fv(p0, p1, p2));
    }

    public static void glUniformMatrix4x3fv(int p0, boolean p1, float[] p2) {
        runService("glUniformMatrix4x3fv", () -> GlCoreFunctions.glUniformMatrix4x3fv(p0, p1, p2));
    }

    public static void glUniform1ui(int p0, int p1) {
        runService("glUniform1ui", () -> GlCoreFunctions.glUniform1ui(p0, p1));
    }

    public static void glUniform2ui(int p0, int p1, int p2) {
        runService("glUniform2ui", () -> GlCoreFunctions.glUniform2ui(p0, p1, p2));
    }

    public static void glUniform3ui(int p0, int p1, int p2, int p3) {
        runService("glUniform3ui", () -> GlCoreFunctions.glUniform3ui(p0, p1, p2, p3));
    }

    public static void glUniform4ui(int p0, int p1, int p2, int p3, int p4) {
        runService("glUniform4ui", () -> GlCoreFunctions.glUniform4ui(p0, p1, p2, p3, p4));
    }

    public static void nglUniform1uiv(int p0, int p1, long p2) {
        runService("nglUniform1uiv", () -> GlCoreFunctions.nglUniform1uiv(p0, p1, p2));
    }

    public static void glUniform1uiv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform1uiv", () -> GlCoreFunctions.glUniform1uiv(p0, p1));
    }

    public static void nglUniform2uiv(int p0, int p1, long p2) {
        runService("nglUniform2uiv", () -> GlCoreFunctions.nglUniform2uiv(p0, p1, p2));
    }

    public static void glUniform2uiv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform2uiv", () -> GlCoreFunctions.glUniform2uiv(p0, p1));
    }

    public static void nglUniform3uiv(int p0, int p1, long p2) {
        runService("nglUniform3uiv", () -> GlCoreFunctions.nglUniform3uiv(p0, p1, p2));
    }

    public static void glUniform3uiv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform3uiv", () -> GlCoreFunctions.glUniform3uiv(p0, p1));
    }

    public static void nglUniform4uiv(int p0, int p1, long p2) {
        runService("nglUniform4uiv", () -> GlCoreFunctions.nglUniform4uiv(p0, p1, p2));
    }

    public static void glUniform4uiv(int p0, java.nio.IntBuffer p1) {
        runService("glUniform4uiv", () -> GlCoreFunctions.glUniform4uiv(p0, p1));
    }

    public static void nglGetUniformuiv(int p0, int p1, long p2) {
        runService("nglGetUniformuiv", () -> GlCoreFunctions.nglGetUniformuiv(p0, p1, p2));
    }

    public static void glGetUniformuiv(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetUniformuiv", () -> GlCoreFunctions.glGetUniformuiv(p0, p1, p2));
    }

    public static int glGetUniformui(int p0, int p1) {
        return callService("glGetUniformui", () -> GlCoreFunctions.glGetUniformui(p0, p1));
    }

    public static void glUniform1uiv(int p0, int[] p1) {
        runService("glUniform1uiv", () -> GlCoreFunctions.glUniform1uiv(p0, p1));
    }

    public static void glUniform2uiv(int p0, int[] p1) {
        runService("glUniform2uiv", () -> GlCoreFunctions.glUniform2uiv(p0, p1));
    }

    public static void glUniform3uiv(int p0, int[] p1) {
        runService("glUniform3uiv", () -> GlCoreFunctions.glUniform3uiv(p0, p1));
    }

    public static void glUniform4uiv(int p0, int[] p1) {
        runService("glUniform4uiv", () -> GlCoreFunctions.glUniform4uiv(p0, p1));
    }

    public static void glGetUniformuiv(int p0, int p1, int[] p2) {
        runService("glGetUniformuiv", () -> GlCoreFunctions.glGetUniformuiv(p0, p1, p2));
    }

    public static void glShaderSource(int p0, org.lwjgl.PointerBuffer p1, java.nio.IntBuffer p2) {
        runService("glShaderSource", () -> GlCoreFunctions.glShaderSource(p0, p1, p2));
    }

    public static void glShaderSource(int p0, CharSequence[] p1) {
        runService("glShaderSource", () -> GlCoreFunctions.glShaderSource(p0, p1));
    }

    public static void glShaderSource(int p0, CharSequence p1) {
        runService("glShaderSource", () -> GlCoreFunctions.glShaderSource(p0, p1));
    }

    public static void glValidateProgram(int p0) {
        runService("glValidateProgram", () -> GlCoreFunctions.glValidateProgram(p0));
    }

    public static void nglGetShaderInfoLog(int p0, int p1, long p2, long p3) {
        runService("nglGetShaderInfoLog", () -> GlCoreFunctions.nglGetShaderInfoLog(p0, p1, p2, p3));
    }

    public static void glGetShaderInfoLog(int p0, java.nio.IntBuffer p1, java.nio.ByteBuffer p2) {
        runService("glGetShaderInfoLog", () -> GlCoreFunctions.glGetShaderInfoLog(p0, p1, p2));
    }

    public static String glGetShaderInfoLog(int p0) {
        return callService("glGetShaderInfoLog", () -> GlCoreFunctions.glGetShaderInfoLog(p0));
    }

    public static void nglGetProgramInfoLog(int p0, int p1, long p2, long p3) {
        runService("nglGetProgramInfoLog", () -> GlCoreFunctions.nglGetProgramInfoLog(p0, p1, p2, p3));
    }

    public static void glGetProgramInfoLog(int p0, java.nio.IntBuffer p1, java.nio.ByteBuffer p2) {
        runService("glGetProgramInfoLog", () -> GlCoreFunctions.glGetProgramInfoLog(p0, p1, p2));
    }

    public static String glGetProgramInfoLog(int p0) {
        return callService("glGetProgramInfoLog", () -> GlCoreFunctions.glGetProgramInfoLog(p0));
    }

    public static int nglGetUniformLocation(int p0, long p1) {
        return callService("nglGetUniformLocation", () -> GlCoreFunctions.nglGetUniformLocation(p0, p1));
    }

    public static int glGetUniformLocation(int p0, java.nio.ByteBuffer p1) {
        return callService("glGetUniformLocation", () -> GlCoreFunctions.glGetUniformLocation(p0, p1));
    }

    public static void nglGetActiveUniform(int p0, int p1, int p2, long p3, long p4, long p5, long p6) {
        runService("nglGetActiveUniform", () -> GlCoreFunctions.nglGetActiveUniform(p0, p1, p2, p3, p4, p5, p6));
    }

    public static void glGetActiveUniform(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4, java.nio.ByteBuffer p5) {
        runService("glGetActiveUniform", () -> GlCoreFunctions.glGetActiveUniform(p0, p1, p2, p3, p4, p5));
    }

    public static String glGetActiveUniform(int p0, int p1, int p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4) {
        return callService("glGetActiveUniform", () -> GlCoreFunctions.glGetActiveUniform(p0, p1, p2, p3, p4));
    }

    public static String glGetActiveUniform(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3) {
        return callService("glGetActiveUniform", () -> GlCoreFunctions.glGetActiveUniform(p0, p1, p2, p3));
    }

    public static void nglBindAttribLocation(int p0, int p1, long p2) {
        runService("nglBindAttribLocation", () -> GlCoreFunctions.nglBindAttribLocation(p0, p1, p2));
    }

    public static void glBindAttribLocation(int p0, int p1, java.nio.ByteBuffer p2) {
        runService("glBindAttribLocation", () -> GlCoreFunctions.glBindAttribLocation(p0, p1, p2));
    }

    public static void glBindAttribLocation(int p0, int p1, CharSequence p2) {
        runService("glBindAttribLocation", () -> GlCoreFunctions.glBindAttribLocation(p0, p1, p2));
    }

    public static void nglGetActiveAttrib(int p0, int p1, int p2, long p3, long p4, long p5, long p6) {
        runService("nglGetActiveAttrib", () -> GlCoreFunctions.nglGetActiveAttrib(p0, p1, p2, p3, p4, p5, p6));
    }

    public static void glGetActiveAttrib(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4, java.nio.ByteBuffer p5) {
        runService("glGetActiveAttrib", () -> GlCoreFunctions.glGetActiveAttrib(p0, p1, p2, p3, p4, p5));
    }

    public static String glGetActiveAttrib(int p0, int p1, int p2, java.nio.IntBuffer p3, java.nio.IntBuffer p4) {
        return callService("glGetActiveAttrib", () -> GlCoreFunctions.glGetActiveAttrib(p0, p1, p2, p3, p4));
    }

    public static String glGetActiveAttrib(int p0, int p1, java.nio.IntBuffer p2, java.nio.IntBuffer p3) {
        return callService("glGetActiveAttrib", () -> GlCoreFunctions.glGetActiveAttrib(p0, p1, p2, p3));
    }

    public static int nglGetAttribLocation(int p0, long p1) {
        return callService("nglGetAttribLocation", () -> GlCoreFunctions.nglGetAttribLocation(p0, p1));
    }

    public static int glGetAttribLocation(int p0, java.nio.ByteBuffer p1) {
        return callService("glGetAttribLocation", () -> GlCoreFunctions.glGetAttribLocation(p0, p1));
    }

    public static int glGetAttribLocation(int p0, CharSequence p1) {
        return callService("glGetAttribLocation", () -> GlCoreFunctions.glGetAttribLocation(p0, p1));
    }

    public static void glShaderSource(int p0, org.lwjgl.PointerBuffer p1, int[] p2) {
        runService("glShaderSource", () -> GlCoreFunctions.glShaderSource(p0, p1, p2));
    }

    public static void glGetShaderInfoLog(int p0, int[] p1, java.nio.ByteBuffer p2) {
        runService("glGetShaderInfoLog", () -> GlCoreFunctions.glGetShaderInfoLog(p0, p1, p2));
    }

    public static void glGetProgramInfoLog(int p0, int[] p1, java.nio.ByteBuffer p2) {
        runService("glGetProgramInfoLog", () -> GlCoreFunctions.glGetProgramInfoLog(p0, p1, p2));
    }

    public static void glGetActiveUniform(int p0, int p1, int[] p2, int[] p3, int[] p4, java.nio.ByteBuffer p5) {
        runService("glGetActiveUniform", () -> GlCoreFunctions.glGetActiveUniform(p0, p1, p2, p3, p4, p5));
    }

    public static void glGetActiveAttrib(int p0, int p1, int[] p2, int[] p3, int[] p4, java.nio.ByteBuffer p5) {
        runService("glGetActiveAttrib", () -> GlCoreFunctions.glGetActiveAttrib(p0, p1, p2, p3, p4, p5));
    }

    public static int glGetUniformIndices(int program, CharSequence name) {
        return callService("glGetUniformIndices", () -> GlCoreFunctions.glGetUniformIndices(program, name));
    }

    public static void nglGetUniformIndices(int p0, int p1, long p2, long p3) {
        runService("nglGetUniformIndices", () -> GlCoreFunctions.nglGetUniformIndices(p0, p1, p2, p3));
    }

    public static void glGetUniformIndices(int p0, org.lwjgl.PointerBuffer p1, java.nio.IntBuffer p2) {
        runService("glGetUniformIndices", () -> GlCoreFunctions.glGetUniformIndices(p0, p1, p2));
    }

    public static void glGetUniformIndices(int p0, CharSequence[] p1, java.nio.IntBuffer p2) {
        runService("glGetUniformIndices", () -> GlCoreFunctions.glGetUniformIndices(p0, p1, p2));
    }

    public static void nglGetActiveUniformsiv(int p0, int p1, long p2, int p3, long p4) {
        runService("nglGetActiveUniformsiv", () -> GlCoreFunctions.nglGetActiveUniformsiv(p0, p1, p2, p3, p4));
    }

    public static void glGetActiveUniformsiv(int p0, java.nio.IntBuffer p1, int p2, java.nio.IntBuffer p3) {
        runService("glGetActiveUniformsiv", () -> GlCoreFunctions.glGetActiveUniformsiv(p0, p1, p2, p3));
    }

    public static int glGetActiveUniformsi(int p0, int p1, int p2) {
        return callService("glGetActiveUniformsi", () -> GlCoreFunctions.glGetActiveUniformsi(p0, p1, p2));
    }

    public static void nglGetActiveUniformName(int p0, int p1, int p2, long p3, long p4) {
        runService("nglGetActiveUniformName", () -> GlCoreFunctions.nglGetActiveUniformName(p0, p1, p2, p3, p4));
    }

    public static void glGetActiveUniformName(int p0, int p1, java.nio.IntBuffer p2, java.nio.ByteBuffer p3) {
        runService("glGetActiveUniformName", () -> GlCoreFunctions.glGetActiveUniformName(p0, p1, p2, p3));
    }

    public static String glGetActiveUniformName(int p0, int p1, int p2) {
        return callService("glGetActiveUniformName", () -> GlCoreFunctions.glGetActiveUniformName(p0, p1, p2));
    }

    public static String glGetActiveUniformName(int p0, int p1) {
        return callService("glGetActiveUniformName", () -> GlCoreFunctions.glGetActiveUniformName(p0, p1));
    }

    public static int nglGetUniformBlockIndex(int p0, long p1) {
        return callService("nglGetUniformBlockIndex", () -> GlCoreFunctions.nglGetUniformBlockIndex(p0, p1));
    }

    public static int glGetUniformBlockIndex(int p0, java.nio.ByteBuffer p1) {
        return callService("glGetUniformBlockIndex", () -> GlCoreFunctions.glGetUniformBlockIndex(p0, p1));
    }

    public static int glGetUniformBlockIndex(int p0, CharSequence p1) {
        return callService("glGetUniformBlockIndex", () -> GlCoreFunctions.glGetUniformBlockIndex(p0, p1));
    }

    public static void nglGetActiveUniformBlockiv(int p0, int p1, int p2, long p3) {
        runService("nglGetActiveUniformBlockiv", () -> GlCoreFunctions.nglGetActiveUniformBlockiv(p0, p1, p2, p3));
    }

    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, java.nio.IntBuffer p3) {
        runService("glGetActiveUniformBlockiv", () -> GlCoreFunctions.glGetActiveUniformBlockiv(p0, p1, p2, p3));
    }

    public static int glGetActiveUniformBlocki(int p0, int p1, int p2) {
        return callService("glGetActiveUniformBlocki", () -> GlCoreFunctions.glGetActiveUniformBlocki(p0, p1, p2));
    }

    public static void nglGetActiveUniformBlockName(int p0, int p1, int p2, long p3, long p4) {
        runService("nglGetActiveUniformBlockName", () -> GlCoreFunctions.nglGetActiveUniformBlockName(p0, p1, p2, p3, p4));
    }

    public static void glGetActiveUniformBlockName(int p0, int p1, java.nio.IntBuffer p2, java.nio.ByteBuffer p3) {
        runService("glGetActiveUniformBlockName", () -> GlCoreFunctions.glGetActiveUniformBlockName(p0, p1, p2, p3));
    }

    public static String glGetActiveUniformBlockName(int p0, int p1, int p2) {
        return callService("glGetActiveUniformBlockName", () -> GlCoreFunctions.glGetActiveUniformBlockName(p0, p1, p2));
    }

    public static String glGetActiveUniformBlockName(int p0, int p1) {
        return callService("glGetActiveUniformBlockName", () -> GlCoreFunctions.glGetActiveUniformBlockName(p0, p1));
    }

    public static void glUniformBlockBinding(int p0, int p1, int p2) {
        runService("glUniformBlockBinding", () -> GlCoreFunctions.glUniformBlockBinding(p0, p1, p2));
    }

    public static void glGetUniformIndices(int p0, org.lwjgl.PointerBuffer p1, int[] p2) {
        runService("glGetUniformIndices", () -> GlCoreFunctions.glGetUniformIndices(p0, p1, p2));
    }

    public static void glGetActiveUniformsiv(int p0, int[] p1, int p2, int[] p3) {
        runService("glGetActiveUniformsiv", () -> GlCoreFunctions.glGetActiveUniformsiv(p0, p1, p2, p3));
    }

    public static void glGetActiveUniformName(int p0, int p1, int[] p2, java.nio.ByteBuffer p3) {
        runService("glGetActiveUniformName", () -> GlCoreFunctions.glGetActiveUniformName(p0, p1, p2, p3));
    }

    public static void glGetActiveUniformBlockiv(int p0, int p1, int p2, int[] p3) {
        runService("glGetActiveUniformBlockiv", () -> GlCoreFunctions.glGetActiveUniformBlockiv(p0, p1, p2, p3));
    }

    public static void glGetActiveUniformBlockName(int p0, int p1, int[] p2, java.nio.ByteBuffer p3) {
        runService("glGetActiveUniformBlockName", () -> GlCoreFunctions.glGetActiveUniformBlockName(p0, p1, p2, p3));
    }

    public static void nglGetShaderiv(int shader, int pname, long params) {
        runService("nglGetShaderiv", () -> GlCoreFunctions.nglGetShaderiv(shader, pname, params));
    }

    public static void glGetShaderiv(int shader, int pname, java.nio.IntBuffer params) {
        runService("glGetShaderiv", () -> GlCoreFunctions.glGetShaderiv(shader, pname, params));
    }

    public static void glGetShaderiv(int shader, int pname, int[] params) {
        runService("glGetShaderiv", () -> GlCoreFunctions.glGetShaderiv(shader, pname, params));
    }

    public static void nglGetProgramiv(int program, int pname, long params) {
        runService("nglGetProgramiv", () -> GlCoreFunctions.nglGetProgramiv(program, pname, params));
    }

    public static void glGetProgramiv(int program, int pname, java.nio.IntBuffer params) {
        runService("glGetProgramiv", () -> GlCoreFunctions.glGetProgramiv(program, pname, params));
    }

    public static void glGetProgramiv(int program, int pname, int[] params) {
        runService("glGetProgramiv", () -> GlCoreFunctions.glGetProgramiv(program, pname, params));
    }

    public static void nglGetAttachedShaders(int program, int maxCount, long count, long shaders) {
        runService("nglGetAttachedShaders", () -> GlCoreFunctions.nglGetAttachedShaders(program, maxCount, count, shaders));
    }

    public static void glGetAttachedShaders(int program, java.nio.IntBuffer count, java.nio.IntBuffer shaders) {
        runService("glGetAttachedShaders", () -> GlCoreFunctions.glGetAttachedShaders(program, count, shaders));
    }

    public static void glGetAttachedShaders(int program, int[] count, int[] shaders) {
        runService("glGetAttachedShaders", () -> GlCoreFunctions.glGetAttachedShaders(program, count, shaders));
    }

    public static void nglGetShaderSource(int shader, int maxLength, long length, long source) {
        runService("nglGetShaderSource", () -> GlCoreFunctions.nglGetShaderSource(shader, maxLength, length, source));
    }

    public static void glGetShaderSource(int shader, java.nio.IntBuffer length, java.nio.ByteBuffer source) {
        runService("glGetShaderSource", () -> GlCoreFunctions.glGetShaderSource(shader, length, source));
    }

    public static void glGetShaderSource(int shader, int[] length, java.nio.ByteBuffer source) {
        runService("glGetShaderSource", () -> GlCoreFunctions.glGetShaderSource(shader, length, source));
    }

    public static String glGetShaderSource(int shader, int maxLength) {
        return callService("glGetShaderSource", () -> GlCoreFunctions.glGetShaderSource(shader, maxLength));
    }

    public static String glGetShaderSource(int shader) {
        return callService("glGetShaderSource", () -> GlCoreFunctions.glGetShaderSource(shader));
    }

    public static boolean glIsShader(int shader) {
        return callService("glIsShader", () -> GlCoreFunctions.glIsShader(shader));
    }

    public static boolean glIsProgram(int program) {
        return callService("glIsProgram", () -> GlCoreFunctions.glIsProgram(program));
    }

    public static void glDetachShader(int program, int shader) {
        runService("glDetachShader", () -> GlCoreFunctions.glDetachShader(program, shader));
    }

    public static void glViewport(int x, int y, int width, int height) {
        runService("glViewport", () -> GlCoreFunctions.glViewport(x, y, width, height));
    }

    public static void glLineWidth(float width) {
        runService("glLineWidth", () -> GlCoreFunctions.glLineWidth(width));
    }

    public static boolean glIsEnabled(int cap) {
        return callService("glIsEnabled", () -> GlCoreFunctions.glIsEnabled(cap));
    }

    public static void glClear(int mask) {
        runService("glClear", () -> GlCoreFunctions.glClear(mask));
    }

    public static int glGetError() {
        return callService("glGetError", () -> GlCoreFunctions.glGetError());
    }

    public static void glClearColor(float red, float green, float blue, float alpha) {
        runService("glClearColor", () -> GlCoreFunctions.glClearColor(red, green, blue, alpha));
    }

    public static void glClearDepth(double depth) {
        runService("glClearDepth", () -> GlCoreFunctions.glClearDepth(depth));
    }

    public static void glClearStencil(int stencil) {
        runService("glClearStencil", () -> GlCoreFunctions.glClearStencil(stencil));
    }

    public static void glDepthMask(boolean flag) {
        runService("glDepthMask", () -> GlCoreFunctions.glDepthMask(flag));
    }

    public static void glDepthFunc(int function) {
        runService("glDepthFunc", () -> GlCoreFunctions.glDepthFunc(function));
    }

    public static void glColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        runService("glColorMask", () -> GlCoreFunctions.glColorMask(red, green, blue, alpha));
    }

    public static void glCullFace(int face) {
        runService("glCullFace", () -> GlCoreFunctions.glCullFace(face));
    }

    public static void glFrontFace(int face) {
        runService("glFrontFace", () -> GlCoreFunctions.glFrontFace(face));
    }

    public static void glPolygonOffset(float factor, float units) {
        runService("glPolygonOffset", () -> GlCoreFunctions.glPolygonOffset(factor, units));
    }

    public static void glBlendFunc(int source, int destination) {
        runService("glBlendFunc", () -> GlCoreFunctions.glBlendFunc(source, destination));
    }

    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        runService("glBlendFuncSeparate", () -> GlCoreFunctions.glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha));
    }

    public static void glBlendEquation(int mode) {
        runService("glBlendEquation", () -> GlCoreFunctions.glBlendEquation(mode));
    }

    public static void glBlendEquationSeparate(int rgb, int alpha) {
        runService("glBlendEquationSeparate", () -> GlCoreFunctions.glBlendEquationSeparate(rgb, alpha));
    }

    public static void glStencilFunc(int function, int reference, int mask) {
        runService("glStencilFunc", () -> GlCoreFunctions.glStencilFunc(function, reference, mask));
    }

    public static void glStencilMask(int mask) {
        runService("glStencilMask", () -> GlCoreFunctions.glStencilMask(mask));
    }

    public static void glStencilOp(int fail, int depthFail, int pass) {
        runService("glStencilOp", () -> GlCoreFunctions.glStencilOp(fail, depthFail, pass));
    }

    public static void glHint(int target, int mode) {
        runService("glHint", () -> GlCoreFunctions.glHint(target, mode));
    }

    public static void nglGetBooleanv(int p0, long p1) {
        runService("nglGetBooleanv", () -> GlCoreFunctions.nglGetBooleanv(p0, p1));
    }

    public static void glGetBooleanv(int p0, java.nio.ByteBuffer p1) {
        runService("glGetBooleanv", () -> GlCoreFunctions.glGetBooleanv(p0, p1));
    }

    public static boolean glGetBoolean(int p0) {
        return callService("glGetBoolean", () -> GlCoreFunctions.glGetBoolean(p0));
    }

    public static void nglGetFloatv(int p0, long p1) {
        runService("nglGetFloatv", () -> GlCoreFunctions.nglGetFloatv(p0, p1));
    }

    public static void glGetFloatv(int p0, java.nio.FloatBuffer p1) {
        runService("glGetFloatv", () -> GlCoreFunctions.glGetFloatv(p0, p1));
    }

    public static float glGetFloat(int p0) {
        return callService("glGetFloat", () -> GlCoreFunctions.glGetFloat(p0));
    }

    public static void nglGetIntegerv(int p0, long p1) {
        runService("nglGetIntegerv", () -> GlCoreFunctions.nglGetIntegerv(p0, p1));
    }

    public static int glGetInteger(int p0) {
        return callService("glGetInteger", () -> GlCoreFunctions.glGetInteger(p0));
    }

    public static void nglGetDoublev(int p0, long p1) {
        runService("nglGetDoublev", () -> GlCoreFunctions.nglGetDoublev(p0, p1));
    }

    public static void glGetDoublev(int p0, java.nio.DoubleBuffer p1) {
        runService("glGetDoublev", () -> GlCoreFunctions.glGetDoublev(p0, p1));
    }

    public static double glGetDouble(int p0) {
        return callService("glGetDouble", () -> GlCoreFunctions.glGetDouble(p0));
    }

    public static void glGetFloatv(int p0, float[] p1) {
        runService("glGetFloatv", () -> GlCoreFunctions.glGetFloatv(p0, p1));
    }

    public static void glGetIntegerv(int p0, int[] p1) {
        runService("glGetIntegerv", () -> GlCoreFunctions.glGetIntegerv(p0, p1));
    }

    public static void glGetDoublev(int p0, double[] p1) {
        runService("glGetDoublev", () -> GlCoreFunctions.glGetDoublev(p0, p1));
    }

    public static void nglGetPointerv(int pname, long params) {
        runService("nglGetPointerv", () -> GlCoreFunctions.nglGetPointerv(pname, params));
    }

    public static void glGetPointerv(int pname, org.lwjgl.PointerBuffer params) {
        runService("glGetPointerv", () -> GlCoreFunctions.glGetPointerv(pname, params));
    }

    public static long glGetPointer(int pname) {
        return callService("glGetPointer", () -> GlCoreFunctions.glGetPointer(pname));
    }

    public static long nglGetStringi(int p0, int p1) {
        return callService("nglGetStringi", () -> GlCoreFunctions.nglGetStringi(p0, p1));
    }

    public static String glGetStringi(int p0, int p1) {
        return callService("glGetStringi", () -> GlCoreFunctions.glGetStringi(p0, p1));
    }

    public static void nglGetBooleani_v(int p0, int p1, long p2) {
        runService("nglGetBooleani_v", () -> GlCoreFunctions.nglGetBooleani_v(p0, p1, p2));
    }

    public static void glGetBooleani_v(int p0, int p1, java.nio.ByteBuffer p2) {
        runService("glGetBooleani_v", () -> GlCoreFunctions.glGetBooleani_v(p0, p1, p2));
    }

    public static boolean glGetBooleani(int p0, int p1) {
        return callService("glGetBooleani", () -> GlCoreFunctions.glGetBooleani(p0, p1));
    }

    public static void nglGetIntegeri_v(int p0, int p1, long p2) {
        runService("nglGetIntegeri_v", () -> GlCoreFunctions.nglGetIntegeri_v(p0, p1, p2));
    }

    public static void glGetIntegeri_v(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetIntegeri_v", () -> GlCoreFunctions.glGetIntegeri_v(p0, p1, p2));
    }

    public static int glGetIntegeri(int p0, int p1) {
        return callService("glGetIntegeri", () -> GlCoreFunctions.glGetIntegeri(p0, p1));
    }

    public static void glGetIntegeri_v(int p0, int p1, int[] p2) {
        runService("glGetIntegeri_v", () -> GlCoreFunctions.glGetIntegeri_v(p0, p1, p2));
    }

    public static void nglGetInteger64v(int p0, long p1) {
        runService("nglGetInteger64v", () -> GlCoreFunctions.nglGetInteger64v(p0, p1));
    }

    public static void glGetInteger64v(int p0, java.nio.LongBuffer p1) {
        runService("glGetInteger64v", () -> GlCoreFunctions.glGetInteger64v(p0, p1));
    }

    public static long glGetInteger64(int p0) {
        return callService("glGetInteger64", () -> GlCoreFunctions.glGetInteger64(p0));
    }

    public static void nglGetInteger64i_v(int p0, int p1, long p2) {
        runService("nglGetInteger64i_v", () -> GlCoreFunctions.nglGetInteger64i_v(p0, p1, p2));
    }

    public static void glGetInteger64i_v(int p0, int p1, java.nio.LongBuffer p2) {
        runService("glGetInteger64i_v", () -> GlCoreFunctions.glGetInteger64i_v(p0, p1, p2));
    }

    public static long glGetInteger64i(int p0, int p1) {
        return callService("glGetInteger64i", () -> GlCoreFunctions.glGetInteger64i(p0, p1));
    }

    public static void glGetInteger64v(int p0, long[] p1) {
        runService("glGetInteger64v", () -> GlCoreFunctions.glGetInteger64v(p0, p1));
    }

    public static void glGetInteger64i_v(int p0, int p1, long[] p2) {
        runService("glGetInteger64i_v", () -> GlCoreFunctions.glGetInteger64i_v(p0, p1, p2));
    }

    public static void glBlendColor(float p0, float p1, float p2, float p3) {
        runService("glBlendColor", () -> GlCoreFunctions.glBlendColor(p0, p1, p2, p3));
    }

    public static void glDepthRange(double p0, double p1) {
        runService("glDepthRange", () -> GlCoreFunctions.glDepthRange(p0, p1));
    }

    public static void glPolygonMode(int p0, int p1) {
        runService("glPolygonMode", () -> GlCoreFunctions.glPolygonMode(p0, p1));
    }

    public static void glPointSize(float p0) {
        runService("glPointSize", () -> GlCoreFunctions.glPointSize(p0));
    }

    public static void glSampleCoverage(float p0, boolean p1) {
        runService("glSampleCoverage", () -> GlCoreFunctions.glSampleCoverage(p0, p1));
    }

    public static void glSampleMaski(int p0, int p1) {
        runService("glSampleMaski", () -> GlCoreFunctions.glSampleMaski(p0, p1));
    }

    public static void glProvokingVertex(int p0) {
        runService("glProvokingVertex", () -> GlCoreFunctions.glProvokingVertex(p0));
    }

    public static void glPrimitiveRestartIndex(int p0) {
        runService("glPrimitiveRestartIndex", () -> GlCoreFunctions.glPrimitiveRestartIndex(p0));
    }

    public static void glClampColor(int p0, int p1) {
        runService("glClampColor", () -> GlCoreFunctions.glClampColor(p0, p1));
    }

    public static void glActiveTexture(int texture) {
        runService("glActiveTexture", () -> GlCoreFunctions.glActiveTexture(texture));
    }

    public static void glBindTexture(int target, int texture) {
        runService("glBindTexture", () -> GlCoreFunctions.glBindTexture(target, texture));
    }

    public static void glTexBuffer(int target, int internalformat, int buffer) {
        runService("glTexBuffer", () -> GlCoreFunctions.glTexBuffer(target, internalformat, buffer));
    }

    public static int glGenTextures() {
        return callService("glGenTextures", () -> GlCoreFunctions.glGenTextures());
    }

    public static void nglGenTextures(int count, long textures) {
        runService("nglGenTextures", () -> GlCoreFunctions.nglGenTextures(count, textures));
    }

    public static void glGenTextures(java.nio.IntBuffer textures) {
        runService("glGenTextures", () -> GlCoreFunctions.glGenTextures(textures));
    }

    public static void glGenTextures(int[] textures) {
        runService("glGenTextures", () -> GlCoreFunctions.glGenTextures(textures));
    }

    public static void glDeleteTextures(int texture) {
        runService("glDeleteTextures", () -> GlCoreFunctions.glDeleteTextures(texture));
    }

    public static void nglDeleteTextures(int count, long textures) {
        runService("nglDeleteTextures", () -> GlCoreFunctions.nglDeleteTextures(count, textures));
    }

    public static void glDeleteTextures(java.nio.IntBuffer textures) {
        runService("glDeleteTextures", () -> GlCoreFunctions.glDeleteTextures(textures));
    }

    public static void glDeleteTextures(int[] textures) {
        runService("glDeleteTextures", () -> GlCoreFunctions.glDeleteTextures(textures));
    }

    public static boolean glIsTexture(int texture) {
        return callService("glIsTexture", () -> GlCoreFunctions.glIsTexture(texture));
    }

    public static void glPixelStorei(int pname, int param) {
        runService("glPixelStorei", () -> GlCoreFunctions.glPixelStorei(pname, param));
    }

    public static void glPixelStoref(int pname, float param) {
        runService("glPixelStoref", () -> GlCoreFunctions.glPixelStoref(pname, param));
    }

    public static void glGenerateMipmap(int target) {
        runService("glGenerateMipmap", () -> GlCoreFunctions.glGenerateMipmap(target));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void nglTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, long pixels) {
        runService("nglTexImage1D", () -> GlCoreFunctions.nglTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void nglTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, long pixels) {
        runService("nglTexSubImage1D", () -> GlCoreFunctions.nglTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, short[] pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, short[] pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, int[] pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, int[] pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, float[] pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, float[] pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glTexImage1D(int target, int level, int internalFormat, int width, int border, int format, int type, double[] pixels) {
        runService("glTexImage1D", () -> GlCoreFunctions.glTexImage1D(target, level, internalFormat, width, border, format, type, pixels));
    }

    public static void glTexSubImage1D(int target, int level, int xOffset, int width, int format, int type, double[] pixels) {
        runService("glTexSubImage1D", () -> GlCoreFunctions.glTexSubImage1D(target, level, xOffset, width, format, type, pixels));
    }

    public static void glCopyTexImage1D(int target, int level, int internalFormat, int x, int y, int width, int border) {
        runService("glCopyTexImage1D", () -> GlCoreFunctions.glCopyTexImage1D(target, level, internalFormat, x, y, width, border));
    }

    public static void glCopyTexSubImage1D(int target, int level, int xOffset, int x, int y, int width) {
        runService("glCopyTexSubImage1D", () -> GlCoreFunctions.glCopyTexSubImage1D(target, level, xOffset, x, y, width));
    }

    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) {
        runService("glCompressedTexImage1D", () -> GlCoreFunctions.glCompressedTexImage1D(target, level, internalFormat, width, border, imageSize, data));
    }

    public static void nglCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, int imageSize, long data) {
        runService("nglCompressedTexImage1D", () -> GlCoreFunctions.nglCompressedTexImage1D(target, level, internalFormat, width, border, imageSize, data));
    }

    public static void glCompressedTexImage1D(int target, int level, int internalFormat, int width, int border, java.nio.ByteBuffer data) {
        runService("glCompressedTexImage1D", () -> GlCoreFunctions.glCompressedTexImage1D(target, level, internalFormat, width, border, data));
    }

    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) {
        runService("glCompressedTexSubImage1D", () -> GlCoreFunctions.glCompressedTexSubImage1D(target, level, xOffset, width, format, imageSize, data));
    }

    public static void nglCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, int imageSize, long data) {
        runService("nglCompressedTexSubImage1D", () -> GlCoreFunctions.nglCompressedTexSubImage1D(target, level, xOffset, width, format, imageSize, data));
    }

    public static void glCompressedTexSubImage1D(int target, int level, int xOffset, int width, int format, java.nio.ByteBuffer data) {
        runService("glCompressedTexSubImage1D", () -> GlCoreFunctions.glCompressedTexSubImage1D(target, level, xOffset, width, format, data));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, short[] pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, short[] pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, int[] pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, int[] pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, float[] pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, float[] pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, double[] pixels) {
        runService("glTexImage2D", () -> GlCoreFunctions.glTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void glTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, double[] pixels) {
        runService("glTexSubImage2D", () -> GlCoreFunctions.glTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void nglTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int format, int type, long pixels) {
        runService("nglTexImage2D", () -> GlCoreFunctions.nglTexImage2D(target, level, internalFormat, width, height, border, format, type, pixels));
    }

    public static void nglTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int type, long pixels) {
        runService("nglTexSubImage2D", () -> GlCoreFunctions.nglTexSubImage2D(target, level, xOffset, yOffset, width, height, format, type, pixels));
    }

    public static void glCopyTexSubImage2D(int target, int level, int xOffset, int yOffset, int x, int y, int width, int height) {
        runService("glCopyTexSubImage2D", () -> GlCoreFunctions.glCopyTexSubImage2D(target, level, xOffset, yOffset, x, y, width, height));
    }

    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) {
        runService("glCompressedTexImage2D", () -> GlCoreFunctions.glCompressedTexImage2D(target, level, internalFormat, width, height, border, imageSize, data));
    }

    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) {
        runService("glCompressedTexSubImage2D", () -> GlCoreFunctions.glCompressedTexSubImage2D(target, level, xOffset, yOffset, width, height, format, imageSize, data));
    }

    public static void nglCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, int imageSize, long data) {
        runService("nglCompressedTexImage2D", () -> GlCoreFunctions.nglCompressedTexImage2D(target, level, internalFormat, width, height, border, imageSize, data));
    }

    public static void nglCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, int imageSize, long data) {
        runService("nglCompressedTexSubImage2D", () -> GlCoreFunctions.nglCompressedTexSubImage2D(target, level, xOffset, yOffset, width, height, format, imageSize, data));
    }

    public static void glCompressedTexImage2D(int target, int level, int internalFormat, int width, int height, int border, java.nio.ByteBuffer data) {
        runService("glCompressedTexImage2D", () -> GlCoreFunctions.glCompressedTexImage2D(target, level, internalFormat, width, height, border, data));
    }

    public static void glCompressedTexSubImage2D(int target, int level, int xOffset, int yOffset, int width, int height, int format, java.nio.ByteBuffer data) {
        runService("glCompressedTexSubImage2D", () -> GlCoreFunctions.glCompressedTexSubImage2D(target, level, xOffset, yOffset, width, height, format, data));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.IntBuffer pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, short[] pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, short[] pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, int[] pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, int[] pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, float[] pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, float[] pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, double[] pixels) {
        runService("glTexImage3D", () -> GlCoreFunctions.glTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void glTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, double[] pixels) {
        runService("glTexSubImage3D", () -> GlCoreFunctions.glTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void nglTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int format, int type, long pixels) {
        runService("nglTexImage3D", () -> GlCoreFunctions.nglTexImage3D(target, level, internalFormat, width, height, depth, border, format, type, pixels));
    }

    public static void nglTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int type, long pixels) {
        runService("nglTexSubImage3D", () -> GlCoreFunctions.nglTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, type, pixels));
    }

    public static void glCopyTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int x, int y, int width, int height) {
        runService("glCopyTexSubImage3D", () -> GlCoreFunctions.glCopyTexSubImage3D(target, level, xOffset, yOffset, zOffset, x, y, width, height));
    }

    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) {
        runService("glCompressedTexImage3D", () -> GlCoreFunctions.glCompressedTexImage3D(target, level, internalFormat, width, height, depth, border, imageSize, data));
    }

    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) {
        runService("glCompressedTexSubImage3D", () -> GlCoreFunctions.glCompressedTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data));
    }

    public static void nglCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, int imageSize, long data) {
        runService("nglCompressedTexImage3D", () -> GlCoreFunctions.nglCompressedTexImage3D(target, level, internalFormat, width, height, depth, border, imageSize, data));
    }

    public static void nglCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, int imageSize, long data) {
        runService("nglCompressedTexSubImage3D", () -> GlCoreFunctions.nglCompressedTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, imageSize, data));
    }

    public static void glCompressedTexImage3D(int target, int level, int internalFormat, int width, int height, int depth, int border, java.nio.ByteBuffer data) {
        runService("glCompressedTexImage3D", () -> GlCoreFunctions.glCompressedTexImage3D(target, level, internalFormat, width, height, depth, border, data));
    }

    public static void glCompressedTexSubImage3D(int target, int level, int xOffset, int yOffset, int zOffset, int width, int height, int depth, int format, java.nio.ByteBuffer data) {
        runService("glCompressedTexSubImage3D", () -> GlCoreFunctions.glCompressedTexSubImage3D(target, level, xOffset, yOffset, zOffset, width, height, depth, format, data));
    }

    public static void glCopyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) {
        runService("glCopyTexImage2D", () -> GlCoreFunctions.glCopyTexImage2D(target, level, internalFormat, x, y, width, height, border));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, long pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, java.nio.ByteBuffer pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, java.nio.IntBuffer pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, java.nio.FloatBuffer pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, java.nio.DoubleBuffer pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, short[] pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, int[] pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, float[] pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, double[] pixels) {
        runService("glGetTexImage", () -> GlCoreFunctions.glGetTexImage(target, level, format, type, pixels));
    }

    public static void nglGetTexImage(int target, int level, int format, int type, long pixels) {
        runService("nglGetTexImage", () -> GlCoreFunctions.nglGetTexImage(target, level, format, type, pixels));
    }

    public static void glGetCompressedTexImage(int target, int level, long pixels) {
        runService("glGetCompressedTexImage", () -> GlCoreFunctions.glGetCompressedTexImage(target, level, pixels));
    }

    public static void nglGetCompressedTexImage(int target, int level, long pixels) {
        runService("nglGetCompressedTexImage", () -> GlCoreFunctions.nglGetCompressedTexImage(target, level, pixels));
    }

    public static void glGetCompressedTexImage(int target, int level, java.nio.ByteBuffer pixels) {
        runService("glGetCompressedTexImage", () -> GlCoreFunctions.glGetCompressedTexImage(target, level, pixels));
    }

    public static void glTexParameteri(int target, int pname, int param) {
        runService("glTexParameteri", () -> GlCoreFunctions.glTexParameteri(target, pname, param));
    }

    public static void glTexParameterf(int target, int pname, float param) {
        runService("glTexParameterf", () -> GlCoreFunctions.glTexParameterf(target, pname, param));
    }

    public static void glTexParameteriv(int target, int pname, java.nio.IntBuffer params) {
        runService("glTexParameteriv", () -> GlCoreFunctions.glTexParameteriv(target, pname, params));
    }

    public static void glTexParameteriv(int target, int pname, int[] params) {
        runService("glTexParameteriv", () -> GlCoreFunctions.glTexParameteriv(target, pname, params));
    }

    public static void nglTexParameteriv(int target, int pname, long params) {
        runService("nglTexParameteriv", () -> GlCoreFunctions.nglTexParameteriv(target, pname, params));
    }

    public static void glGetTexParameteriv(int target, int pname, java.nio.IntBuffer params) {
        runService("glGetTexParameteriv", () -> GlCoreFunctions.glGetTexParameteriv(target, pname, params));
    }

    public static void glGetTexParameteriv(int target, int pname, int[] params) {
        runService("glGetTexParameteriv", () -> GlCoreFunctions.glGetTexParameteriv(target, pname, params));
    }

    public static void nglGetTexParameteriv(int target, int pname, long params) {
        runService("nglGetTexParameteriv", () -> GlCoreFunctions.nglGetTexParameteriv(target, pname, params));
    }

    public static int glGetTexParameteri(int target, int pname) {
        return callService("glGetTexParameteri", () -> GlCoreFunctions.glGetTexParameteri(target, pname));
    }

    public static void glTexParameterIiv(int target, int pname, java.nio.IntBuffer params) {
        runService("glTexParameterIiv", () -> GlCoreFunctions.glTexParameterIiv(target, pname, params));
    }

    public static void glTexParameterIiv(int target, int pname, int[] params) {
        runService("glTexParameterIiv", () -> GlCoreFunctions.glTexParameterIiv(target, pname, params));
    }

    public static void nglTexParameterIiv(int target, int pname, long params) {
        runService("nglTexParameterIiv", () -> GlCoreFunctions.nglTexParameterIiv(target, pname, params));
    }

    public static void glGetTexParameterIiv(int target, int pname, java.nio.IntBuffer params) {
        runService("glGetTexParameterIiv", () -> GlCoreFunctions.glGetTexParameterIiv(target, pname, params));
    }

    public static void glGetTexParameterIiv(int target, int pname, int[] params) {
        runService("glGetTexParameterIiv", () -> GlCoreFunctions.glGetTexParameterIiv(target, pname, params));
    }

    public static void nglGetTexParameterIiv(int target, int pname, long params) {
        runService("nglGetTexParameterIiv", () -> GlCoreFunctions.nglGetTexParameterIiv(target, pname, params));
    }

    public static int glGetTexParameterIi(int target, int pname) {
        return callService("glGetTexParameterIi", () -> GlCoreFunctions.glGetTexParameterIi(target, pname));
    }

    public static void glTexParameterIi(int target, int pname, int param) {
        runService("glTexParameterIi", () -> GlCoreFunctions.glTexParameterIi(target, pname, param));
    }

    public static void glTexParameterIuiv(int target, int pname, java.nio.IntBuffer params) {
        runService("glTexParameterIuiv", () -> GlCoreFunctions.glTexParameterIuiv(target, pname, params));
    }

    public static void glTexParameterIuiv(int target, int pname, int[] params) {
        runService("glTexParameterIuiv", () -> GlCoreFunctions.glTexParameterIuiv(target, pname, params));
    }

    public static void nglTexParameterIuiv(int target, int pname, long params) {
        runService("nglTexParameterIuiv", () -> GlCoreFunctions.nglTexParameterIuiv(target, pname, params));
    }

    public static void glGetTexParameterIuiv(int target, int pname, java.nio.IntBuffer params) {
        runService("glGetTexParameterIuiv", () -> GlCoreFunctions.glGetTexParameterIuiv(target, pname, params));
    }

    public static void glGetTexParameterIuiv(int target, int pname, int[] params) {
        runService("glGetTexParameterIuiv", () -> GlCoreFunctions.glGetTexParameterIuiv(target, pname, params));
    }

    public static void nglGetTexParameterIuiv(int target, int pname, long params) {
        runService("nglGetTexParameterIuiv", () -> GlCoreFunctions.nglGetTexParameterIuiv(target, pname, params));
    }

    public static int glGetTexParameterIui(int target, int pname) {
        return callService("glGetTexParameterIui", () -> GlCoreFunctions.glGetTexParameterIui(target, pname));
    }

    public static void glTexParameterIui(int target, int pname, int param) {
        runService("glTexParameterIui", () -> GlCoreFunctions.glTexParameterIui(target, pname, param));
    }

    public static void glTexParameterfv(int target, int pname, java.nio.FloatBuffer params) {
        runService("glTexParameterfv", () -> GlCoreFunctions.glTexParameterfv(target, pname, params));
    }

    public static void glGetTexParameterfv(int target, int pname, java.nio.FloatBuffer params) {
        runService("glGetTexParameterfv", () -> GlCoreFunctions.glGetTexParameterfv(target, pname, params));
    }

    public static void glTexParameterfv(int target, int pname, float[] params) {
        runService("glTexParameterfv", () -> GlCoreFunctions.glTexParameterfv(target, pname, params));
    }

    public static void glGetTexParameterfv(int target, int pname, float[] params) {
        runService("glGetTexParameterfv", () -> GlCoreFunctions.glGetTexParameterfv(target, pname, params));
    }

    public static void nglTexParameterfv(int target, int pname, long params) {
        runService("nglTexParameterfv", () -> GlCoreFunctions.nglTexParameterfv(target, pname, params));
    }

    public static void nglGetTexParameterfv(int target, int pname, long params) {
        runService("nglGetTexParameterfv", () -> GlCoreFunctions.nglGetTexParameterfv(target, pname, params));
    }

    public static float glGetTexParameterf(int target, int pname) {
        return callService("glGetTexParameterf", () -> GlCoreFunctions.glGetTexParameterf(target, pname));
    }

    public static void glGetTexLevelParameteriv(int target, int level, int pname, java.nio.IntBuffer params) {
        runService("glGetTexLevelParameteriv", () -> GlCoreFunctions.glGetTexLevelParameteriv(target, level, pname, params));
    }

    public static void glGetTexLevelParameteriv(int target, int level, int pname, int[] params) {
        runService("glGetTexLevelParameteriv", () -> GlCoreFunctions.glGetTexLevelParameteriv(target, level, pname, params));
    }

    public static void nglGetTexLevelParameteriv(int target, int level, int pname, long params) {
        runService("nglGetTexLevelParameteriv", () -> GlCoreFunctions.nglGetTexLevelParameteriv(target, level, pname, params));
    }

    public static int glGetTexLevelParameteri(int target, int level, int pname) {
        return callService("glGetTexLevelParameteri", () -> GlCoreFunctions.glGetTexLevelParameteri(target, level, pname));
    }

    public static void glGetTexLevelParameterfv(int target, int level, int pname, java.nio.FloatBuffer params) {
        runService("glGetTexLevelParameterfv", () -> GlCoreFunctions.glGetTexLevelParameterfv(target, level, pname, params));
    }

    public static void glGetTexLevelParameterfv(int target, int level, int pname, float[] params) {
        runService("glGetTexLevelParameterfv", () -> GlCoreFunctions.glGetTexLevelParameterfv(target, level, pname, params));
    }

    public static void nglGetTexLevelParameterfv(int target, int level, int pname, long params) {
        runService("nglGetTexLevelParameterfv", () -> GlCoreFunctions.nglGetTexLevelParameterfv(target, level, pname, params));
    }

    public static float glGetTexLevelParameterf(int target, int level, int pname) {
        return callService("glGetTexLevelParameterf", () -> GlCoreFunctions.glGetTexLevelParameterf(target, level, pname));
    }

    public static int glGenBuffers() {
        return callService("glGenBuffers", () -> GlCoreFunctions.glGenBuffers());
    }

    public static void glGenBuffers(java.nio.IntBuffer buffers) {
        runService("glGenBuffers", () -> GlCoreFunctions.glGenBuffers(buffers));
    }

    public static void glGenBuffers(int[] buffers) {
        runService("glGenBuffers", () -> GlCoreFunctions.glGenBuffers(buffers));
    }

    public static void nglGenBuffers(int count, long buffers) {
        runService("nglGenBuffers", () -> GlCoreFunctions.nglGenBuffers(count, buffers));
    }

    public static void glBindBuffer(int target, int buffer) {
        runService("glBindBuffer", () -> GlCoreFunctions.glBindBuffer(target, buffer));
    }

    public static boolean glIsBuffer(int buffer) {
        return callService("glIsBuffer", () -> GlCoreFunctions.glIsBuffer(buffer));
    }

    public static void glDeleteBuffers(int buffer) {
        runService("glDeleteBuffers", () -> GlCoreFunctions.glDeleteBuffers(buffer));
    }

    public static void glDeleteBuffers(java.nio.IntBuffer buffers) {
        runService("glDeleteBuffers", () -> GlCoreFunctions.glDeleteBuffers(buffers));
    }

    public static void glDeleteBuffers(int[] buffers) {
        runService("glDeleteBuffers", () -> GlCoreFunctions.glDeleteBuffers(buffers));
    }

    public static void nglDeleteBuffers(int count, long buffers) {
        runService("nglDeleteBuffers", () -> GlCoreFunctions.nglDeleteBuffers(count, buffers));
    }

    public static void glBufferData(int target, long size, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, size, usage));
    }

    public static void nglBufferData(int target, long size, long data, int usage) {
        runService("nglBufferData", () -> GlCoreFunctions.nglBufferData(target, size, data, usage));
    }

    public static void glBufferData(int target, java.nio.ByteBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, java.nio.ShortBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, java.nio.IntBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, java.nio.LongBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, java.nio.FloatBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, java.nio.DoubleBuffer data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, short[] data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, int[] data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, long[] data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, float[] data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void glBufferData(int target, double[] data, int usage) {
        runService("glBufferData", () -> GlCoreFunctions.glBufferData(target, data, usage));
    }

    public static void nglBufferSubData(int target, long offset, long size, long data) {
        runService("nglBufferSubData", () -> GlCoreFunctions.nglBufferSubData(target, offset, size, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.ByteBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.ShortBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.IntBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.LongBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.FloatBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, java.nio.DoubleBuffer data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, short[] data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, int[] data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, long[] data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, float[] data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void glBufferSubData(int target, long offset, double[] data) {
        runService("glBufferSubData", () -> GlCoreFunctions.glBufferSubData(target, offset, data));
    }

    public static void nglGetBufferSubData(int target, long offset, long size, long data) {
        runService("nglGetBufferSubData", () -> GlCoreFunctions.nglGetBufferSubData(target, offset, size, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.ByteBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.ShortBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.IntBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.LongBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.FloatBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, java.nio.DoubleBuffer data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, short[] data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, int[] data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, long[] data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, float[] data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glGetBufferSubData(int target, long offset, double[] data) {
        runService("glGetBufferSubData", () -> GlCoreFunctions.glGetBufferSubData(target, offset, data));
    }

    public static void glBindBufferBase(int target, int index, int buffer) {
        runService("glBindBufferBase", () -> GlCoreFunctions.glBindBufferBase(target, index, buffer));
    }

    public static void glBindBufferRange(int target, int index, int buffer, long offset, long size) {
        runService("glBindBufferRange", () -> GlCoreFunctions.glBindBufferRange(target, index, buffer, offset, size));
    }

    public static int glCreateBuffers() {
        return callService("glCreateBuffers", () -> GlCoreFunctions.glCreateBuffers());
    }

    public static void glShaderStorageBlockBinding(int program, int blockIndex, int binding) {
        runService("glShaderStorageBlockBinding", () -> GlCoreFunctions.glShaderStorageBlockBinding(program, blockIndex, binding));
    }

    public static java.nio.ByteBuffer glMapBuffer(int target, int access) {
        return callService("glMapBuffer", () -> GlCoreFunctions.glMapBuffer(target, access));
    }

    public static java.nio.ByteBuffer glMapBuffer(int target, int access, java.nio.ByteBuffer oldBuffer) {
        return callService("glMapBuffer", () -> GlCoreFunctions.glMapBuffer(target, access, oldBuffer));
    }

    public static java.nio.ByteBuffer glMapBuffer(int target, int access, long length, java.nio.ByteBuffer oldBuffer) {
        return callService("glMapBuffer", () -> GlCoreFunctions.glMapBuffer(target, access, length, oldBuffer));
    }

    public static long nglMapBuffer(int target, int access) {
        return callService("nglMapBuffer", () -> GlCoreFunctions.nglMapBuffer(target, access));
    }

    public static java.nio.ByteBuffer glMapBufferRange(int target, long offset, long length, int access) {
        return callService("glMapBufferRange", () -> GlCoreFunctions.glMapBufferRange(target, offset, length, access));
    }

    public static java.nio.ByteBuffer glMapBufferRange(int target, long offset, long length, int access, java.nio.ByteBuffer oldBuffer) {
        return callService("glMapBufferRange", () -> GlCoreFunctions.glMapBufferRange(target, offset, length, access, oldBuffer));
    }

    public static long nglMapBufferRange(int target, long offset, long length, int access) {
        return callService("nglMapBufferRange", () -> GlCoreFunctions.nglMapBufferRange(target, offset, length, access));
    }

    public static void glFlushMappedBufferRange(int target, long offset, long length) {
        runService("glFlushMappedBufferRange", () -> GlCoreFunctions.glFlushMappedBufferRange(target, offset, length));
    }

    public static boolean glUnmapBuffer(int target) {
        return callService("glUnmapBuffer", () -> GlCoreFunctions.glUnmapBuffer(target));
    }

    public static void glCopyBufferSubData(int readTarget, int writeTarget, long readOffset, long writeOffset, long size) {
        runService("glCopyBufferSubData", () -> GlCoreFunctions.glCopyBufferSubData(readTarget, writeTarget, readOffset, writeOffset, size));
    }

    public static void nglGetBufferParameteriv(int target, int pname, long params) {
        runService("nglGetBufferParameteriv", () -> GlCoreFunctions.nglGetBufferParameteriv(target, pname, params));
    }

    public static void glGetBufferParameteriv(int target, int pname, java.nio.IntBuffer params) {
        runService("glGetBufferParameteriv", () -> GlCoreFunctions.glGetBufferParameteriv(target, pname, params));
    }

    public static void glGetBufferParameteriv(int target, int pname, int[] params) {
        runService("glGetBufferParameteriv", () -> GlCoreFunctions.glGetBufferParameteriv(target, pname, params));
    }

    public static int glGetBufferParameteri(int target, int pname) {
        return callService("glGetBufferParameteri", () -> GlCoreFunctions.glGetBufferParameteri(target, pname));
    }

    public static void nglGetBufferParameteri64v(int target, int pname, long params) {
        runService("nglGetBufferParameteri64v", () -> GlCoreFunctions.nglGetBufferParameteri64v(target, pname, params));
    }

    public static void glGetBufferParameteri64v(int target, int pname, java.nio.LongBuffer params) {
        runService("glGetBufferParameteri64v", () -> GlCoreFunctions.glGetBufferParameteri64v(target, pname, params));
    }

    public static void glGetBufferParameteri64v(int target, int pname, long[] params) {
        runService("glGetBufferParameteri64v", () -> GlCoreFunctions.glGetBufferParameteri64v(target, pname, params));
    }

    public static long glGetBufferParameteri64(int target, int pname) {
        return callService("glGetBufferParameteri64", () -> GlCoreFunctions.glGetBufferParameteri64(target, pname));
    }

    public static void nglGetBufferPointerv(int target, int pname, long params) {
        runService("nglGetBufferPointerv", () -> GlCoreFunctions.nglGetBufferPointerv(target, pname, params));
    }

    public static void glGetBufferPointerv(int target, int pname, org.lwjgl.PointerBuffer params) {
        runService("glGetBufferPointerv", () -> GlCoreFunctions.glGetBufferPointerv(target, pname, params));
    }

    public static long glGetBufferPointer(int target, int pname) {
        return callService("glGetBufferPointer", () -> GlCoreFunctions.glGetBufferPointer(target, pname));
    }

    public static int glGenFramebuffers() {
        return callService("glGenFramebuffers", () -> GlCoreFunctions.glGenFramebuffers());
    }

    public static void glGenFramebuffers(java.nio.IntBuffer names) {
        runService("glGenFramebuffers", () -> GlCoreFunctions.glGenFramebuffers(names));
    }

    public static void glGenFramebuffers(int[] names) {
        runService("glGenFramebuffers", () -> GlCoreFunctions.glGenFramebuffers(names));
    }

    public static void nglGenFramebuffers(int count, long names) {
        runService("nglGenFramebuffers", () -> GlCoreFunctions.nglGenFramebuffers(count, names));
    }

    public static void glDeleteFramebuffers(int name) {
        runService("glDeleteFramebuffers", () -> GlCoreFunctions.glDeleteFramebuffers(name));
    }

    public static void glDeleteFramebuffers(java.nio.IntBuffer names) {
        runService("glDeleteFramebuffers", () -> GlCoreFunctions.glDeleteFramebuffers(names));
    }

    public static void glDeleteFramebuffers(int[] names) {
        runService("glDeleteFramebuffers", () -> GlCoreFunctions.glDeleteFramebuffers(names));
    }

    public static void nglDeleteFramebuffers(int count, long names) {
        runService("nglDeleteFramebuffers", () -> GlCoreFunctions.nglDeleteFramebuffers(count, names));
    }

    public static boolean glIsFramebuffer(int name) {
        return callService("glIsFramebuffer", () -> GlCoreFunctions.glIsFramebuffer(name));
    }

    public static int glGenRenderbuffers() {
        return callService("glGenRenderbuffers", () -> GlCoreFunctions.glGenRenderbuffers());
    }

    public static void glGenRenderbuffers(java.nio.IntBuffer names) {
        runService("glGenRenderbuffers", () -> GlCoreFunctions.glGenRenderbuffers(names));
    }

    public static void glGenRenderbuffers(int[] names) {
        runService("glGenRenderbuffers", () -> GlCoreFunctions.glGenRenderbuffers(names));
    }

    public static void nglGenRenderbuffers(int count, long names) {
        runService("nglGenRenderbuffers", () -> GlCoreFunctions.nglGenRenderbuffers(count, names));
    }

    public static void glDeleteRenderbuffers(int name) {
        runService("glDeleteRenderbuffers", () -> GlCoreFunctions.glDeleteRenderbuffers(name));
    }

    public static void glDeleteRenderbuffers(java.nio.IntBuffer names) {
        runService("glDeleteRenderbuffers", () -> GlCoreFunctions.glDeleteRenderbuffers(names));
    }

    public static void glDeleteRenderbuffers(int[] names) {
        runService("glDeleteRenderbuffers", () -> GlCoreFunctions.glDeleteRenderbuffers(names));
    }

    public static void nglDeleteRenderbuffers(int count, long names) {
        runService("nglDeleteRenderbuffers", () -> GlCoreFunctions.nglDeleteRenderbuffers(count, names));
    }

    public static boolean glIsRenderbuffer(int name) {
        return callService("glIsRenderbuffer", () -> GlCoreFunctions.glIsRenderbuffer(name));
    }

    public static void glFramebufferTexture1D(int target, int attachment, int texTarget, int texture, int level) {
        runService("glFramebufferTexture1D", () -> GlCoreFunctions.glFramebufferTexture1D(target, attachment, texTarget, texture, level));
    }

    public static void glFramebufferTexture2D(int target, int attachment, int texTarget, int texture, int level) {
        runService("glFramebufferTexture2D", () -> GlCoreFunctions.glFramebufferTexture2D(target, attachment, texTarget, texture, level));
    }

    public static void glFramebufferTexture3D(int target, int attachment, int texTarget, int texture, int level, int zOffset) {
        runService("glFramebufferTexture3D", () -> GlCoreFunctions.glFramebufferTexture3D(target, attachment, texTarget, texture, level, zOffset));
    }

    public static void glFramebufferTextureLayer(int target, int attachment, int texture, int level, int layer) {
        runService("glFramebufferTextureLayer", () -> GlCoreFunctions.glFramebufferTextureLayer(target, attachment, texture, level, layer));
    }

    public static void glFramebufferTexture(int target, int attachment, int texture, int level) {
        runService("glFramebufferTexture", () -> GlCoreFunctions.glFramebufferTexture(target, attachment, texture, level));
    }

    public static void glFramebufferRenderbuffer(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        runService("glFramebufferRenderbuffer", () -> GlCoreFunctions.glFramebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer));
    }

    public static void glBlitFramebuffer(int srcX0, int srcY0, int srcX1, int srcY1, int dstX0, int dstY0, int dstX1, int dstY1, int mask, int filter) {
        runService("glBlitFramebuffer", () -> GlCoreFunctions.glBlitFramebuffer(srcX0, srcY0, srcX1, srcY1, dstX0, dstY0, dstX1, dstY1, mask, filter));
    }

    public static void glBindRenderbuffer(int target, int renderbuffer) {
        runService("glBindRenderbuffer", () -> GlCoreFunctions.glBindRenderbuffer(target, renderbuffer));
    }

    public static void glRenderbufferStorage(int target, int internalFormat, int width, int height) {
        runService("glRenderbufferStorage", () -> GlCoreFunctions.glRenderbufferStorage(target, internalFormat, width, height));
    }

    public static void glRenderbufferStorageMultisample(int target, int samples, int internalFormat, int width, int height) {
        runService("glRenderbufferStorageMultisample", () -> GlCoreFunctions.glRenderbufferStorageMultisample(target, samples, internalFormat, width, height));
    }

    public static void glClearBufferiv(int buffer, int drawbuffer, java.nio.IntBuffer values) {
        runService("glClearBufferiv", () -> GlCoreFunctions.glClearBufferiv(buffer, drawbuffer, values));
    }

    public static void glClearBufferiv(int buffer, int drawbuffer, int[] values) {
        runService("glClearBufferiv", () -> GlCoreFunctions.glClearBufferiv(buffer, drawbuffer, values));
    }

    public static void nglClearBufferiv(int buffer, int drawbuffer, long values) {
        runService("nglClearBufferiv", () -> GlCoreFunctions.nglClearBufferiv(buffer, drawbuffer, values));
    }

    public static void glClearBufferuiv(int buffer, int drawbuffer, java.nio.IntBuffer values) {
        runService("glClearBufferuiv", () -> GlCoreFunctions.glClearBufferuiv(buffer, drawbuffer, values));
    }

    public static void glClearBufferuiv(int buffer, int drawbuffer, int[] values) {
        runService("glClearBufferuiv", () -> GlCoreFunctions.glClearBufferuiv(buffer, drawbuffer, values));
    }

    public static void nglClearBufferuiv(int buffer, int drawbuffer, long values) {
        runService("nglClearBufferuiv", () -> GlCoreFunctions.nglClearBufferuiv(buffer, drawbuffer, values));
    }

    public static void glClearBufferfv(int buffer, int drawbuffer, java.nio.FloatBuffer values) {
        runService("glClearBufferfv", () -> GlCoreFunctions.glClearBufferfv(buffer, drawbuffer, values));
    }

    public static void glClearBufferfv(int buffer, int drawbuffer, float[] values) {
        runService("glClearBufferfv", () -> GlCoreFunctions.glClearBufferfv(buffer, drawbuffer, values));
    }

    public static void nglClearBufferfv(int buffer, int drawbuffer, long values) {
        runService("nglClearBufferfv", () -> GlCoreFunctions.nglClearBufferfv(buffer, drawbuffer, values));
    }

    public static void glClearBufferfi(int buffer, int drawbuffer, float depth, int stencil) {
        runService("glClearBufferfi", () -> GlCoreFunctions.glClearBufferfi(buffer, drawbuffer, depth, stencil));
    }

    public static void glDrawBuffers(java.nio.IntBuffer buffers) {
        runService("glDrawBuffers", () -> GlCoreFunctions.glDrawBuffers(buffers));
    }

    public static void glDrawBuffers(int[] buffers) {
        runService("glDrawBuffers", () -> GlCoreFunctions.glDrawBuffers(buffers));
    }

    public static void glDrawBuffers(int buffer) {
        runService("glDrawBuffers", () -> GlCoreFunctions.glDrawBuffers(buffer));
    }

    public static void nglDrawBuffers(int count, long buffers) {
        runService("nglDrawBuffers", () -> GlCoreFunctions.nglDrawBuffers(count, buffers));
    }

    public static void glDrawBuffer(int buffer) {
        runService("glDrawBuffer", () -> GlCoreFunctions.glDrawBuffer(buffer));
    }

    public static void glReadBuffer(int buffer) {
        runService("glReadBuffer", () -> GlCoreFunctions.glReadBuffer(buffer));
    }

    public static void glColorMaski(int index, boolean red, boolean green, boolean blue, boolean alpha) {
        runService("glColorMaski", () -> GlCoreFunctions.glColorMaski(index, red, green, blue, alpha));
    }

    public static void glEnablei(int cap, int index) {
        runService("glEnablei", () -> GlCoreFunctions.glEnablei(cap, index));
    }

    public static void glDisablei(int cap, int index) {
        runService("glDisablei", () -> GlCoreFunctions.glDisablei(cap, index));
    }

    public static boolean glIsEnabledi(int cap, int index) {
        return callService("glIsEnabledi", () -> GlCoreFunctions.glIsEnabledi(cap, index));
    }

    public static int glGetFramebufferAttachmentParameteri(int target, int attachment, int pname) {
        return callService("glGetFramebufferAttachmentParameteri", () -> GlCoreFunctions.glGetFramebufferAttachmentParameteri(target, attachment, pname));
    }

    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, java.nio.IntBuffer values) {
        runService("glGetFramebufferAttachmentParameteriv", () -> GlCoreFunctions.glGetFramebufferAttachmentParameteriv(target, attachment, pname, values));
    }

    public static void glGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, int[] values) {
        runService("glGetFramebufferAttachmentParameteriv", () -> GlCoreFunctions.glGetFramebufferAttachmentParameteriv(target, attachment, pname, values));
    }

    public static void nglGetFramebufferAttachmentParameteriv(int target, int attachment, int pname, long values) {
        runService("nglGetFramebufferAttachmentParameteriv", () -> GlCoreFunctions.nglGetFramebufferAttachmentParameteriv(target, attachment, pname, values));
    }

    public static int glGetRenderbufferParameteri(int target, int pname) {
        return callService("glGetRenderbufferParameteri", () -> GlCoreFunctions.glGetRenderbufferParameteri(target, pname));
    }

    public static void glGetRenderbufferParameteriv(int target, int pname, java.nio.IntBuffer values) {
        runService("glGetRenderbufferParameteriv", () -> GlCoreFunctions.glGetRenderbufferParameteriv(target, pname, values));
    }

    public static void glGetRenderbufferParameteriv(int target, int pname, int[] values) {
        runService("glGetRenderbufferParameteriv", () -> GlCoreFunctions.glGetRenderbufferParameteriv(target, pname, values));
    }

    public static void nglGetRenderbufferParameteriv(int target, int pname, long values) {
        runService("nglGetRenderbufferParameteriv", () -> GlCoreFunctions.nglGetRenderbufferParameteriv(target, pname, values));
    }

    public static void glBindFragDataLocation(int program, int color, java.nio.ByteBuffer name) {
        runService("glBindFragDataLocation", () -> GlCoreFunctions.glBindFragDataLocation(program, color, name));
    }

    public static int glGetFragDataLocation(int program, java.nio.ByteBuffer name) {
        return callService("glGetFragDataLocation", () -> GlCoreFunctions.glGetFragDataLocation(program, name));
    }

    public static void glBindFragDataLocation(int program, int color, CharSequence name) {
        runService("glBindFragDataLocation", () -> GlCoreFunctions.glBindFragDataLocation(program, color, name));
    }

    public static int glGetFragDataLocation(int program, CharSequence name) {
        return callService("glGetFragDataLocation", () -> GlCoreFunctions.glGetFragDataLocation(program, name));
    }

    public static void nglBindFragDataLocation(int program, int color, long name) {
        runService("nglBindFragDataLocation", () -> GlCoreFunctions.nglBindFragDataLocation(program, color, name));
    }

    public static int nglGetFragDataLocation(int program, long name) {
        return callService("nglGetFragDataLocation", () -> GlCoreFunctions.nglGetFragDataLocation(program, name));
    }

    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, java.nio.ByteBuffer name) {
        runService("glBindFragDataLocationIndexed", () -> GlCoreFunctions.glBindFragDataLocationIndexed(program, colorNumber, index, name));
    }

    public static void glBindFragDataLocationIndexed(int program, int colorNumber, int index, CharSequence name) {
        runService("glBindFragDataLocationIndexed", () -> GlCoreFunctions.glBindFragDataLocationIndexed(program, colorNumber, index, name));
    }

    public static void nglBindFragDataLocationIndexed(int program, int colorNumber, int index, long name) {
        runService("nglBindFragDataLocationIndexed", () -> GlCoreFunctions.nglBindFragDataLocationIndexed(program, colorNumber, index, name));
    }

    public static int glGetFragDataIndex(int program, java.nio.ByteBuffer name) {
        return callService("glGetFragDataIndex", () -> GlCoreFunctions.glGetFragDataIndex(program, name));
    }

    public static int glGetFragDataIndex(int program, CharSequence name) {
        return callService("glGetFragDataIndex", () -> GlCoreFunctions.glGetFragDataIndex(program, name));
    }

    public static int nglGetFragDataIndex(int program, long name) {
        return callService("nglGetFragDataIndex", () -> GlCoreFunctions.nglGetFragDataIndex(program, name));
    }

    public static void glVertexAttrib1f(int p0, float p1) {
        runService("glVertexAttrib1f", () -> GlCoreFunctions.glVertexAttrib1f(p0, p1));
    }

    public static void glVertexAttrib1s(int p0, short p1) {
        runService("glVertexAttrib1s", () -> GlCoreFunctions.glVertexAttrib1s(p0, p1));
    }

    public static void glVertexAttrib1d(int p0, double p1) {
        runService("glVertexAttrib1d", () -> GlCoreFunctions.glVertexAttrib1d(p0, p1));
    }

    public static void glVertexAttrib2f(int p0, float p1, float p2) {
        runService("glVertexAttrib2f", () -> GlCoreFunctions.glVertexAttrib2f(p0, p1, p2));
    }

    public static void glVertexAttrib2s(int p0, short p1, short p2) {
        runService("glVertexAttrib2s", () -> GlCoreFunctions.glVertexAttrib2s(p0, p1, p2));
    }

    public static void glVertexAttrib2d(int p0, double p1, double p2) {
        runService("glVertexAttrib2d", () -> GlCoreFunctions.glVertexAttrib2d(p0, p1, p2));
    }

    public static void glVertexAttrib3f(int p0, float p1, float p2, float p3) {
        runService("glVertexAttrib3f", () -> GlCoreFunctions.glVertexAttrib3f(p0, p1, p2, p3));
    }

    public static void glVertexAttrib3s(int p0, short p1, short p2, short p3) {
        runService("glVertexAttrib3s", () -> GlCoreFunctions.glVertexAttrib3s(p0, p1, p2, p3));
    }

    public static void glVertexAttrib3d(int p0, double p1, double p2, double p3) {
        runService("glVertexAttrib3d", () -> GlCoreFunctions.glVertexAttrib3d(p0, p1, p2, p3));
    }

    public static void glVertexAttrib4f(int p0, float p1, float p2, float p3, float p4) {
        runService("glVertexAttrib4f", () -> GlCoreFunctions.glVertexAttrib4f(p0, p1, p2, p3, p4));
    }

    public static void glVertexAttrib4s(int p0, short p1, short p2, short p3, short p4) {
        runService("glVertexAttrib4s", () -> GlCoreFunctions.glVertexAttrib4s(p0, p1, p2, p3, p4));
    }

    public static void glVertexAttrib4d(int p0, double p1, double p2, double p3, double p4) {
        runService("glVertexAttrib4d", () -> GlCoreFunctions.glVertexAttrib4d(p0, p1, p2, p3, p4));
    }

    public static void glVertexAttrib4Nub(int p0, byte p1, byte p2, byte p3, byte p4) {
        runService("glVertexAttrib4Nub", () -> GlCoreFunctions.glVertexAttrib4Nub(p0, p1, p2, p3, p4));
    }

    public static void nglVertexAttrib1fv(int p0, long p1) {
        runService("nglVertexAttrib1fv", () -> GlCoreFunctions.nglVertexAttrib1fv(p0, p1));
    }

    public static void glVertexAttrib1fv(int p0, java.nio.FloatBuffer p1) {
        runService("glVertexAttrib1fv", () -> GlCoreFunctions.glVertexAttrib1fv(p0, p1));
    }

    public static void nglVertexAttrib1sv(int p0, long p1) {
        runService("nglVertexAttrib1sv", () -> GlCoreFunctions.nglVertexAttrib1sv(p0, p1));
    }

    public static void glVertexAttrib1sv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib1sv", () -> GlCoreFunctions.glVertexAttrib1sv(p0, p1));
    }

    public static void nglVertexAttrib1dv(int p0, long p1) {
        runService("nglVertexAttrib1dv", () -> GlCoreFunctions.nglVertexAttrib1dv(p0, p1));
    }

    public static void glVertexAttrib1dv(int p0, java.nio.DoubleBuffer p1) {
        runService("glVertexAttrib1dv", () -> GlCoreFunctions.glVertexAttrib1dv(p0, p1));
    }

    public static void nglVertexAttrib2fv(int p0, long p1) {
        runService("nglVertexAttrib2fv", () -> GlCoreFunctions.nglVertexAttrib2fv(p0, p1));
    }

    public static void glVertexAttrib2fv(int p0, java.nio.FloatBuffer p1) {
        runService("glVertexAttrib2fv", () -> GlCoreFunctions.glVertexAttrib2fv(p0, p1));
    }

    public static void nglVertexAttrib2sv(int p0, long p1) {
        runService("nglVertexAttrib2sv", () -> GlCoreFunctions.nglVertexAttrib2sv(p0, p1));
    }

    public static void glVertexAttrib2sv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib2sv", () -> GlCoreFunctions.glVertexAttrib2sv(p0, p1));
    }

    public static void nglVertexAttrib2dv(int p0, long p1) {
        runService("nglVertexAttrib2dv", () -> GlCoreFunctions.nglVertexAttrib2dv(p0, p1));
    }

    public static void glVertexAttrib2dv(int p0, java.nio.DoubleBuffer p1) {
        runService("glVertexAttrib2dv", () -> GlCoreFunctions.glVertexAttrib2dv(p0, p1));
    }

    public static void nglVertexAttrib3fv(int p0, long p1) {
        runService("nglVertexAttrib3fv", () -> GlCoreFunctions.nglVertexAttrib3fv(p0, p1));
    }

    public static void glVertexAttrib3fv(int p0, java.nio.FloatBuffer p1) {
        runService("glVertexAttrib3fv", () -> GlCoreFunctions.glVertexAttrib3fv(p0, p1));
    }

    public static void nglVertexAttrib3sv(int p0, long p1) {
        runService("nglVertexAttrib3sv", () -> GlCoreFunctions.nglVertexAttrib3sv(p0, p1));
    }

    public static void glVertexAttrib3sv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib3sv", () -> GlCoreFunctions.glVertexAttrib3sv(p0, p1));
    }

    public static void nglVertexAttrib3dv(int p0, long p1) {
        runService("nglVertexAttrib3dv", () -> GlCoreFunctions.nglVertexAttrib3dv(p0, p1));
    }

    public static void glVertexAttrib3dv(int p0, java.nio.DoubleBuffer p1) {
        runService("glVertexAttrib3dv", () -> GlCoreFunctions.glVertexAttrib3dv(p0, p1));
    }

    public static void nglVertexAttrib4fv(int p0, long p1) {
        runService("nglVertexAttrib4fv", () -> GlCoreFunctions.nglVertexAttrib4fv(p0, p1));
    }

    public static void glVertexAttrib4fv(int p0, java.nio.FloatBuffer p1) {
        runService("glVertexAttrib4fv", () -> GlCoreFunctions.glVertexAttrib4fv(p0, p1));
    }

    public static void nglVertexAttrib4sv(int p0, long p1) {
        runService("nglVertexAttrib4sv", () -> GlCoreFunctions.nglVertexAttrib4sv(p0, p1));
    }

    public static void glVertexAttrib4sv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib4sv", () -> GlCoreFunctions.glVertexAttrib4sv(p0, p1));
    }

    public static void nglVertexAttrib4dv(int p0, long p1) {
        runService("nglVertexAttrib4dv", () -> GlCoreFunctions.nglVertexAttrib4dv(p0, p1));
    }

    public static void glVertexAttrib4dv(int p0, java.nio.DoubleBuffer p1) {
        runService("glVertexAttrib4dv", () -> GlCoreFunctions.glVertexAttrib4dv(p0, p1));
    }

    public static void nglVertexAttrib4iv(int p0, long p1) {
        runService("nglVertexAttrib4iv", () -> GlCoreFunctions.nglVertexAttrib4iv(p0, p1));
    }

    public static void glVertexAttrib4iv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttrib4iv", () -> GlCoreFunctions.glVertexAttrib4iv(p0, p1));
    }

    public static void nglVertexAttrib4bv(int p0, long p1) {
        runService("nglVertexAttrib4bv", () -> GlCoreFunctions.nglVertexAttrib4bv(p0, p1));
    }

    public static void glVertexAttrib4bv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttrib4bv", () -> GlCoreFunctions.glVertexAttrib4bv(p0, p1));
    }

    public static void nglVertexAttrib4ubv(int p0, long p1) {
        runService("nglVertexAttrib4ubv", () -> GlCoreFunctions.nglVertexAttrib4ubv(p0, p1));
    }

    public static void glVertexAttrib4ubv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttrib4ubv", () -> GlCoreFunctions.glVertexAttrib4ubv(p0, p1));
    }

    public static void nglVertexAttrib4usv(int p0, long p1) {
        runService("nglVertexAttrib4usv", () -> GlCoreFunctions.nglVertexAttrib4usv(p0, p1));
    }

    public static void glVertexAttrib4usv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib4usv", () -> GlCoreFunctions.glVertexAttrib4usv(p0, p1));
    }

    public static void nglVertexAttrib4uiv(int p0, long p1) {
        runService("nglVertexAttrib4uiv", () -> GlCoreFunctions.nglVertexAttrib4uiv(p0, p1));
    }

    public static void glVertexAttrib4uiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttrib4uiv", () -> GlCoreFunctions.glVertexAttrib4uiv(p0, p1));
    }

    public static void nglVertexAttrib4Nbv(int p0, long p1) {
        runService("nglVertexAttrib4Nbv", () -> GlCoreFunctions.nglVertexAttrib4Nbv(p0, p1));
    }

    public static void glVertexAttrib4Nbv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttrib4Nbv", () -> GlCoreFunctions.glVertexAttrib4Nbv(p0, p1));
    }

    public static void nglVertexAttrib4Nsv(int p0, long p1) {
        runService("nglVertexAttrib4Nsv", () -> GlCoreFunctions.nglVertexAttrib4Nsv(p0, p1));
    }

    public static void glVertexAttrib4Nsv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib4Nsv", () -> GlCoreFunctions.glVertexAttrib4Nsv(p0, p1));
    }

    public static void nglVertexAttrib4Niv(int p0, long p1) {
        runService("nglVertexAttrib4Niv", () -> GlCoreFunctions.nglVertexAttrib4Niv(p0, p1));
    }

    public static void glVertexAttrib4Niv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttrib4Niv", () -> GlCoreFunctions.glVertexAttrib4Niv(p0, p1));
    }

    public static void nglVertexAttrib4Nubv(int p0, long p1) {
        runService("nglVertexAttrib4Nubv", () -> GlCoreFunctions.nglVertexAttrib4Nubv(p0, p1));
    }

    public static void glVertexAttrib4Nubv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttrib4Nubv", () -> GlCoreFunctions.glVertexAttrib4Nubv(p0, p1));
    }

    public static void nglVertexAttrib4Nusv(int p0, long p1) {
        runService("nglVertexAttrib4Nusv", () -> GlCoreFunctions.nglVertexAttrib4Nusv(p0, p1));
    }

    public static void glVertexAttrib4Nusv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttrib4Nusv", () -> GlCoreFunctions.glVertexAttrib4Nusv(p0, p1));
    }

    public static void nglVertexAttrib4Nuiv(int p0, long p1) {
        runService("nglVertexAttrib4Nuiv", () -> GlCoreFunctions.nglVertexAttrib4Nuiv(p0, p1));
    }

    public static void glVertexAttrib4Nuiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttrib4Nuiv", () -> GlCoreFunctions.glVertexAttrib4Nuiv(p0, p1));
    }

    public static void nglGetVertexAttribiv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribiv", () -> GlCoreFunctions.nglGetVertexAttribiv(p0, p1, p2));
    }

    public static void glGetVertexAttribiv(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetVertexAttribiv", () -> GlCoreFunctions.glGetVertexAttribiv(p0, p1, p2));
    }

    public static int glGetVertexAttribi(int p0, int p1) {
        return callService("glGetVertexAttribi", () -> GlCoreFunctions.glGetVertexAttribi(p0, p1));
    }

    public static void nglGetVertexAttribfv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribfv", () -> GlCoreFunctions.nglGetVertexAttribfv(p0, p1, p2));
    }

    public static void glGetVertexAttribfv(int p0, int p1, java.nio.FloatBuffer p2) {
        runService("glGetVertexAttribfv", () -> GlCoreFunctions.glGetVertexAttribfv(p0, p1, p2));
    }

    public static void nglGetVertexAttribdv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribdv", () -> GlCoreFunctions.nglGetVertexAttribdv(p0, p1, p2));
    }

    public static void glGetVertexAttribdv(int p0, int p1, java.nio.DoubleBuffer p2) {
        runService("glGetVertexAttribdv", () -> GlCoreFunctions.glGetVertexAttribdv(p0, p1, p2));
    }

    public static void nglGetVertexAttribPointerv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribPointerv", () -> GlCoreFunctions.nglGetVertexAttribPointerv(p0, p1, p2));
    }

    public static void glGetVertexAttribPointerv(int p0, int p1, org.lwjgl.PointerBuffer p2) {
        runService("glGetVertexAttribPointerv", () -> GlCoreFunctions.glGetVertexAttribPointerv(p0, p1, p2));
    }

    public static long glGetVertexAttribPointer(int p0, int p1) {
        return callService("glGetVertexAttribPointer", () -> GlCoreFunctions.glGetVertexAttribPointer(p0, p1));
    }

    public static void glVertexAttrib1fv(int p0, float[] p1) {
        runService("glVertexAttrib1fv", () -> GlCoreFunctions.glVertexAttrib1fv(p0, p1));
    }

    public static void glVertexAttrib1sv(int p0, short[] p1) {
        runService("glVertexAttrib1sv", () -> GlCoreFunctions.glVertexAttrib1sv(p0, p1));
    }

    public static void glVertexAttrib1dv(int p0, double[] p1) {
        runService("glVertexAttrib1dv", () -> GlCoreFunctions.glVertexAttrib1dv(p0, p1));
    }

    public static void glVertexAttrib2fv(int p0, float[] p1) {
        runService("glVertexAttrib2fv", () -> GlCoreFunctions.glVertexAttrib2fv(p0, p1));
    }

    public static void glVertexAttrib2sv(int p0, short[] p1) {
        runService("glVertexAttrib2sv", () -> GlCoreFunctions.glVertexAttrib2sv(p0, p1));
    }

    public static void glVertexAttrib2dv(int p0, double[] p1) {
        runService("glVertexAttrib2dv", () -> GlCoreFunctions.glVertexAttrib2dv(p0, p1));
    }

    public static void glVertexAttrib3fv(int p0, float[] p1) {
        runService("glVertexAttrib3fv", () -> GlCoreFunctions.glVertexAttrib3fv(p0, p1));
    }

    public static void glVertexAttrib3sv(int p0, short[] p1) {
        runService("glVertexAttrib3sv", () -> GlCoreFunctions.glVertexAttrib3sv(p0, p1));
    }

    public static void glVertexAttrib3dv(int p0, double[] p1) {
        runService("glVertexAttrib3dv", () -> GlCoreFunctions.glVertexAttrib3dv(p0, p1));
    }

    public static void glVertexAttrib4fv(int p0, float[] p1) {
        runService("glVertexAttrib4fv", () -> GlCoreFunctions.glVertexAttrib4fv(p0, p1));
    }

    public static void glVertexAttrib4sv(int p0, short[] p1) {
        runService("glVertexAttrib4sv", () -> GlCoreFunctions.glVertexAttrib4sv(p0, p1));
    }

    public static void glVertexAttrib4dv(int p0, double[] p1) {
        runService("glVertexAttrib4dv", () -> GlCoreFunctions.glVertexAttrib4dv(p0, p1));
    }

    public static void glVertexAttrib4iv(int p0, int[] p1) {
        runService("glVertexAttrib4iv", () -> GlCoreFunctions.glVertexAttrib4iv(p0, p1));
    }

    public static void glVertexAttrib4usv(int p0, short[] p1) {
        runService("glVertexAttrib4usv", () -> GlCoreFunctions.glVertexAttrib4usv(p0, p1));
    }

    public static void glVertexAttrib4uiv(int p0, int[] p1) {
        runService("glVertexAttrib4uiv", () -> GlCoreFunctions.glVertexAttrib4uiv(p0, p1));
    }

    public static void glVertexAttrib4Nsv(int p0, short[] p1) {
        runService("glVertexAttrib4Nsv", () -> GlCoreFunctions.glVertexAttrib4Nsv(p0, p1));
    }

    public static void glVertexAttrib4Niv(int p0, int[] p1) {
        runService("glVertexAttrib4Niv", () -> GlCoreFunctions.glVertexAttrib4Niv(p0, p1));
    }

    public static void glVertexAttrib4Nusv(int p0, short[] p1) {
        runService("glVertexAttrib4Nusv", () -> GlCoreFunctions.glVertexAttrib4Nusv(p0, p1));
    }

    public static void glVertexAttrib4Nuiv(int p0, int[] p1) {
        runService("glVertexAttrib4Nuiv", () -> GlCoreFunctions.glVertexAttrib4Nuiv(p0, p1));
    }

    public static void glGetVertexAttribiv(int p0, int p1, int[] p2) {
        runService("glGetVertexAttribiv", () -> GlCoreFunctions.glGetVertexAttribiv(p0, p1, p2));
    }

    public static void glGetVertexAttribfv(int p0, int p1, float[] p2) {
        runService("glGetVertexAttribfv", () -> GlCoreFunctions.glGetVertexAttribfv(p0, p1, p2));
    }

    public static void glGetVertexAttribdv(int p0, int p1, double[] p2) {
        runService("glGetVertexAttribdv", () -> GlCoreFunctions.glGetVertexAttribdv(p0, p1, p2));
    }

    public static void glVertexAttribI1i(int p0, int p1) {
        runService("glVertexAttribI1i", () -> GlCoreFunctions.glVertexAttribI1i(p0, p1));
    }

    public static void glVertexAttribI2i(int p0, int p1, int p2) {
        runService("glVertexAttribI2i", () -> GlCoreFunctions.glVertexAttribI2i(p0, p1, p2));
    }

    public static void glVertexAttribI3i(int p0, int p1, int p2, int p3) {
        runService("glVertexAttribI3i", () -> GlCoreFunctions.glVertexAttribI3i(p0, p1, p2, p3));
    }

    public static void glVertexAttribI4i(int p0, int p1, int p2, int p3, int p4) {
        runService("glVertexAttribI4i", () -> GlCoreFunctions.glVertexAttribI4i(p0, p1, p2, p3, p4));
    }

    public static void glVertexAttribI1ui(int p0, int p1) {
        runService("glVertexAttribI1ui", () -> GlCoreFunctions.glVertexAttribI1ui(p0, p1));
    }

    public static void glVertexAttribI2ui(int p0, int p1, int p2) {
        runService("glVertexAttribI2ui", () -> GlCoreFunctions.glVertexAttribI2ui(p0, p1, p2));
    }

    public static void glVertexAttribI3ui(int p0, int p1, int p2, int p3) {
        runService("glVertexAttribI3ui", () -> GlCoreFunctions.glVertexAttribI3ui(p0, p1, p2, p3));
    }

    public static void glVertexAttribI4ui(int p0, int p1, int p2, int p3, int p4) {
        runService("glVertexAttribI4ui", () -> GlCoreFunctions.glVertexAttribI4ui(p0, p1, p2, p3, p4));
    }

    public static void nglVertexAttribI1iv(int p0, long p1) {
        runService("nglVertexAttribI1iv", () -> GlCoreFunctions.nglVertexAttribI1iv(p0, p1));
    }

    public static void glVertexAttribI1iv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI1iv", () -> GlCoreFunctions.glVertexAttribI1iv(p0, p1));
    }

    public static void nglVertexAttribI2iv(int p0, long p1) {
        runService("nglVertexAttribI2iv", () -> GlCoreFunctions.nglVertexAttribI2iv(p0, p1));
    }

    public static void glVertexAttribI2iv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI2iv", () -> GlCoreFunctions.glVertexAttribI2iv(p0, p1));
    }

    public static void nglVertexAttribI3iv(int p0, long p1) {
        runService("nglVertexAttribI3iv", () -> GlCoreFunctions.nglVertexAttribI3iv(p0, p1));
    }

    public static void glVertexAttribI3iv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI3iv", () -> GlCoreFunctions.glVertexAttribI3iv(p0, p1));
    }

    public static void nglVertexAttribI4iv(int p0, long p1) {
        runService("nglVertexAttribI4iv", () -> GlCoreFunctions.nglVertexAttribI4iv(p0, p1));
    }

    public static void glVertexAttribI4iv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI4iv", () -> GlCoreFunctions.glVertexAttribI4iv(p0, p1));
    }

    public static void nglVertexAttribI1uiv(int p0, long p1) {
        runService("nglVertexAttribI1uiv", () -> GlCoreFunctions.nglVertexAttribI1uiv(p0, p1));
    }

    public static void glVertexAttribI1uiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI1uiv", () -> GlCoreFunctions.glVertexAttribI1uiv(p0, p1));
    }

    public static void nglVertexAttribI2uiv(int p0, long p1) {
        runService("nglVertexAttribI2uiv", () -> GlCoreFunctions.nglVertexAttribI2uiv(p0, p1));
    }

    public static void glVertexAttribI2uiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI2uiv", () -> GlCoreFunctions.glVertexAttribI2uiv(p0, p1));
    }

    public static void nglVertexAttribI3uiv(int p0, long p1) {
        runService("nglVertexAttribI3uiv", () -> GlCoreFunctions.nglVertexAttribI3uiv(p0, p1));
    }

    public static void glVertexAttribI3uiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI3uiv", () -> GlCoreFunctions.glVertexAttribI3uiv(p0, p1));
    }

    public static void nglVertexAttribI4uiv(int p0, long p1) {
        runService("nglVertexAttribI4uiv", () -> GlCoreFunctions.nglVertexAttribI4uiv(p0, p1));
    }

    public static void glVertexAttribI4uiv(int p0, java.nio.IntBuffer p1) {
        runService("glVertexAttribI4uiv", () -> GlCoreFunctions.glVertexAttribI4uiv(p0, p1));
    }

    public static void nglVertexAttribI4bv(int p0, long p1) {
        runService("nglVertexAttribI4bv", () -> GlCoreFunctions.nglVertexAttribI4bv(p0, p1));
    }

    public static void glVertexAttribI4bv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttribI4bv", () -> GlCoreFunctions.glVertexAttribI4bv(p0, p1));
    }

    public static void nglVertexAttribI4sv(int p0, long p1) {
        runService("nglVertexAttribI4sv", () -> GlCoreFunctions.nglVertexAttribI4sv(p0, p1));
    }

    public static void glVertexAttribI4sv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttribI4sv", () -> GlCoreFunctions.glVertexAttribI4sv(p0, p1));
    }

    public static void nglVertexAttribI4ubv(int p0, long p1) {
        runService("nglVertexAttribI4ubv", () -> GlCoreFunctions.nglVertexAttribI4ubv(p0, p1));
    }

    public static void glVertexAttribI4ubv(int p0, java.nio.ByteBuffer p1) {
        runService("glVertexAttribI4ubv", () -> GlCoreFunctions.glVertexAttribI4ubv(p0, p1));
    }

    public static void nglVertexAttribI4usv(int p0, long p1) {
        runService("nglVertexAttribI4usv", () -> GlCoreFunctions.nglVertexAttribI4usv(p0, p1));
    }

    public static void glVertexAttribI4usv(int p0, java.nio.ShortBuffer p1) {
        runService("glVertexAttribI4usv", () -> GlCoreFunctions.glVertexAttribI4usv(p0, p1));
    }

    public static void nglGetVertexAttribIiv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribIiv", () -> GlCoreFunctions.nglGetVertexAttribIiv(p0, p1, p2));
    }

    public static void glGetVertexAttribIiv(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetVertexAttribIiv", () -> GlCoreFunctions.glGetVertexAttribIiv(p0, p1, p2));
    }

    public static int glGetVertexAttribIi(int p0, int p1) {
        return callService("glGetVertexAttribIi", () -> GlCoreFunctions.glGetVertexAttribIi(p0, p1));
    }

    public static void nglGetVertexAttribIuiv(int p0, int p1, long p2) {
        runService("nglGetVertexAttribIuiv", () -> GlCoreFunctions.nglGetVertexAttribIuiv(p0, p1, p2));
    }

    public static void glGetVertexAttribIuiv(int p0, int p1, java.nio.IntBuffer p2) {
        runService("glGetVertexAttribIuiv", () -> GlCoreFunctions.glGetVertexAttribIuiv(p0, p1, p2));
    }

    public static int glGetVertexAttribIui(int p0, int p1) {
        return callService("glGetVertexAttribIui", () -> GlCoreFunctions.glGetVertexAttribIui(p0, p1));
    }

    public static void glVertexAttribI1iv(int p0, int[] p1) {
        runService("glVertexAttribI1iv", () -> GlCoreFunctions.glVertexAttribI1iv(p0, p1));
    }

    public static void glVertexAttribI2iv(int p0, int[] p1) {
        runService("glVertexAttribI2iv", () -> GlCoreFunctions.glVertexAttribI2iv(p0, p1));
    }

    public static void glVertexAttribI3iv(int p0, int[] p1) {
        runService("glVertexAttribI3iv", () -> GlCoreFunctions.glVertexAttribI3iv(p0, p1));
    }

    public static void glVertexAttribI4iv(int p0, int[] p1) {
        runService("glVertexAttribI4iv", () -> GlCoreFunctions.glVertexAttribI4iv(p0, p1));
    }

    public static void glVertexAttribI1uiv(int p0, int[] p1) {
        runService("glVertexAttribI1uiv", () -> GlCoreFunctions.glVertexAttribI1uiv(p0, p1));
    }

    public static void glVertexAttribI2uiv(int p0, int[] p1) {
        runService("glVertexAttribI2uiv", () -> GlCoreFunctions.glVertexAttribI2uiv(p0, p1));
    }

    public static void glVertexAttribI3uiv(int p0, int[] p1) {
        runService("glVertexAttribI3uiv", () -> GlCoreFunctions.glVertexAttribI3uiv(p0, p1));
    }

    public static void glVertexAttribI4uiv(int p0, int[] p1) {
        runService("glVertexAttribI4uiv", () -> GlCoreFunctions.glVertexAttribI4uiv(p0, p1));
    }

    public static void glVertexAttribI4sv(int p0, short[] p1) {
        runService("glVertexAttribI4sv", () -> GlCoreFunctions.glVertexAttribI4sv(p0, p1));
    }

    public static void glVertexAttribI4usv(int p0, short[] p1) {
        runService("glVertexAttribI4usv", () -> GlCoreFunctions.glVertexAttribI4usv(p0, p1));
    }

    public static void glGetVertexAttribIiv(int p0, int p1, int[] p2) {
        runService("glGetVertexAttribIiv", () -> GlCoreFunctions.glGetVertexAttribIiv(p0, p1, p2));
    }

    public static void glGetVertexAttribIuiv(int p0, int p1, int[] p2) {
        runService("glGetVertexAttribIuiv", () -> GlCoreFunctions.glGetVertexAttribIuiv(p0, p1, p2));
    }

    public static void glVertexAttribP1ui(int p0, int p1, boolean p2, int p3) {
        runService("glVertexAttribP1ui", () -> GlCoreFunctions.glVertexAttribP1ui(p0, p1, p2, p3));
    }

    public static void glVertexAttribP2ui(int p0, int p1, boolean p2, int p3) {
        runService("glVertexAttribP2ui", () -> GlCoreFunctions.glVertexAttribP2ui(p0, p1, p2, p3));
    }

    public static void glVertexAttribP3ui(int p0, int p1, boolean p2, int p3) {
        runService("glVertexAttribP3ui", () -> GlCoreFunctions.glVertexAttribP3ui(p0, p1, p2, p3));
    }

    public static void glVertexAttribP4ui(int p0, int p1, boolean p2, int p3) {
        runService("glVertexAttribP4ui", () -> GlCoreFunctions.glVertexAttribP4ui(p0, p1, p2, p3));
    }

    public static void nglVertexAttribP1uiv(int p0, int p1, boolean p2, long p3) {
        runService("nglVertexAttribP1uiv", () -> GlCoreFunctions.nglVertexAttribP1uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) {
        runService("glVertexAttribP1uiv", () -> GlCoreFunctions.glVertexAttribP1uiv(p0, p1, p2, p3));
    }

    public static void nglVertexAttribP2uiv(int p0, int p1, boolean p2, long p3) {
        runService("nglVertexAttribP2uiv", () -> GlCoreFunctions.nglVertexAttribP2uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) {
        runService("glVertexAttribP2uiv", () -> GlCoreFunctions.glVertexAttribP2uiv(p0, p1, p2, p3));
    }

    public static void nglVertexAttribP3uiv(int p0, int p1, boolean p2, long p3) {
        runService("nglVertexAttribP3uiv", () -> GlCoreFunctions.nglVertexAttribP3uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) {
        runService("glVertexAttribP3uiv", () -> GlCoreFunctions.glVertexAttribP3uiv(p0, p1, p2, p3));
    }

    public static void nglVertexAttribP4uiv(int p0, int p1, boolean p2, long p3) {
        runService("nglVertexAttribP4uiv", () -> GlCoreFunctions.nglVertexAttribP4uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, java.nio.IntBuffer p3) {
        runService("glVertexAttribP4uiv", () -> GlCoreFunctions.glVertexAttribP4uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP1uiv(int p0, int p1, boolean p2, int[] p3) {
        runService("glVertexAttribP1uiv", () -> GlCoreFunctions.glVertexAttribP1uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP2uiv(int p0, int p1, boolean p2, int[] p3) {
        runService("glVertexAttribP2uiv", () -> GlCoreFunctions.glVertexAttribP2uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP3uiv(int p0, int p1, boolean p2, int[] p3) {
        runService("glVertexAttribP3uiv", () -> GlCoreFunctions.glVertexAttribP3uiv(p0, p1, p2, p3));
    }

    public static void glVertexAttribP4uiv(int p0, int p1, boolean p2, int[] p3) {
        runService("glVertexAttribP4uiv", () -> GlCoreFunctions.glVertexAttribP4uiv(p0, p1, p2, p3));
    }

    public static int glGenVertexArrays() {
        return callService("glGenVertexArrays", () -> GlCoreFunctions.glGenVertexArrays());
    }

    public static void glGenVertexArrays(java.nio.IntBuffer arrays) {
        runService("glGenVertexArrays", () -> GlCoreFunctions.glGenVertexArrays(arrays));
    }

    public static void nglGenVertexArrays(int count, long arrays) {
        runService("nglGenVertexArrays", () -> GlCoreFunctions.nglGenVertexArrays(count, arrays));
    }

    public static void glBindVertexArray(int array) {
        runService("glBindVertexArray", () -> GlCoreFunctions.glBindVertexArray(array));
    }

    public static boolean glIsVertexArray(int array) {
        return callService("glIsVertexArray", () -> GlCoreFunctions.glIsVertexArray(array));
    }

    public static void glDeleteVertexArrays(int array) {
        runService("glDeleteVertexArrays", () -> GlCoreFunctions.glDeleteVertexArrays(array));
    }

    public static void glDeleteVertexArrays(java.nio.IntBuffer arrays) {
        runService("glDeleteVertexArrays", () -> GlCoreFunctions.glDeleteVertexArrays(arrays));
    }

    public static void nglDeleteVertexArrays(int count, long arrays) {
        runService("nglDeleteVertexArrays", () -> GlCoreFunctions.nglDeleteVertexArrays(count, arrays));
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        runService("glVertexAttribPointer", () -> GlCoreFunctions.glVertexAttribPointer(index, size, type, normalized, stride, offset));
    }

    public static void nglVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, long offset) {
        runService("nglVertexAttribPointer", () -> GlCoreFunctions.nglVertexAttribPointer(index, size, type, normalized, stride, offset));
    }

    public static void glVertexAttribIPointer(int index, int size, int type, int stride, long offset) {
        runService("glVertexAttribIPointer", () -> GlCoreFunctions.glVertexAttribIPointer(index, size, type, stride, offset));
    }

    public static void nglVertexAttribIPointer(int index, int size, int type, int stride, long offset) {
        runService("nglVertexAttribIPointer", () -> GlCoreFunctions.nglVertexAttribIPointer(index, size, type, stride, offset));
    }

    public static void glEnableVertexAttribArray(int index) {
        runService("glEnableVertexAttribArray", () -> GlCoreFunctions.glEnableVertexAttribArray(index));
    }

    public static void glDisableVertexAttribArray(int index) {
        runService("glDisableVertexAttribArray", () -> GlCoreFunctions.glDisableVertexAttribArray(index));
    }

    public static void glVertexAttribDivisor(int index, int divisor) {
        runService("glVertexAttribDivisor", () -> GlCoreFunctions.glVertexAttribDivisor(index, divisor));
    }

    public static void glVertexBindingDivisor(int bindingindex, int divisor) {
        runService("glVertexBindingDivisor", () -> GlCoreFunctions.glVertexBindingDivisor(bindingindex, divisor));
    }

    public static void glDrawArrays(int mode, int first, int count) {
        runService("glDrawArrays", () -> GlCoreFunctions.glDrawArrays(mode, first, count));
    }

    public static void glDrawArraysInstanced(int mode, int first, int count, int instances) {
        runService("glDrawArraysInstanced", () -> GlCoreFunctions.glDrawArraysInstanced(mode, first, count, instances));
    }

    public static void glDrawElements(int mode, int count, int type, long indices) {
        runService("glDrawElements", () -> GlCoreFunctions.glDrawElements(mode, count, type, indices));
    }

    public static void nglDrawElements(int mode, int count, int type, long indices) {
        runService("nglDrawElements", () -> GlCoreFunctions.nglDrawElements(mode, count, type, indices));
    }

    public static void glDrawElementsInstanced(int mode, int count, int type, long indices, int instances) {
        runService("glDrawElementsInstanced", () -> GlCoreFunctions.glDrawElementsInstanced(mode, count, type, indices, instances));
    }

    public static void nglDrawElementsInstanced(int mode, int count, int type, long indices, int instances) {
        runService("nglDrawElementsInstanced", () -> GlCoreFunctions.nglDrawElementsInstanced(mode, count, type, indices, instances));
    }

    public static void glDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) {
        runService("glDrawElementsBaseVertex", () -> GlCoreFunctions.glDrawElementsBaseVertex(mode, count, type, indices, baseVertex));
    }

    public static void nglDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) {
        runService("nglDrawElementsBaseVertex", () -> GlCoreFunctions.nglDrawElementsBaseVertex(mode, count, type, indices, baseVertex));
    }

    public static void glDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) {
        runService("glDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.glDrawElementsInstancedBaseVertex(mode, count, type, indices, instances, baseVertex));
    }

    public static void nglDrawElementsInstancedBaseVertex(int mode, int count, int type, long indices, int instances, int baseVertex) {
        runService("nglDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.nglDrawElementsInstancedBaseVertex(mode, count, type, indices, instances, baseVertex));
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.ByteBuffer data) {
        runService("glVertexAttribPointer", () -> GlCoreFunctions.glVertexAttribPointer(index, size, type, normalized, stride, data));
    }

    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.ByteBuffer data) {
        runService("glVertexAttribIPointer", () -> GlCoreFunctions.glVertexAttribIPointer(index, size, type, stride, data));
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.ShortBuffer data) {
        runService("glVertexAttribPointer", () -> GlCoreFunctions.glVertexAttribPointer(index, size, type, normalized, stride, data));
    }

    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.ShortBuffer data) {
        runService("glVertexAttribIPointer", () -> GlCoreFunctions.glVertexAttribIPointer(index, size, type, stride, data));
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.IntBuffer data) {
        runService("glVertexAttribPointer", () -> GlCoreFunctions.glVertexAttribPointer(index, size, type, normalized, stride, data));
    }

    public static void glVertexAttribIPointer(int index, int size, int type, int stride, java.nio.IntBuffer data) {
        runService("glVertexAttribIPointer", () -> GlCoreFunctions.glVertexAttribIPointer(index, size, type, stride, data));
    }

    public static void glVertexAttribPointer(int index, int size, int type, boolean normalized, int stride, java.nio.FloatBuffer data) {
        runService("glVertexAttribPointer", () -> GlCoreFunctions.glVertexAttribPointer(index, size, type, normalized, stride, data));
    }

    public static void glDrawElements(int mode, int type, java.nio.ByteBuffer indices) {
        runService("glDrawElements", () -> GlCoreFunctions.glDrawElements(mode, type, indices));
    }

    public static void glDrawElements(int mode, java.nio.ByteBuffer indices) {
        runService("glDrawElements", () -> GlCoreFunctions.glDrawElements(mode, indices));
    }

    public static void glDrawElements(int mode, java.nio.ShortBuffer indices) {
        runService("glDrawElements", () -> GlCoreFunctions.glDrawElements(mode, indices));
    }

    public static void glDrawElements(int mode, java.nio.IntBuffer indices) {
        runService("glDrawElements", () -> GlCoreFunctions.glDrawElements(mode, indices));
    }

    public static void glDrawElementsInstanced(int mode, int type, java.nio.ByteBuffer indices, int instances) {
        runService("glDrawElementsInstanced", () -> GlCoreFunctions.glDrawElementsInstanced(mode, type, indices, instances));
    }

    public static void glDrawElementsInstanced(int mode, java.nio.ByteBuffer indices, int instances) {
        runService("glDrawElementsInstanced", () -> GlCoreFunctions.glDrawElementsInstanced(mode, indices, instances));
    }

    public static void glDrawElementsInstanced(int mode, java.nio.ShortBuffer indices, int instances) {
        runService("glDrawElementsInstanced", () -> GlCoreFunctions.glDrawElementsInstanced(mode, indices, instances));
    }

    public static void glDrawElementsInstanced(int mode, java.nio.IntBuffer indices, int instances) {
        runService("glDrawElementsInstanced", () -> GlCoreFunctions.glDrawElementsInstanced(mode, indices, instances));
    }

    public static void glDrawElementsBaseVertex(int mode, int type, java.nio.ByteBuffer indices, int baseVertex) {
        runService("glDrawElementsBaseVertex", () -> GlCoreFunctions.glDrawElementsBaseVertex(mode, type, indices, baseVertex));
    }

    public static void glDrawElementsBaseVertex(int mode, java.nio.ByteBuffer indices, int baseVertex) {
        runService("glDrawElementsBaseVertex", () -> GlCoreFunctions.glDrawElementsBaseVertex(mode, indices, baseVertex));
    }

    public static void glDrawElementsBaseVertex(int mode, java.nio.ShortBuffer indices, int baseVertex) {
        runService("glDrawElementsBaseVertex", () -> GlCoreFunctions.glDrawElementsBaseVertex(mode, indices, baseVertex));
    }

    public static void glDrawElementsBaseVertex(int mode, java.nio.IntBuffer indices, int baseVertex) {
        runService("glDrawElementsBaseVertex", () -> GlCoreFunctions.glDrawElementsBaseVertex(mode, indices, baseVertex));
    }

    public static void glDrawElementsInstancedBaseVertex(int mode, int type, java.nio.ByteBuffer indices, int instances, int baseVertex) {
        runService("glDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.glDrawElementsInstancedBaseVertex(mode, type, indices, instances, baseVertex));
    }

    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.ByteBuffer indices, int instances, int baseVertex) {
        runService("glDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.glDrawElementsInstancedBaseVertex(mode, indices, instances, baseVertex));
    }

    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.ShortBuffer indices, int instances, int baseVertex) {
        runService("glDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.glDrawElementsInstancedBaseVertex(mode, indices, instances, baseVertex));
    }

    public static void glDrawElementsInstancedBaseVertex(int mode, java.nio.IntBuffer indices, int instances, int baseVertex) {
        runService("glDrawElementsInstancedBaseVertex", () -> GlCoreFunctions.glDrawElementsInstancedBaseVertex(mode, indices, instances, baseVertex));
    }

    public static void glDrawRangeElements(int mode, int start, int end, int count, int type, long indices) {
        runService("glDrawRangeElements", () -> GlCoreFunctions.glDrawRangeElements(mode, start, end, count, type, indices));
    }

    public static void nglDrawRangeElements(int mode, int start, int end, int count, int type, long indices) {
        runService("nglDrawRangeElements", () -> GlCoreFunctions.nglDrawRangeElements(mode, start, end, count, type, indices));
    }

    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) {
        runService("glDrawRangeElementsBaseVertex", () -> GlCoreFunctions.glDrawRangeElementsBaseVertex(mode, start, end, count, type, indices, baseVertex));
    }

    public static void nglDrawRangeElementsBaseVertex(int mode, int start, int end, int count, int type, long indices, int baseVertex) {
        runService("nglDrawRangeElementsBaseVertex", () -> GlCoreFunctions.nglDrawRangeElementsBaseVertex(mode, start, end, count, type, indices, baseVertex));
    }

    public static void glDrawRangeElements(int mode, int start, int end, int type, java.nio.ByteBuffer indices) {
        runService("glDrawRangeElements", () -> GlCoreFunctions.glDrawRangeElements(mode, start, end, type, indices));
    }

    public static void glDrawRangeElements(int mode, int start, int end, java.nio.ByteBuffer indices) {
        runService("glDrawRangeElements", () -> GlCoreFunctions.glDrawRangeElements(mode, start, end, indices));
    }

    public static void glDrawRangeElements(int mode, int start, int end, java.nio.ShortBuffer indices) {
        runService("glDrawRangeElements", () -> GlCoreFunctions.glDrawRangeElements(mode, start, end, indices));
    }

    public static void glDrawRangeElements(int mode, int start, int end, java.nio.IntBuffer indices) {
        runService("glDrawRangeElements", () -> GlCoreFunctions.glDrawRangeElements(mode, start, end, indices));
    }

    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, int type, java.nio.ByteBuffer indices, int baseVertex) {
        runService("glDrawRangeElementsBaseVertex", () -> GlCoreFunctions.glDrawRangeElementsBaseVertex(mode, start, end, type, indices, baseVertex));
    }

    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.ByteBuffer indices, int baseVertex) {
        runService("glDrawRangeElementsBaseVertex", () -> GlCoreFunctions.glDrawRangeElementsBaseVertex(mode, start, end, indices, baseVertex));
    }

    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.ShortBuffer indices, int baseVertex) {
        runService("glDrawRangeElementsBaseVertex", () -> GlCoreFunctions.glDrawRangeElementsBaseVertex(mode, start, end, indices, baseVertex));
    }

    public static void glDrawRangeElementsBaseVertex(int mode, int start, int end, java.nio.IntBuffer indices, int baseVertex) {
        runService("glDrawRangeElementsBaseVertex", () -> GlCoreFunctions.glDrawRangeElementsBaseVertex(mode, start, end, indices, baseVertex));
    }

    public static void glMultiDrawArrays(int mode, java.nio.IntBuffer first, java.nio.IntBuffer count) {
        runService("glMultiDrawArrays", () -> GlCoreFunctions.glMultiDrawArrays(mode, first, count));
    }

    public static void glMultiDrawArrays(int mode, int[] first, int[] count) {
        runService("glMultiDrawArrays", () -> GlCoreFunctions.glMultiDrawArrays(mode, first, count));
    }

    public static void nglMultiDrawArrays(int mode, long first, long count, int drawcount) {
        runService("nglMultiDrawArrays", () -> GlCoreFunctions.nglMultiDrawArrays(mode, first, count, drawcount));
    }

    public static void glMultiDrawElements(int mode, java.nio.IntBuffer count, int type, org.lwjgl.PointerBuffer indices) {
        runService("glMultiDrawElements", () -> GlCoreFunctions.glMultiDrawElements(mode, count, type, indices));
    }

    public static void glMultiDrawElements(int mode, int[] count, int type, org.lwjgl.PointerBuffer indices) {
        runService("glMultiDrawElements", () -> GlCoreFunctions.glMultiDrawElements(mode, count, type, indices));
    }

    public static void nglMultiDrawElements(int mode, long count, int type, long indices, int drawcount) {
        runService("nglMultiDrawElements", () -> GlCoreFunctions.nglMultiDrawElements(mode, count, type, indices, drawcount));
    }

    public static void glMultiDrawElementsBaseVertex(int mode, java.nio.IntBuffer count, int type, org.lwjgl.PointerBuffer indices, java.nio.IntBuffer basevertex) {
        runService("glMultiDrawElementsBaseVertex", () -> GlCoreFunctions.glMultiDrawElementsBaseVertex(mode, count, type, indices, basevertex));
    }

    public static void glMultiDrawElementsBaseVertex(int mode, int[] count, int type, org.lwjgl.PointerBuffer indices, int[] basevertex) {
        runService("glMultiDrawElementsBaseVertex", () -> GlCoreFunctions.glMultiDrawElementsBaseVertex(mode, count, type, indices, basevertex));
    }

    public static void nglMultiDrawElementsBaseVertex(int mode, long count, int type, long indices, int drawcount, long basevertex) {
        runService("nglMultiDrawElementsBaseVertex", () -> GlCoreFunctions.nglMultiDrawElementsBaseVertex(mode, count, type, indices, drawcount, basevertex));
    }

    public static void glPointParameterf(int pname, float param) {
        runService("glPointParameterf", () -> GlCoreFunctions.glPointParameterf(pname, param));
    }

    public static void glPointParameteri(int pname, int param) {
        runService("glPointParameteri", () -> GlCoreFunctions.glPointParameteri(pname, param));
    }

    public static void glPointParameterfv(int pname, java.nio.FloatBuffer params) {
        runService("glPointParameterfv", () -> GlCoreFunctions.glPointParameterfv(pname, params));
    }

    public static void glPointParameterfv(int pname, float[] params) {
        runService("glPointParameterfv", () -> GlCoreFunctions.glPointParameterfv(pname, params));
    }

    public static void nglPointParameterfv(int pname, long params) {
        runService("nglPointParameterfv", () -> GlCoreFunctions.nglPointParameterfv(pname, params));
    }

    public static void glPointParameteriv(int pname, java.nio.IntBuffer params) {
        runService("glPointParameteriv", () -> GlCoreFunctions.glPointParameteriv(pname, params));
    }

    public static void glPointParameteriv(int pname, int[] params) {
        runService("glPointParameteriv", () -> GlCoreFunctions.glPointParameteriv(pname, params));
    }

    public static void nglPointParameteriv(int pname, long params) {
        runService("nglPointParameteriv", () -> GlCoreFunctions.nglPointParameteriv(pname, params));
    }

    public static void glGetMultisamplefv(int pname, int index, java.nio.FloatBuffer val) {
        runService("glGetMultisamplefv", () -> GlCoreFunctions.glGetMultisamplefv(pname, index, val));
    }

    public static void glGetMultisamplefv(int pname, int index, float[] val) {
        runService("glGetMultisamplefv", () -> GlCoreFunctions.glGetMultisamplefv(pname, index, val));
    }

    public static void nglGetMultisamplefv(int pname, int index, long val) {
        runService("nglGetMultisamplefv", () -> GlCoreFunctions.nglGetMultisamplefv(pname, index, val));
    }

    public static float glGetMultisamplef(int pname, int index) {
        return callService("glGetMultisamplef", () -> GlCoreFunctions.glGetMultisamplef(pname, index));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void nglReadPixels(int x, int y, int width, int height, int format, int type, long pixels) {
        runService("nglReadPixels", () -> GlCoreFunctions.nglReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.IntBuffer pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, java.nio.ShortBuffer pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, int[] pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, short[] pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, float[] pixels) {
        runService("glReadPixels", () -> GlCoreFunctions.glReadPixels(x, y, width, height, format, type, pixels));
    }

    public static int glGenQueries() {
        return callService("glGenQueries", () -> GlCoreFunctions.glGenQueries());
    }

    public static void glGenQueries(java.nio.IntBuffer ids) {
        runService("glGenQueries", () -> GlCoreFunctions.glGenQueries(ids));
    }

    public static void glGenQueries(int[] ids) {
        runService("glGenQueries", () -> GlCoreFunctions.glGenQueries(ids));
    }

    public static void nglGenQueries(int n, long ids) {
        runService("nglGenQueries", () -> GlCoreFunctions.nglGenQueries(n, ids));
    }

    public static void glDeleteQueries(int id) {
        runService("glDeleteQueries", () -> GlCoreFunctions.glDeleteQueries(id));
    }

    public static void glDeleteQueries(java.nio.IntBuffer ids) {
        runService("glDeleteQueries", () -> GlCoreFunctions.glDeleteQueries(ids));
    }

    public static void glDeleteQueries(int[] ids) {
        runService("glDeleteQueries", () -> GlCoreFunctions.glDeleteQueries(ids));
    }

    public static void nglDeleteQueries(int n, long ids) {
        runService("nglDeleteQueries", () -> GlCoreFunctions.nglDeleteQueries(n, ids));
    }

    public static boolean glIsQuery(int id) {
        return callService("glIsQuery", () -> GlCoreFunctions.glIsQuery(id));
    }

    public static void glBeginQuery(int target, int id) {
        runService("glBeginQuery", () -> GlCoreFunctions.glBeginQuery(target, id));
    }

    public static void glEndQuery(int target) {
        runService("glEndQuery", () -> GlCoreFunctions.glEndQuery(target));
    }

    public static void glQueryCounter(int id, int target) {
        runService("glQueryCounter", () -> GlCoreFunctions.glQueryCounter(id, target));
    }

    public static int glGetQueryi(int target, int pname) {
        return callService("glGetQueryi", () -> GlCoreFunctions.glGetQueryi(target, pname));
    }

    public static void glGetQueryiv(int target, int pname, java.nio.IntBuffer params) {
        runService("glGetQueryiv", () -> GlCoreFunctions.glGetQueryiv(target, pname, params));
    }

    public static void glGetQueryiv(int target, int pname, int[] params) {
        runService("glGetQueryiv", () -> GlCoreFunctions.glGetQueryiv(target, pname, params));
    }

    public static void nglGetQueryiv(int target, int pname, long params) {
        runService("nglGetQueryiv", () -> GlCoreFunctions.nglGetQueryiv(target, pname, params));
    }

    public static int glGetQueryObjecti(int id, int pname) {
        return callService("glGetQueryObjecti", () -> GlCoreFunctions.glGetQueryObjecti(id, pname));
    }

    public static void glGetQueryObjectiv(int id, int pname, java.nio.IntBuffer params) {
        runService("glGetQueryObjectiv", () -> GlCoreFunctions.glGetQueryObjectiv(id, pname, params));
    }

    public static void glGetQueryObjectiv(int id, int pname, int[] params) {
        runService("glGetQueryObjectiv", () -> GlCoreFunctions.glGetQueryObjectiv(id, pname, params));
    }

    public static void glGetQueryObjectiv(int id, int pname, long params) {
        runService("glGetQueryObjectiv", () -> GlCoreFunctions.glGetQueryObjectiv(id, pname, params));
    }

    public static void nglGetQueryObjectiv(int id, int pname, long params) {
        runService("nglGetQueryObjectiv", () -> GlCoreFunctions.nglGetQueryObjectiv(id, pname, params));
    }

    public static int glGetQueryObjectui(int id, int pname) {
        return callService("glGetQueryObjectui", () -> GlCoreFunctions.glGetQueryObjectui(id, pname));
    }

    public static void glGetQueryObjectuiv(int id, int pname, java.nio.IntBuffer params) {
        runService("glGetQueryObjectuiv", () -> GlCoreFunctions.glGetQueryObjectuiv(id, pname, params));
    }

    public static void glGetQueryObjectuiv(int id, int pname, int[] params) {
        runService("glGetQueryObjectuiv", () -> GlCoreFunctions.glGetQueryObjectuiv(id, pname, params));
    }

    public static void glGetQueryObjectuiv(int id, int pname, long params) {
        runService("glGetQueryObjectuiv", () -> GlCoreFunctions.glGetQueryObjectuiv(id, pname, params));
    }

    public static void nglGetQueryObjectuiv(int id, int pname, long params) {
        runService("nglGetQueryObjectuiv", () -> GlCoreFunctions.nglGetQueryObjectuiv(id, pname, params));
    }

    public static long glGetQueryObjecti64(int id, int pname) {
        return callService("glGetQueryObjecti64", () -> GlCoreFunctions.glGetQueryObjecti64(id, pname));
    }

    public static void glGetQueryObjecti64v(int id, int pname, java.nio.LongBuffer params) {
        runService("glGetQueryObjecti64v", () -> GlCoreFunctions.glGetQueryObjecti64v(id, pname, params));
    }

    public static void glGetQueryObjecti64v(int id, int pname, long[] params) {
        runService("glGetQueryObjecti64v", () -> GlCoreFunctions.glGetQueryObjecti64v(id, pname, params));
    }

    public static void glGetQueryObjecti64v(int id, int pname, long params) {
        runService("glGetQueryObjecti64v", () -> GlCoreFunctions.glGetQueryObjecti64v(id, pname, params));
    }

    public static void nglGetQueryObjecti64v(int id, int pname, long params) {
        runService("nglGetQueryObjecti64v", () -> GlCoreFunctions.nglGetQueryObjecti64v(id, pname, params));
    }

    public static long glGetQueryObjectui64(int id, int pname) {
        return callService("glGetQueryObjectui64", () -> GlCoreFunctions.glGetQueryObjectui64(id, pname));
    }

    public static void glGetQueryObjectui64v(int id, int pname, java.nio.LongBuffer params) {
        runService("glGetQueryObjectui64v", () -> GlCoreFunctions.glGetQueryObjectui64v(id, pname, params));
    }

    public static void glGetQueryObjectui64v(int id, int pname, long[] params) {
        runService("glGetQueryObjectui64v", () -> GlCoreFunctions.glGetQueryObjectui64v(id, pname, params));
    }

    public static void glGetQueryObjectui64v(int id, int pname, long params) {
        runService("glGetQueryObjectui64v", () -> GlCoreFunctions.glGetQueryObjectui64v(id, pname, params));
    }

    public static void nglGetQueryObjectui64v(int id, int pname, long params) {
        runService("nglGetQueryObjectui64v", () -> GlCoreFunctions.nglGetQueryObjectui64v(id, pname, params));
    }

    public static long nglGetString(int name) {
        return callService("nglGetString", () -> GlCoreFunctions.nglGetString(name));
    }

    public static void glGenVertexArrays(int[] arrays) {
        runService("glGenVertexArrays", () -> GlCoreFunctions.glGenVertexArrays(arrays));
    }

    public static void glDeleteVertexArrays(int[] arrays) {
        runService("glDeleteVertexArrays", () -> GlCoreFunctions.glDeleteVertexArrays(arrays));
    }

    public static long glFenceSync(int condition, int flags) {
        return callService("glFenceSync", () -> GlCoreFunctions.glFenceSync(condition, flags));
    }

    public static int glClientWaitSync(long sync, int flags, long timeout) {
        return callService("glClientWaitSync", () -> GlCoreFunctions.glClientWaitSync(sync, flags, timeout));
    }

    public static int nglClientWaitSync(long sync, int flags, long timeout) {
        return callService("nglClientWaitSync", () -> GlCoreFunctions.nglClientWaitSync(sync, flags, timeout));
    }

    public static void glWaitSync(long sync, int flags, long timeout) {
        runService("glWaitSync", () -> GlCoreFunctions.glWaitSync(sync, flags, timeout));
    }

    public static void nglWaitSync(long sync, int flags, long timeout) {
        runService("nglWaitSync", () -> GlCoreFunctions.nglWaitSync(sync, flags, timeout));
    }

    public static void nglDeleteSync(long sync) {
        runService("nglDeleteSync", () -> GlCoreFunctions.nglDeleteSync(sync));
    }

    public static boolean nglIsSync(long sync) {
        return callService("nglIsSync", () -> GlCoreFunctions.nglIsSync(sync));
    }

    public static void glDeleteSync(long sync) {
        runService("glDeleteSync", () -> GlCoreFunctions.glDeleteSync(sync));
    }

    public static boolean glIsSync(long sync) {
        return callService("glIsSync", () -> GlCoreFunctions.glIsSync(sync));
    }

    public static void glGetSynciv(long sync, int pname, java.nio.IntBuffer length, java.nio.IntBuffer values) {
        runService("glGetSynciv", () -> GlCoreFunctions.glGetSynciv(sync, pname, length, values));
    }

    public static void glGetSynciv(long sync, int pname, int[] length, int[] values) {
        runService("glGetSynciv", () -> GlCoreFunctions.glGetSynciv(sync, pname, length, values));
    }

    public static void nglGetSynciv(long sync, int pname, int bufSize, long length, long values) {
        runService("nglGetSynciv", () -> GlCoreFunctions.nglGetSynciv(sync, pname, bufSize, length, values));
    }

    public static int glGetSynci(long sync, int pname, java.nio.IntBuffer length) {
        return callService("glGetSynci", () -> GlCoreFunctions.glGetSynci(sync, pname, length));
    }

    public static void glFlush() {
        runService("glFlush", () -> GlCoreFunctions.glFlush());
    }

    public static void glFinish() {
        runService("glFinish", () -> GlCoreFunctions.glFinish());
    }

    public static String glGetString(int name) {
        return callService("glGetString", () -> GlCoreFunctions.glGetString(name));
    }

    public static void glStencilFuncSeparate(int face, int function, int reference, int mask) {
        runService("glStencilFuncSeparate", () -> GlCoreFunctions.glStencilFuncSeparate(face, function, reference, mask));
    }

    public static void glStencilMaskSeparate(int face, int mask) {
        runService("glStencilMaskSeparate", () -> GlCoreFunctions.glStencilMaskSeparate(face, mask));
    }

    public static void glStencilOpSeparate(int face, int fail, int depthFail, int pass) {
        runService("glStencilOpSeparate", () -> GlCoreFunctions.glStencilOpSeparate(face, fail, depthFail, pass));
    }

    public static int glGenSamplers() {
        return callService("glGenSamplers", () -> GlCoreFunctions.glGenSamplers());
    }

    public static void glGenSamplers(java.nio.IntBuffer names) {
        runService("glGenSamplers", () -> GlCoreFunctions.glGenSamplers(names));
    }

    public static void glGenSamplers(int[] names) {
        runService("glGenSamplers", () -> GlCoreFunctions.glGenSamplers(names));
    }

    public static void nglGenSamplers(int count, long names) {
        runService("nglGenSamplers", () -> GlCoreFunctions.nglGenSamplers(count, names));
    }

    public static void glDeleteSamplers(int sampler) {
        runService("glDeleteSamplers", () -> GlCoreFunctions.glDeleteSamplers(sampler));
    }

    public static void glDeleteSamplers(java.nio.IntBuffer names) {
        runService("glDeleteSamplers", () -> GlCoreFunctions.glDeleteSamplers(names));
    }

    public static void glDeleteSamplers(int[] names) {
        runService("glDeleteSamplers", () -> GlCoreFunctions.glDeleteSamplers(names));
    }

    public static void nglDeleteSamplers(int count, long names) {
        runService("nglDeleteSamplers", () -> GlCoreFunctions.nglDeleteSamplers(count, names));
    }

    public static boolean glIsSampler(int sampler) {
        return callService("glIsSampler", () -> GlCoreFunctions.glIsSampler(sampler));
    }

    public static void glBindSampler(int unit, int sampler) {
        runService("glBindSampler", () -> GlCoreFunctions.glBindSampler(unit, sampler));
    }

    public static void glSamplerParameteri(int sampler, int pname, int param) {
        runService("glSamplerParameteri", () -> GlCoreFunctions.glSamplerParameteri(sampler, pname, param));
    }

    public static void glSamplerParameterf(int sampler, int pname, float param) {
        runService("glSamplerParameterf", () -> GlCoreFunctions.glSamplerParameterf(sampler, pname, param));
    }

    public static void glSamplerParameteriv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glSamplerParameteriv", () -> GlCoreFunctions.glSamplerParameteriv(sampler, pname, params));
    }

    public static void glSamplerParameteriv(int sampler, int pname, int[] params) {
        runService("glSamplerParameteriv", () -> GlCoreFunctions.glSamplerParameteriv(sampler, pname, params));
    }

    public static void nglSamplerParameteriv(int sampler, int pname, long params) {
        runService("nglSamplerParameteriv", () -> GlCoreFunctions.nglSamplerParameteriv(sampler, pname, params));
    }

    public static void glSamplerParameterfv(int sampler, int pname, java.nio.FloatBuffer params) {
        runService("glSamplerParameterfv", () -> GlCoreFunctions.glSamplerParameterfv(sampler, pname, params));
    }

    public static void glSamplerParameterfv(int sampler, int pname, float[] params) {
        runService("glSamplerParameterfv", () -> GlCoreFunctions.glSamplerParameterfv(sampler, pname, params));
    }

    public static void nglSamplerParameterfv(int sampler, int pname, long params) {
        runService("nglSamplerParameterfv", () -> GlCoreFunctions.nglSamplerParameterfv(sampler, pname, params));
    }

    public static void glSamplerParameterIiv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glSamplerParameterIiv", () -> GlCoreFunctions.glSamplerParameterIiv(sampler, pname, params));
    }

    public static void glSamplerParameterIiv(int sampler, int pname, int[] params) {
        runService("glSamplerParameterIiv", () -> GlCoreFunctions.glSamplerParameterIiv(sampler, pname, params));
    }

    public static void nglSamplerParameterIiv(int sampler, int pname, long params) {
        runService("nglSamplerParameterIiv", () -> GlCoreFunctions.nglSamplerParameterIiv(sampler, pname, params));
    }

    public static void glSamplerParameterIuiv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glSamplerParameterIuiv", () -> GlCoreFunctions.glSamplerParameterIuiv(sampler, pname, params));
    }

    public static void glSamplerParameterIuiv(int sampler, int pname, int[] params) {
        runService("glSamplerParameterIuiv", () -> GlCoreFunctions.glSamplerParameterIuiv(sampler, pname, params));
    }

    public static void nglSamplerParameterIuiv(int sampler, int pname, long params) {
        runService("nglSamplerParameterIuiv", () -> GlCoreFunctions.nglSamplerParameterIuiv(sampler, pname, params));
    }

    public static void glGetSamplerParameteriv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glGetSamplerParameteriv", () -> GlCoreFunctions.glGetSamplerParameteriv(sampler, pname, params));
    }

    public static void glGetSamplerParameteriv(int sampler, int pname, int[] params) {
        runService("glGetSamplerParameteriv", () -> GlCoreFunctions.glGetSamplerParameteriv(sampler, pname, params));
    }

    public static void nglGetSamplerParameteriv(int sampler, int pname, long params) {
        runService("nglGetSamplerParameteriv", () -> GlCoreFunctions.nglGetSamplerParameteriv(sampler, pname, params));
    }

    public static int glGetSamplerParameteri(int sampler, int pname) {
        return callService("glGetSamplerParameteri", () -> GlCoreFunctions.glGetSamplerParameteri(sampler, pname));
    }

    public static void glGetSamplerParameterfv(int sampler, int pname, java.nio.FloatBuffer params) {
        runService("glGetSamplerParameterfv", () -> GlCoreFunctions.glGetSamplerParameterfv(sampler, pname, params));
    }

    public static void glGetSamplerParameterfv(int sampler, int pname, float[] params) {
        runService("glGetSamplerParameterfv", () -> GlCoreFunctions.glGetSamplerParameterfv(sampler, pname, params));
    }

    public static void nglGetSamplerParameterfv(int sampler, int pname, long params) {
        runService("nglGetSamplerParameterfv", () -> GlCoreFunctions.nglGetSamplerParameterfv(sampler, pname, params));
    }

    public static float glGetSamplerParameterf(int sampler, int pname) {
        return callService("glGetSamplerParameterf", () -> GlCoreFunctions.glGetSamplerParameterf(sampler, pname));
    }

    public static void glGetSamplerParameterIiv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glGetSamplerParameterIiv", () -> GlCoreFunctions.glGetSamplerParameterIiv(sampler, pname, params));
    }

    public static void glGetSamplerParameterIiv(int sampler, int pname, int[] params) {
        runService("glGetSamplerParameterIiv", () -> GlCoreFunctions.glGetSamplerParameterIiv(sampler, pname, params));
    }

    public static void nglGetSamplerParameterIiv(int sampler, int pname, long params) {
        runService("nglGetSamplerParameterIiv", () -> GlCoreFunctions.nglGetSamplerParameterIiv(sampler, pname, params));
    }

    public static int glGetSamplerParameterIi(int sampler, int pname) {
        return callService("glGetSamplerParameterIi", () -> GlCoreFunctions.glGetSamplerParameterIi(sampler, pname));
    }

    public static void glGetSamplerParameterIuiv(int sampler, int pname, java.nio.IntBuffer params) {
        runService("glGetSamplerParameterIuiv", () -> GlCoreFunctions.glGetSamplerParameterIuiv(sampler, pname, params));
    }

    public static void glGetSamplerParameterIuiv(int sampler, int pname, int[] params) {
        runService("glGetSamplerParameterIuiv", () -> GlCoreFunctions.glGetSamplerParameterIuiv(sampler, pname, params));
    }

    public static void nglGetSamplerParameterIuiv(int sampler, int pname, long params) {
        runService("nglGetSamplerParameterIuiv", () -> GlCoreFunctions.nglGetSamplerParameterIuiv(sampler, pname, params));
    }

    public static int glGetSamplerParameterIui(int sampler, int pname) {
        return callService("glGetSamplerParameterIui", () -> GlCoreFunctions.glGetSamplerParameterIui(sampler, pname));
    }

    public static void glBeginConditionalRender(int id, int mode) {
        runService("glBeginConditionalRender", () -> GlCoreFunctions.glBeginConditionalRender(id, mode));
    }

    public static void glEndConditionalRender() {
        runService("glEndConditionalRender", () -> GlCoreFunctions.glEndConditionalRender());
    }

    public static void glBeginTransformFeedback(int mode) {
        runService("glBeginTransformFeedback", () -> GlCoreFunctions.glBeginTransformFeedback(mode));
    }

    public static void glEndTransformFeedback() {
        runService("glEndTransformFeedback", () -> GlCoreFunctions.glEndTransformFeedback());
    }

    public static void nglTransformFeedbackVaryings(int program, int count, long names, int mode) {
        runService("nglTransformFeedbackVaryings", () -> GlCoreFunctions.nglTransformFeedbackVaryings(program, count, names, mode));
    }

    public static void glTransformFeedbackVaryings(int program, org.lwjgl.PointerBuffer names, int mode) {
        runService("glTransformFeedbackVaryings", () -> GlCoreFunctions.glTransformFeedbackVaryings(program, names, mode));
    }

    public static void glTransformFeedbackVaryings(int program, CharSequence[] names, int mode) {
        runService("glTransformFeedbackVaryings", () -> GlCoreFunctions.glTransformFeedbackVaryings(program, names, mode));
    }

    public static void glTransformFeedbackVaryings(int program, CharSequence names, int mode) {
        runService("glTransformFeedbackVaryings", () -> GlCoreFunctions.glTransformFeedbackVaryings(program, names, mode));
    }

    public static void nglGetTransformFeedbackVarying(int program, int index, int capacity, long length, long size, long type, long name) {
        runService("nglGetTransformFeedbackVarying", () -> GlCoreFunctions.nglGetTransformFeedbackVarying(program, index, capacity, length, size, type, name));
    }

    public static void glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer length, java.nio.IntBuffer size, java.nio.IntBuffer type, java.nio.ByteBuffer name) {
        runService("glGetTransformFeedbackVarying", () -> GlCoreFunctions.glGetTransformFeedbackVarying(program, index, length, size, type, name));
    }

    public static void glGetTransformFeedbackVarying(int program, int index, int[] length, int[] size, int[] type, java.nio.ByteBuffer name) {
        runService("glGetTransformFeedbackVarying", () -> GlCoreFunctions.glGetTransformFeedbackVarying(program, index, length, size, type, name));
    }

    public static String glGetTransformFeedbackVarying(int program, int index, int capacity, java.nio.IntBuffer size, java.nio.IntBuffer type) {
        return callService("glGetTransformFeedbackVarying", () -> GlCoreFunctions.glGetTransformFeedbackVarying(program, index, capacity, size, type));
    }

    public static String glGetTransformFeedbackVarying(int program, int index, java.nio.IntBuffer size, java.nio.IntBuffer type) {
        return callService("glGetTransformFeedbackVarying", () -> GlCoreFunctions.glGetTransformFeedbackVarying(program, index, size, type));
    }

    public static void glTexImage2DMultisample(int target, int samples, int internal, int width, int height, boolean fixed) {
        runService("glTexImage2DMultisample", () -> GlCoreFunctions.glTexImage2DMultisample(target, samples, internal, width, height, fixed));
    }

    public static void glTexImage3DMultisample(int target, int samples, int internal, int width, int height, int depth, boolean fixed) {
        runService("glTexImage3DMultisample", () -> GlCoreFunctions.glTexImage3DMultisample(target, samples, internal, width, height, depth, fixed));
    }

    public static void glBegin(int mode) {
        runService("glBegin", () -> GlCoreFunctions.glBegin(mode));
    }

    public static void glEnd() {
        runService("glEnd", () -> GlCoreFunctions.glEnd());
    }

    public static void glVertex2f(float x, float y) {
        runService("glVertex2f", () -> GlCoreFunctions.glVertex2f(x, y));
    }

    public static void glVertex3f(float x, float y, float z) {
        runService("glVertex3f", () -> GlCoreFunctions.glVertex3f(x, y, z));
    }

    public static void glVertex4f(float x, float y, float z, float w) {
        runService("glVertex4f", () -> GlCoreFunctions.glVertex4f(x, y, z, w));
    }

    public static void glVertex2d(double x, double y) {
        runService("glVertex2d", () -> GlCoreFunctions.glVertex2d(x, y));
    }

    public static void glVertex3d(double x, double y, double z) {
        runService("glVertex3d", () -> GlCoreFunctions.glVertex3d(x, y, z));
    }

    public static void glVertex2i(int x, int y) {
        runService("glVertex2i", () -> GlCoreFunctions.glVertex2i(x, y));
    }

    public static void glColor3f(float r, float g, float b) {
        runService("glColor3f", () -> GlCoreFunctions.glColor3f(r, g, b));
    }

    public static void glColor4f(float r, float g, float b, float a) {
        runService("glColor4f", () -> GlCoreFunctions.glColor4f(r, g, b, a));
    }

    public static void glNormal3f(float x, float y, float z) {
        runService("glNormal3f", () -> GlCoreFunctions.glNormal3f(x, y, z));
    }

    public static void glTexCoord2f(float s, float t) {
        runService("glTexCoord2f", () -> GlCoreFunctions.glTexCoord2f(s, t));
    }

    public static void glTexCoord2d(double s, double t) {
        runService("glTexCoord2d", () -> GlCoreFunctions.glTexCoord2d(s, t));
    }

    public static void glShadeModel(int mode) {
        runService("glShadeModel", () -> GlCoreFunctions.glShadeModel(mode));
    }

    public static void glAlphaFunc(int function, float reference) {
        runService("glAlphaFunc", () -> GlCoreFunctions.glAlphaFunc(function, reference));
    }

    public static void glTexEnvi(int target, int pname, int value) {
        runService("glTexEnvi", () -> GlCoreFunctions.glTexEnvi(target, pname, value));
    }

    public static void glFogf(int pname, float value) {
        runService("glFogf", () -> GlCoreFunctions.glFogf(pname, value));
    }

    public static void glFogi(int pname, int value) {
        runService("glFogi", () -> GlCoreFunctions.glFogi(pname, value));
    }

    public static int glGenLists(int count) {
        return callService("glGenLists", () -> GlCoreFunctions.glGenLists(count));
    }

    public static void glNewList(int id, int mode) {
        runService("glNewList", () -> GlCoreFunctions.glNewList(id, mode));
    }

    public static void glEndList() {
        runService("glEndList", () -> GlCoreFunctions.glEndList());
    }

    public static void glCallList(int id) {
        runService("glCallList", () -> GlCoreFunctions.glCallList(id));
    }

    public static boolean glIsList(int id) {
        return callService("glIsList", () -> GlCoreFunctions.glIsList(id));
    }

    public static void glDeleteLists(int id, int count) {
        runService("glDeleteLists", () -> GlCoreFunctions.glDeleteLists(id, count));
    }

    public static void glMatrixMode(int mode) {
        runService("glMatrixMode", () -> GlCoreFunctions.glMatrixMode(mode));
    }

    public static void glPushMatrix() {
        runService("glPushMatrix", () -> GlCoreFunctions.glPushMatrix());
    }

    public static void glPopMatrix() {
        runService("glPopMatrix", () -> GlCoreFunctions.glPopMatrix());
    }

    public static void glLoadIdentity() {
        runService("glLoadIdentity", () -> GlCoreFunctions.glLoadIdentity());
    }

    public static void glOrtho(double left, double right, double bottom, double top, double zNear, double zFar) {
        runService("glOrtho", () -> GlCoreFunctions.glOrtho(left, right, bottom, top, zNear, zFar));
    }

    public static void glTranslatef(float x, float y, float z) {
        runService("glTranslatef", () -> GlCoreFunctions.glTranslatef(x, y, z));
    }

    public static void glTranslated(double x, double y, double z) {
        runService("glTranslated", () -> GlCoreFunctions.glTranslated(x, y, z));
    }

    public static void glScalef(float x, float y, float z) {
        runService("glScalef", () -> GlCoreFunctions.glScalef(x, y, z));
    }

    public static void glScaled(double x, double y, double z) {
        runService("glScaled", () -> GlCoreFunctions.glScaled(x, y, z));
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        runService("glRotatef", () -> GlCoreFunctions.glRotatef(angle, x, y, z));
    }

    public static void glRotated(double angle, double x, double y, double z) {
        runService("glRotated", () -> GlCoreFunctions.glRotated(angle, x, y, z));
    }

    public static void glMultMatrixf(java.nio.FloatBuffer matrix) {
        runService("glMultMatrixf", () -> GlCoreFunctions.glMultMatrixf(matrix));
    }

    public static void glLoadMatrixf(java.nio.FloatBuffer matrix) {
        runService("glLoadMatrixf", () -> GlCoreFunctions.glLoadMatrixf(matrix));
    }

    public static void glPushDebugGroup(int source, int id, CharSequence message) {
        runService("glPushDebugGroup", () -> GlCoreFunctions.glPushDebugGroup(source, id, message));
    }

    public static void glPushDebugGroup(int source, int id, java.nio.ByteBuffer message) {
        runService("glPushDebugGroup", () -> GlCoreFunctions.glPushDebugGroup(source, id, message));
    }

    public static void glPopDebugGroup() {
        runService("glPopDebugGroup", () -> GlCoreFunctions.glPopDebugGroup());
    }

    public static void glDebugMessageCallback(org.lwjgl.opengl.GLDebugMessageCallbackI callback, long userParam) {
        runService("glDebugMessageCallback", () -> GlCoreFunctions.glDebugMessageCallback(callback, userParam));
    }

    // END generated core functions

    /** New audited services must surface failures instead of returning invented GL success. */
    private static <T> T callService(String function, java.util.function.Supplier<T> action) {
        Counters counters = SERVICE_COUNTERS.get(function);
        counters.entered.incrementAndGet();
        if (!canDispatch(function, counters)) {
            throw new IllegalStateException("GL redirect rejected " + function + ": render thread or Renderer not ready");
        }
        try {
            T result = action.get();
            // A real compile/link false status is a normal delegated return, not a dispatch fault.
            counters.delegatedReturned.incrementAndGet();
            return result;
        } catch (RuntimeException | LinkageError failure) {
            recordFault(function, counters, failure);
            throw failure;
        }
    }

    private static void runService(String function, Runnable action) {
        callService(function, () -> {
            if (GlCoreFunctions.allowedDuringPrimitive(function)) action.run();
            return null;
        });
    }

    private static boolean canDispatch(String function, Counters counters) {
        if (!RenderSystem.isOnRenderThread()) {
            counters.wrongThread.incrementAndGet();
            reportRejection(function, "wrong-thread");
            var provider = GlCompatRuntime.provider();
            if (provider != null) {
                provider.diagnostics().wrongThreadCall();
                provider.diagnostics().recordThreadError(GlCompatErrors.GL_INVALID_OPERATION);
            }
            // Do not mutate the render-thread-owned compatibility state from this thread.
            return false;
        }
        if (Renderer.getInstance() == null) {
            counters.rendererNotReady.incrementAndGet();
            reportRejection(function, "renderer-not-ready");
            VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
            return false;
        }
        return true;
    }

    private static void reportRejection(String function, String reason) {
        if (REPORTED_REASONS.add(function + ':' + reason)) {
            LOGGER.warn("VULKANMOD_GL_REDIRECT dispatch rejected function={} reason={}", function, reason);
        }
    }

    private static void recordFault(String function, Counters counters, Throwable exception) {
        counters.faults.incrementAndGet();
        if (REPORTED_REASONS.add(function + ":fault")) {
            LOGGER.error("VULKANMOD_GL_REDIRECT dispatch failed in {}", function, exception);
        }
        VRenderSystem.getCompatState().errors().record(GlCompatErrors.GL_INVALID_OPERATION);
    }

    /**
     * Internal diagnostics only. A delegated return is not evidence of semantic or visual success.
     * Counters are sampled individually, not transactionally; in-flight calls may leave entered ahead.
     */
    static Snapshot diagnostics(String function) {
        Counters counters = switch (function) {
            case "glBindFramebuffer" -> BIND;
            case "glCheckFramebufferStatus" -> STATUS;
            case "glScissor" -> SCISSOR;
            default -> SERVICE_COUNTERS.get(function);
        };
        if (counters == null) throw new IllegalArgumentException("Unknown GL dispatch function: " + function);
        return new Snapshot(counters.entered.get(), counters.delegatedReturned.get(),
                counters.wrongThread.get(), counters.rendererNotReady.get(), counters.faults.get());
    }

    record Snapshot(long entered, long delegatedReturned, long wrongThread, long rendererNotReady, long faults) {
    }

    private static final class Counters {
        final AtomicLong entered = new AtomicLong();
        final AtomicLong delegatedReturned = new AtomicLong();
        final AtomicLong wrongThread = new AtomicLong();
        final AtomicLong rendererNotReady = new AtomicLong();
        final AtomicLong faults = new AtomicLong();
    }
}
