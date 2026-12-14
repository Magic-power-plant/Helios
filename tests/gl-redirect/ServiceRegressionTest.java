package net.vulkanmod.glredirect;

import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Isolated tests of the ModLauncher service core (rules, all-or-nothing rewriter, candidate scanner) against the
 * real bundled mapping and exclusion tables. No Forge, ModLauncher, native GL or game is involved.
 */
public final class ServiceRegressionTest implements Opcodes {
    private static final String DISPATCH = GlRedirectRules.DISPATCH;
    private static String mappings, exclusions;
    private static GlRedirectRules rules;
    private static int assertions;

    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[]{System.getProperty("vulkanmod.test.mappings"), System.getProperty("vulkanmod.test.exclusions"), System.getProperty("vulkanmod.test.lwjglOpenglJar")});
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("mappings exclusions lwjgl-opengl-jar required");
        mappings = Files.readString(Path.of(args[0]));
        exclusions = Files.readString(Path.of(args[1]));
        rules = GlRedirectRules.load(mappings, exclusions);
        testRules();
        testRewriter();
        testScanner();
        testSourceCoverage();
        testCapabilityReads();
        testCapabilityPolicy(java.nio.file.Path.of(args[2]));
        testBufferAbi(java.nio.file.Path.of(args[2]));
        testSamplerAbi(java.nio.file.Path.of(args[2]));
        testTextureAbi(java.nio.file.Path.of(args[2]));
        testFramebufferAbi(java.nio.file.Path.of(args[2]));
        testVertexConstantAbi(java.nio.file.Path.of(args[2]));
        testQueryAndSmallStateAbi(java.nio.file.Path.of(args[2]));
        testLifecycleAbi(java.nio.file.Path.of(args[2]));
        testProgramSourceQueriesAbi(java.nio.file.Path.of(args[2]));
        testProgramParameterQueriesAbi(java.nio.file.Path.of(args[2]));
        testSquareMatrixAbi(java.nio.file.Path.of(args[2]));
        System.out.println("PASS service core: " + assertions + " assertions");
    }

    private static void testSquareMatrixAbi(Path lwjglJar) throws Exception {
        Set<String> names=Set.of("glUniformMatrix2fv", "glUniformMatrix3fv", "glUniformMatrix4fv", "nglUniformMatrix2fv", "nglUniformMatrix3fv", "nglUniformMatrix4fv");
        Set<String> expected=new HashSet<>();
        for(int dim=2;dim<=4;dim++) {
            expected.add("nglUniformMatrix"+dim+"fv(IIZJ)V");
            expected.add("glUniformMatrix"+dim+"fv(IZLjava/nio/FloatBuffer;)V");
            expected.add("glUniformMatrix"+dim+"fv(IZ[F)V");
        }
        Set<String> dispatchAbi=new HashSet<>();
        for(var method:Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods())
            if(java.lang.reflect.Modifier.isPublic(method.getModifiers())&&java.lang.reflect.Modifier.isStatic(method.getModifiers()))dispatchAbi.add(method.getName()+Type.getMethodDescriptor(method));
        int count=0;
        try(var jar=java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            ClassNode node=new ClassNode();new ClassReader(Files.readAllBytes(jar.getPath("/org/lwjgl/opengl/GL20C.class"))).accept(node,ClassReader.SKIP_CODE);
            for(MethodNode method:node.methods) {
                if(!names.contains(method.name))continue;count++;
                check((method.access&(ACC_PUBLIC|ACC_STATIC))==(ACC_PUBLIC|ACC_STATIC)&&expected.contains(method.name+method.desc),"actual square matrix ABI: "+method.name+method.desc);
                check(rules.isMapped("org/lwjgl/opengl/GL20C",method.name,method.desc),"square matrix mapped: "+method.name+method.desc);
                check(dispatchAbi.contains(method.name+method.desc),"square matrix exact dispatch ABI: "+method.name+method.desc);
            }
        }
        check(count==9,"exactly nine square matrix uniform ABIs audited: "+count);
    }

    private static void testProgramParameterQueriesAbi(Path lwjglJar) throws Exception {
        Set<String> names = Set.of("glGetShaderi", "glGetShaderiv", "nglGetShaderiv", "glGetProgrami", "glGetProgramiv", "nglGetProgramiv");
        Set<String> expected = Set.of("glGetShaderi(II)I", "nglGetShaderiv(IIJ)V", "glGetShaderiv(IILjava/nio/IntBuffer;)V", "glGetShaderiv(II[I)V",
                "glGetProgrami(II)I", "nglGetProgramiv(IIJ)V", "glGetProgramiv(IILjava/nio/IntBuffer;)V", "glGetProgramiv(II[I)V");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int count = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(jar.getPath("/org/lwjgl/opengl/GL20C.class"))).accept(node, ClassReader.SKIP_CODE);
            for (MethodNode method : node.methods) {
                if (!names.contains(method.name)) continue;
                count++;
                check((method.access & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC) && expected.contains(method.name + method.desc),
                        "actual GL20C parameter query ABI: " + method.name + method.desc);
                check(rules.isMapped("org/lwjgl/opengl/GL20C", method.name, method.desc), "parameter query mapped: " + method.name + method.desc);
                check(dispatchAbi.contains(method.name + method.desc), "parameter query exact dispatch ABI: " + method.name + method.desc);
            }
        }
        check(count == 8, "exactly eight shader/program parameter query ABIs audited: " + count);
    }

    private static void testProgramSourceQueriesAbi(Path lwjglJar) throws Exception {
        Set<String> expected = Set.of("nglGetAttachedShaders(IIJJ)V", "glGetAttachedShaders(ILjava/nio/IntBuffer;Ljava/nio/IntBuffer;)V", "glGetAttachedShaders(I[I[I)V",
                "nglGetShaderSource(IIJJ)V", "glGetShaderSource(ILjava/nio/IntBuffer;Ljava/nio/ByteBuffer;)V", "glGetShaderSource(I[ILjava/nio/ByteBuffer;)V",
                "glGetShaderSource(II)Ljava/lang/String;", "glGetShaderSource(I)Ljava/lang/String;");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int count = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(jar.getPath("/org/lwjgl/opengl/GL20C.class"))).accept(node, ClassReader.SKIP_CODE);
            for (MethodNode method : node.methods) {
                if (!Set.of("glGetShaderSource", "nglGetShaderSource", "glGetAttachedShaders", "nglGetAttachedShaders").contains(method.name)) continue;
                count++;
                check((method.access & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC) && expected.contains(method.name + method.desc),
                        "actual GL20C source/attachment query ABI: " + method.name + method.desc);
                check(rules.isMapped("org/lwjgl/opengl/GL20C", method.name, method.desc), "source/attachment query mapped: " + method.name + method.desc);
                check(dispatchAbi.contains(method.name + method.desc), "source/attachment exact public dispatch ABI: " + method.name + method.desc);
            }
        }
        check(count == 8, "exactly eight source/attachment query ABIs audited: " + count);
    }

    private static void testLifecycleAbi(Path lwjglJar) throws Exception {
        Map<String, String> expected = Map.of("glIsShader", "(I)Z", "glIsProgram", "(I)Z", "glDetachShader", "(II)V");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int count = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(jar.getPath("/org/lwjgl/opengl/GL20C.class"))).accept(node, ClassReader.SKIP_CODE);
            for (MethodNode method : node.methods) {
                if (!expected.containsKey(method.name)) continue;
                count++;
                check((method.access & (ACC_PUBLIC | ACC_STATIC)) == (ACC_PUBLIC | ACC_STATIC)
                        && method.desc.equals(expected.get(method.name)), "actual GL20C lifecycle signature: " + method.name + method.desc);
                check(rules.isMapped("org/lwjgl/opengl/GL20C", method.name, method.desc), "lifecycle signature mapped: " + method.name + method.desc);
                check(dispatchAbi.contains(method.name + method.desc), "lifecycle exact public dispatch ABI: " + method.name + method.desc);
            }
        }
        check(count == 3, "exactly three lifecycle APIs audited: " + count);
    }

    private static void testQueryAndSmallStateAbi(Path lwjglJar) throws Exception {
        Set<String> queries = Set.of("glGetBooleanv", "glGetBoolean", "glGetFloatv", "glGetFloat", "glGetDoublev", "glGetDouble", "glGetIntegerv", "glGetInteger", "glGetInteger64v", "glGetInteger64", "glGetIntegeri_v", "glGetIntegeri", "glGetInteger64i_v", "glGetInteger64i", "glGetBooleani_v", "glGetBooleani", "glGetStringi");
        Set<String> small = Set.of("glBlendColor", "glDepthRange", "glPolygonMode", "glPointSize", "glPixelStoref", "glSampleCoverage", "glSampleMaski", "glProvokingVertex", "glPrimitiveRestartIndex", "glClampColor");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers())) dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int queryCount=0, smallCount=0;
        try (var jar=java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            for (String version : List.of("11", "12", "13", "14", "15", "20", "21", "30", "31", "32", "33")) {
                String owner="org/lwjgl/opengl/GL"+version+"C";
                ClassNode node=new ClassNode();new ClassReader(Files.readAllBytes(jar.getPath('/'+owner+".class"))).accept(node, ClassReader.SKIP_CODE);
                for (MethodNode method : node.methods) {
                    String canonical=method.name.startsWith("ngl")?method.name.substring(1):method.name;
                    if ((method.access & (ACC_PUBLIC|ACC_STATIC)) != (ACC_PUBLIC|ACC_STATIC) || !(queries.contains(canonical)||small.contains(canonical))) continue;
                    if(queries.contains(canonical))queryCount++;else smallCount++;
                    check(rules.isMapped(owner,method.name,method.desc),"real query/small state signature mapped: "+method.name+method.desc);
                    check(dispatchAbi.contains(method.name+method.desc),"real query/small state dispatch ABI: "+method.name+method.desc);
                }
            }
        }
        check(queryCount==32,"all 32 typed state query signatures audited: "+queryCount);
        check(smallCount==10,"all 10 small state signatures audited: "+smallCount);
    }

    private static void testVertexConstantAbi(Path lwjglJar) throws Exception {
        Set<String> excluded = Set.of("glVertexAttribPointer", "glVertexAttribIPointer", "glVertexAttribDivisor");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int signatures = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            for (String version : List.of("11", "12", "13", "14", "15", "20", "21", "30", "31", "32", "33")) {
                String owner = "org/lwjgl/opengl/GL" + version + "C";
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(jar.getPath('/' + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
                for (MethodNode method : node.methods) {
                    String canonical = method.name.startsWith("ngl") ? method.name.substring(1) : method.name;
                    if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC)
                            || !(canonical.startsWith("glGetVertexAttrib") || canonical.startsWith("glVertexAttrib") && !excluded.contains(canonical))) continue;
                    signatures++;
                    check(rules.isMapped(owner, method.name, method.desc), "real vertex constant signature mapped: " + method.name + method.desc);
                    check(dispatchAbi.contains(method.name + method.desc), "real vertex constant signature has exact dispatch ABI: " + method.name + method.desc);
                }
            }
        }
        check(signatures == 157, "all 157 vertex constant/query signatures audited: " + signatures);
    }

    private static void testFramebufferAbi(Path lwjglJar) throws Exception {
        Set<String> names = Set.of("glDrawBuffers", "glDrawBuffer", "glReadBuffer", "glClearBufferiv", "glClearBufferuiv", "glClearBufferfv", "glClearBufferfi",
                "glColorMaski", "glEnablei", "glDisablei", "glIsEnabledi", "glFramebufferTextureLayer", "glFramebufferTexture3D", "glFramebufferTexture",
                "glGetFramebufferAttachmentParameteriv", "glGetFramebufferAttachmentParameteri", "glGetRenderbufferParameteriv", "glGetRenderbufferParameteri",
                "glIsFramebuffer", "glIsRenderbuffer", "glRenderbufferStorageMultisample", "glBindFragDataLocation", "glGetFragDataLocation",
                "glGenFramebuffers", "glDeleteFramebuffers", "glBindFramebuffer", "glCheckFramebufferStatus", "glFramebufferTexture2D", "glFramebufferRenderbuffer",
                "glGenRenderbuffers", "glDeleteRenderbuffers", "glBindRenderbuffer", "glRenderbufferStorage", "glBlitFramebuffer");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int signatures = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            for (String version : List.of("11", "12", "13", "14", "15", "20", "21", "30", "31", "32", "33")) {
                String owner = "org/lwjgl/opengl/GL" + version + "C";
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(jar.getPath('/' + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
                for (MethodNode method : node.methods) {
                    String canonical = method.name.startsWith("ngl") ? method.name.substring(1) : method.name;
                    if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC) || !names.contains(canonical)) continue;
                    signatures++;
                    check(rules.isMapped(owner, method.name, method.desc), "real MRT signature mapped: " + method.name + method.desc);
                    check(dispatchAbi.contains(method.name + method.desc), "real MRT signature has exact dispatch ABI: " + method.name + method.desc);
                }
            }
        }
        check(signatures == 63, "all 63 MRT/framebuffer LWJGL signatures audited: " + signatures);
        check(rules.isMapped("org/lwjgl/opengl/GL33C", "glBindFragDataLocationIndexed", "(IIILjava/lang/CharSequence;)V"), "dual-source blending mapped");
    }

    private static void testTextureAbi(Path lwjglJar) throws Exception {
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers()) && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int signatures = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            for (String version : List.of("11", "12", "13", "14", "15", "20", "21", "30", "31", "32", "33")) {
                String owner = "org/lwjgl/opengl/GL" + version + "C";
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(jar.getPath('/' + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
                for (MethodNode method : node.methods) {
                    String n = method.name;
                    if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC)
                            || !(n.contains("Tex") || n.contains("Mipmap") || n.contains("PixelStore"))
                            || n.contains("Framebuffer") || n.contains("Multisample")) continue;
                    signatures++;
                    check(rules.isMapped(owner, n, method.desc), "real phase-one texture signature mapped: " + n + method.desc);
                    check(dispatchAbi.contains(n + method.desc), "real phase-one texture signature has exact dispatch ABI: " + n + method.desc);
                }
            }
        }
        check(signatures == 158, "all 158 phase-one LWJGL 3.3.1 texture signatures audited: " + signatures);
        check(rules.isMapped("org/lwjgl/opengl/GL11C", "glTexImage1D", "(IIIIIIIJ)V"), "1D textures mapped");
        check(rules.isMapped("org/lwjgl/opengl/GL30C", "glFramebufferTexture1D", "(IIIII)V"), "1D framebuffer attachment mapped");
        check(rules.isMapped("org/lwjgl/opengl/GL32C", "glTexImage2DMultisample", "(IIIIIZ)V"), "multisample texture storage is mapped");
        check(rules.isMapped("org/lwjgl/opengl/GL31C", "glTexBuffer", "(III)V"), "texture buffers mapped");
    }

    private static void testSamplerAbi(Path lwjglJar) throws Exception {
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers())
                    && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int signatures = 0;
        String owner = "org/lwjgl/opengl/GL33C";
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(jar.getPath('/' + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
            for (MethodNode method : node.methods) {
                if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC) || !method.name.contains("Sampler")) continue;
                signatures++;
                check(rules.isMapped(owner, method.name, method.desc), "real LWJGL sampler signature mapped: " + method.name + method.desc);
                check(dispatchAbi.contains(method.name + method.desc), "real LWJGL sampler signature has exact public dispatch ABI: " + method.name + method.desc);
            }
        }
        check(signatures == 40, "all 40 LWJGL 3.3.1 sampler signatures audited: " + signatures);
    }

    private static void testBufferAbi(Path lwjglJar) throws Exception {
        Set<String> names = Set.of("glBindBuffer", "glDeleteBuffers", "glGenBuffers", "glIsBuffer",
                "glBufferData", "glBufferSubData", "glGetBufferSubData", "glMapBuffer", "glUnmapBuffer",
                "glGetBufferParameteriv", "glGetBufferParameteri", "glGetBufferPointerv", "glGetBufferPointer",
                "glMapBufferRange", "glFlushMappedBufferRange", "glCopyBufferSubData", "glGetBufferParameteri64v",
                "glGetBufferParameteri64", "glBindBufferBase", "glBindBufferRange");
        Set<String> dispatchAbi = new HashSet<>();
        for (var method : Class.forName(DISPATCH.replace('/', '.')).getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers())
                    && java.lang.reflect.Modifier.isStatic(method.getModifiers()))
                dispatchAbi.add(method.getName() + Type.getMethodDescriptor(method));
        }
        int signatures = 0;
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            for (String version : List.of("15", "30", "31", "32")) {
                String owner = "org/lwjgl/opengl/GL" + version + "C";
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(jar.getPath('/' + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
                for (MethodNode method : node.methods) {
                    String canonical = method.name.startsWith("ngl") ? method.name.substring(1) : method.name;
                    if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC) || !names.contains(canonical)) continue;
                    signatures++;
                    check(rules.isMapped(owner, method.name, method.desc),
                            "real LWJGL buffer signature mapped: " + owner + '.' + method.name + method.desc);
                    check(dispatchAbi.contains(method.name + method.desc),
                            "real LWJGL buffer signature has exact public dispatch ABI: " + method.name + method.desc);
                }
            }
        }
        check(signatures == 70, "all 70 LWJGL 3.3.1 buffer signatures audited: " + signatures);
    }

    private static void testRules() {
        long entries = mappings.split("\"source_owner\"", -1).length - 1;
        check(rules.mappingCount() == entries, "every bundled mapping loads: " + rules.mappingCount() + " of " + entries);
        check(rules.isMapped("org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V"), "bundled FBO mapping present");
        check(rules.glStateManagerNames().contains("glAttachShader"), "GlStateManager selectors derived from mappings");
        check(rules.exclusionFor("org.embeddedt.embeddium.render.Foo").id().equals("embeddium"), "embeddium excluded by table");
        check(rules.exclusionFor("com.mojang.blaze3d.platform.GlStateManager").id().equals("builtin"), "vanilla renderer excluded");
        check(rules.exclusionFor("net.vulkanmod.Anything").id().equals("builtin"), "own renderer excluded");
        check(rules.exclusionFor("com.lowdragmc.lowdraglib.client.shader.management.Shader") == null, "ordinary mods are not excluded");
        for (String[] blacklisted : new String[][]{{"embeddium", "embeddium"}, {"oculus", "oculus"}, {"chloride", "chloride"},
                {"immediatelyfast", "immediatelyfast"}, {"irisflw", "oculus-flywheel-compat"}, {"flerovium", "flerovium"}}) {
            GlRedirectRules.Exclusion exclusion = rules.exclusionForMods(List.of("somelib", blacklisted[0]));
            check(exclusion != null && exclusion.id().equals(blacklisted[1]), "mod blacklisted: " + blacklisted[0]);
        }
        check(rules.exclusionForMods(List.of("ldlib", "guideme")) == null, "LDLib/GuideME stay automatic");
        for (String owner : List.of("GL11", "GL11C", "GL15", "GL30C", "GL33C", "GL43C", "GL45C", "GL46")) {
            check(rules.isMapped("org/lwjgl/opengl/" + owner, "glBindTexture", "(II)V"), "version family member mapped: " + owner);
            check(rules.isMapped("org/lwjgl/opengl/" + owner, "glUniform2f", "(IFF)V"), "existing service widened to family: " + owner);
        }
        for (String owner : List.of("GL", "GL50", "GL11CX", "ARBFramebufferObject", "EXTFramebufferObject", "GL*")) {
            check(!rules.isMapped("org/lwjgl/opengl/" + owner, "glBindTexture", "(II)V"), "not a version family member: " + owner);
        }
        for (String owner : List.of("GL15", "GL15C", "GL30", "GL31C", "GL43", "GL45C")) {
            for (String[] signature : new String[][]{
                    {"glBufferData", "(ILjava/nio/FloatBuffer;I)V"}, {"glBufferData", "(I[FI)V"},
                    {"glBufferSubData", "(IJLjava/nio/ByteBuffer;)V"}, {"glBufferSubData", "(IJLjava/nio/FloatBuffer;)V"},
                    {"glBufferSubData", "(IJ[F)V"}, {"glBufferSubData", "(IJ[I)V"}, {"nglBufferSubData", "(IJJJ)V"},
                    {"glGetBufferSubData", "(IJ[F)V"}, {"glGetBufferSubData", "(IJLjava/nio/ByteBuffer;)V"},
                    {"glBindBufferBase", "(III)V"}, {"glBindBufferRange", "(IIIJJ)V"},
                    {"glGetUniformBlockIndex", "(ILjava/lang/CharSequence;)I"}, {"glUniformBlockBinding", "(III)V"},
                    {"glShaderStorageBlockBinding", "(III)V"}, {"glCreateBuffers", "()I"}}) {
                check(rules.isMapped("org/lwjgl/opengl/" + owner, signature[0], signature[1]),
                        "buffer family descriptor mapped: " + owner + '.' + signature[0] + signature[1]);
            }
        }
        check(rules.isMapped("org/lwjgl/opengl/GL30C", "glMapBufferRange", "(IJJI)Ljava/nio/ByteBuffer;"),
                "mapBufferRange uses the exact LWJGL descriptor");
        check(!rules.isMapped("org/lwjgl/opengl/GL11", "glBindTexture", "(IJ)V"), "family keeps the exact descriptor");
        check(rules.isMapped("org/lwjgl/opengl/GL11", "glFinish", "()V"), "glFinish mapped to real submit-and-wait completion");
        check(rules.isMapped("org/lwjgl/opengl/GL33", "glGenSamplers", "()I"), "sampler objects use the shared semantic store");
        check(rules.isMapped("org/lwjgl/opengl/GL20C", "glAttachShader", "(II)V")
                && rules.isMapped("org/lwjgl/opengl/GL43", "glDeleteShader", "(I)V"), "shader attach/delete widened to the family");
        for (String removed : List.of("glMatrixMode(I)V", "glPushMatrix()V", "glOrtho(DDDDDD)V", "glTranslatef(FFF)V",
                "glMultMatrixf(Ljava/nio/FloatBuffer;)V")) {
            int split = removed.indexOf('(');
            check(rules.isMapped("org/lwjgl/opengl/GL11", removed.substring(0, split), removed.substring(split)),
                    "core-profile-removed command mapped (INVALID_OPERATION, no effect): " + removed);
        }
        check(rules.isMapped(GlRedirectRules.GL_STATE_MANAGER, "glAttachShader", "(II)V")
                && !rules.isMapped(GlRedirectRules.GL_STATE_MANAGER, "glBindTexture", "(II)V"), "GlStateManager stays exact");
        for (String prefix : List.of("net.raphimc.immediatelyfast.Foo", "me.srrapero720.chloride.Foo", "com.moepus.flerovium.Foo",
                "top.leonx.irisflw.Foo", "org.embeddedt.embeddium_integrity.Foo", "io.github.douira.glsl_transformer.Foo")) {
            check(rules.exclusionFor(prefix) != null, "blacklisted package excluded wherever it comes from: " + prefix);
        }
        String[] badMappings = {
                mappings.replaceFirst("\"schema_version\": 1", "\"schema_version\": 2"),
                mappings.replaceFirst("net/vulkanmod/integration/opengl/GlCallsiteDispatch", "evil/Target"),
                mappings.replaceFirst("\"source_owner\": \"org/lwjgl/opengl/GL\\*\"","\"source_owner\": \"java/lang/System\""),
                "{\"schema_version\":1,\"mappings\":[]}",
                "{\"schema_version\":1,\"mappings\":[{\"source_owner\":\"org/lwjgl/opengl/GL11\",\"name\":\"a\",\"descriptor\":\"()V\",\"target_owner\":\"" + DISPATCH + "\",\"target_name\":\"b\"}]}",
                "{\"schema_version\":1,\"mappings\":[{\"source_owner\":\"org/lwjgl/opengl/GL11\",\"name\":\"a\",\"descriptor\":\"()V\",\"target_owner\":\"" + DISPATCH + "\",\"target_name\":\"a\"},"
                        + "{\"source_owner\":\"org/lwjgl/opengl/GL11\",\"name\":\"a\",\"descriptor\":\"()V\",\"target_owner\":\"" + DISPATCH + "\",\"target_name\":\"a\"}]}",
                "{\"schema_version\":1,\"mappings\":[], \"extra\": 1}",
                "{\"schema_version\":1,\"mappings\":[]"
        };
        for (String bad : badMappings) rejects(() -> GlRedirectRules.load(bad, exclusions), "invalid mappings rejected");
        String[] badExclusions = {
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[\"no.trailing.dot\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"Bad\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[\"a.\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"builtin\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[\"a.\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[\"a.\"]},{\"id\":\"a\",\"reason\":\"r\",\"mods\":[],\"prefixes\":[\"b.\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"prefixes\":[\"a.\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"mods\":[\"Bad Id\"],\"prefixes\":[\"a.\"]}]}",
                "{\"schema_version\":1,\"exclusions\":[{\"id\":\"a\",\"reason\":\"r\",\"mods\":[\"x\"],\"prefixes\":[\"a.\"]},{\"id\":\"b\",\"reason\":\"r\",\"mods\":[\"x\"],\"prefixes\":[\"b.\"]}]}"
        };
        for (String bad : badExclusions) rejects(() -> GlRedirectRules.load(mappings, bad), "invalid exclusions rejected");
    }

    private static void testRewriter() throws Exception {
        GlCallRewriter rewriter = new GlCallRewriter(rules);

        ClassNode covered = newClass("thirdparty/Covered");
        direct(covered, "bind", "org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V");
        MethodNode handle = method(covered, "handle", "()Ljava/lang/invoke/MethodHandle;");
        handle.instructions.add(new LdcInsnNode(new Handle(H_INVOKESTATIC, "org/lwjgl/opengl/GL30C", "glCheckFramebufferStatus", "(I)I", false)));
        handle.instructions.add(new InsnNode(ARETURN));
        direct(covered, "attach", "com/mojang/blaze3d/platform/GlStateManager", "glAttachShader", "(II)V");
        direct(covered, "blend", "com/mojang/blaze3d/platform/GlStateManager", "_enableBlend", "()V");
        GlCallRewriter.Result result = rewriter.rewrite(covered);
        check(result.outcome() == GlCallRewriter.Outcome.REWRITTEN, "covered class rewritten: " + result);
        check(result.direct() == 2 && result.ldc() == 1 && result.indy() == 0, "rewrite counts: " + result);
        check(owners(covered).equals(List.of(DISPATCH, DISPATCH, DISPATCH, "com/mojang/blaze3d/platform/GlStateManager")),
                "mapped sites retargeted, unmapped GlStateManager untouched: " + owners(covered));
        verify(covered);
        check(rewriter.rewrite(covered).outcome() == GlCallRewriter.Outcome.NO_GL, "second pass is a no-op");

        ClassNode legacy = newClass("thirdparty/Legacy");
        direct(legacy, "immediate", "org/lwjgl/opengl/GL11", "glBegin", "(I)V");
        direct(legacy, "end", "org/lwjgl/opengl/GL11", "glEnd", "()V");
        check(rewriter.rewrite(legacy).direct() == 2 && legacy.visibleAnnotations.size() == 1
                && legacy.visibleAnnotations.get(0).desc.endsWith("/GlLegacyEntry;"), "legacy scope marker");
        check(rewriter.rewrite(legacy).outcome() == GlCallRewriter.Outcome.NO_GL, "legacy second pass");

        ClassNode mixed = newClass("thirdparty/Mixed");
        direct(mixed, "bind", "org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V");
        direct(mixed, "compute", "org/lwjgl/opengl/GL43", "glDispatchCompute", "(III)V");
        byte[] before = bytes(mixed);
        result = rewriter.rewrite(mixed);
        check(result.outcome() == GlCallRewriter.Outcome.INCOMPLETE && result.unmapped() == 1, "mixed class incomplete: " + result);
        check(Arrays.equals(before, bytes(mixed)), "incomplete class bytecode untouched");
        check(result.missing().equals(List.of("org/lwjgl/opengl/GL43.glDispatchCompute(III)V")), "missing signature reported: " + result.missing());
        check(result.direct() == 0, "no rewrite counted for an incomplete class");

        ClassNode wrongShape = newClass("thirdparty/WrongShape");
        MethodNode m = method(wrongShape, "virtual", "()V");
        m.instructions.add(new InsnNode(ICONST_0));
        m.instructions.add(new InsnNode(ICONST_0));
        m.instructions.add(new MethodInsnNode(INVOKESTATIC, "org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V", true));
        m.instructions.add(new InsnNode(RETURN));
        check(rewriter.rewrite(wrongShape).outcome() == GlCallRewriter.Outcome.INCOMPLETE, "interface-flagged mapped call is not covered");

        ClassNode caps = newClass("thirdparty/Caps");
        MethodNode f = method(caps, "caps", "(Lorg/lwjgl/opengl/GLCapabilities;)Z");
        f.instructions.add(new VarInsnNode(ALOAD, 0));
        f.instructions.add(new FieldInsnNode(GETFIELD, "org/lwjgl/opengl/GLCapabilities", "OpenGL30", "Z"));
        f.instructions.add(new InsnNode(IRETURN));
        result = rewriter.rewrite(caps);
        // Capability flags are part of the contract: answered by the compatibility layer, never by the driver,
        // even when the caps object came from elsewhere (here a parameter).
        check(result.outcome() == GlCallRewriter.Outcome.REWRITTEN && result.capabilities() == 1 && result.direct() == 0,
                "capability flag read from any caps object is answered by the layer: " + result);

        ClassNode condy = newClass("thirdparty/Condy");
        direct(condy, "bind", "org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V");
        MethodNode c = method(condy, "condy", "()Ljava/lang/Object;");
        Handle bootstrap = new Handle(H_INVOKESTATIC, "thirdparty/Bootstrap", "constant",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;", false);
        c.instructions.add(new LdcInsnNode(new ConstantDynamic("c", "Ljava/lang/Object;", bootstrap)));
        c.instructions.add(new InsnNode(ARETURN));
        result = rewriter.rewrite(condy);
        check(result.outcome() == GlCallRewriter.Outcome.INCOMPLETE && result.unsupported() == 1, "condy blocks completeness: " + result);

        ClassNode lambda = newClass("thirdparty/Lambda");
        MethodNode l = method(lambda, "lambda", "()Ljava/util/function/IntUnaryOperator;");
        Handle metafactory = new Handle(H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        l.instructions.add(new InvokeDynamicInsnNode("applyAsInt", "()Ljava/util/function/IntUnaryOperator;", metafactory,
                Type.getMethodType("(I)I"), new Handle(H_INVOKESTATIC, "org/lwjgl/opengl/GL30", "glCheckFramebufferStatus", "(I)I", false),
                Type.getMethodType("(I)I")));
        l.instructions.add(new InsnNode(ARETURN));
        result = rewriter.rewrite(lambda);
        check(result.outcome() == GlCallRewriter.Outcome.REWRITTEN && result.indy() == 1, "method reference rewritten: " + result);
        InvokeDynamicInsnNode indy = (InvokeDynamicInsnNode) l.instructions.getFirst();
        check(((Handle) indy.bsmArgs[1]).getOwner().equals(DISPATCH) && indy.bsm == metafactory, "indy argument retargeted, bootstrap untouched");
        verify(lambda);
    }

    private static void testScanner() throws Exception {
        GlCandidateScanner scanner = new GlCandidateScanner(rules);
        var guarded = new GlCandidateScanner(rules, Map.of("icyllis.modernui.", "native-bridge"),
                Map.of("icyllis.arc3d.opengl.GLCaps_GL", "modernui.context"));
        var candidates = new HashSet<String>();
        var exclusions = new HashMap<String, String>();
        for (String name : List.of("icyllis/arc3d/opengl/GLCaps_GL", "icyllis/modernui/Test", "icyllis/modernui2/Test")) {
            guarded.scanClass(withCall(name, "org/lwjgl/opengl/GL11", "glEnable", "(I)V").bytes,
                    candidates, new HashMap<>(), exclusions);
        }
        check(candidates.equals(Set.of("icyllis.modernui2.Test")), "native prefix boundary");
        check("modernui.context".equals(exclusions.get("icyllis.arc3d.opengl.GLCaps_GL")), "explicit Arc3D protection");
        Path root = Files.createTempDirectory("glredirect-scan");
        try {
            write(root, plain("thirdparty/Plain"));
            write(root, withCall("thirdparty/UsesGl", "org/lwjgl/opengl/GL11", "glEnable", "(I)V"));
            write(root, withCall("thirdparty/Target", "org/lwjgl/opengl/GL11", "glEnable", "(I)V"));
            write(root, withCall("org/embeddedt/embeddium/Renderer", "org/lwjgl/opengl/GL11", "glEnable", "(I)V"));
            write(root, withCall("thirdparty/StateOnly", "com/mojang/blaze3d/platform/GlStateManager", "_enableBlend", "()V"));
            write(root, withCall("thirdparty/MappedState", "com/mojang/blaze3d/platform/GlStateManager", "glAttachShader", "(II)V"));
            write(root, mixin("thirdparty/mixin/TargetMixin", "thirdparty.Target", "Lorg/lwjgl/opengl/GL11;glEnable(I)V"));
            Path versioned = root.resolve("META-INF/versions/17/thirdparty/Versioned.class");
            Files.createDirectories(versioned.getParent());
            Files.write(versioned, withCall("thirdparty/Versioned", "org/lwjgl/opengl/GL11", "glEnable", "(I)V").bytes);
            GlCandidateScanner.Result result = scanner.scan(root);
            check(result.classes() == 7, "multi-release overlay skipped, others counted: " + result.classes());
            check(result.candidates().equals(new LinkedHashSet<>(List.of("thirdparty.UsesGl", "thirdparty.Target", "thirdparty.MappedState")))
                    || result.candidates().equals(Set.of("thirdparty.UsesGl", "thirdparty.Target", "thirdparty.MappedState")),
                    "GL users found; plain, excluded, unmapped-GlStateManager and mixins skipped: " + result.candidates());
            check(result.excluded().equals(Map.of("org.embeddedt.embeddium.Renderer", "embeddium")), "exclusion attributed: " + result.excluded());
            check(result.mixinExcluded().equals(Map.of("thirdparty.Target", "thirdparty.mixin.TargetMixin")),
                    "mixin with a GL injection point protects its target: " + result.mixinExcluded());
        } finally {
            try (var walk = Files.walk(root)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
        }
    }

    private static void testSourceCoverage() {
        // glIsTexture(II)V is a fixture name kept outside the mapping table, so only source coverage can cover it.
        // Mini LWJGL hierarchy: GL11C <- GL11 <- GL15 <- GL30, and GL11C <- GL33C (core chain bypasses GL11).
        GlSourceCoverage coverage = new GlSourceCoverage();
        coverage.addLwjglClass(glClass("org/lwjgl/opengl/GL11C", "java/lang/Object", "glIsTexture(II)V"));
        coverage.addLwjglClass(glClass("org/lwjgl/opengl/GL11", "org/lwjgl/opengl/GL11C", "glIsTexture(II)V"));
        coverage.addLwjglClass(glClass("org/lwjgl/opengl/GL15", "org/lwjgl/opengl/GL11", "glGenBuffers()I"));
        coverage.addLwjglClass(glClass("org/lwjgl/opengl/GL30", "org/lwjgl/opengl/GL15", "glGenBuffers()I"));
        coverage.addLwjglClass(glClass("org/lwjgl/opengl/GL33C", "org/lwjgl/opengl/GL11C"));
        ClassNode mixin = newClass("net/vulkanmod/mixin/GL11M");
        AnnotationNode target = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
        target.values = new ArrayList<>(List.of("value", List.of(Type.getObjectType("org/lwjgl/opengl/GL11"))));
        mixin.invisibleAnnotations = new ArrayList<>(List.of(target));
        MethodNode overwrite = method(mixin, "glIsTexture", "(II)V");
        overwrite.visibleAnnotations = new ArrayList<>(List.of(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;")));
        overwrite.instructions.add(new InsnNode(RETURN));
        method(mixin, "notOverwritten", "()V").instructions.add(new InsnNode(RETURN));
        coverage.addOwnMixin(bytes(mixin));
        check(coverage.overwritten().equals(Set.of("org/lwjgl/opengl/GL11#glIsTexture#(II)V")), "only @Overwrite statics recorded");
        Set<String> covered = coverage.coveredCallSites();
        check(covered.contains("org/lwjgl/opengl/GL11#glIsTexture#(II)V")
                && covered.contains("org/lwjgl/opengl/GL15#glIsTexture#(II)V")
                && covered.contains("org/lwjgl/opengl/GL30#glIsTexture#(II)V"), "inherited owners resolve to the overwrite: " + covered);
        check(!covered.contains("org/lwjgl/opengl/GL33C#glIsTexture#(II)V") && !covered.contains("org/lwjgl/opengl/GL11C#glIsTexture#(II)V"),
                "core chain resolves to the untouched GL11C declaration");

        GlRedirectRules withCoverage = rules.withSourceCovered(covered);
        ClassNode mixed = newClass("thirdparty/SourceCovered");
        direct(mixed, "bind", "org/lwjgl/opengl/GL30", "glBindFramebuffer", "(II)V");
        direct(mixed, "texture", "org/lwjgl/opengl/GL15", "glIsTexture", "(II)V");
        GlCallRewriter.Result result = new GlCallRewriter(withCoverage).rewrite(mixed);
        check(result.outcome() == GlCallRewriter.Outcome.REWRITTEN && result.direct() == 1, "source-covered call counts as covered: " + result);
        check(owners(mixed).equals(List.of(DISPATCH, "org/lwjgl/opengl/GL15")), "source-covered call is left as-is");
        check(new GlCallRewriter(rules).rewrite(newWith("org/lwjgl/opengl/GL15", "glIsTexture", "(II)V")).outcome()
                == GlCallRewriter.Outcome.INCOMPLETE, "without source coverage the same call is a gap");
        rejects(() -> rules.withSourceCovered(Set.of("java/lang/System#exit#(I)V")), "non-GL source-covered key rejected");
    }

    private static void testCapabilityReads() {
        GlCallRewriter rewriter = new GlCallRewriter(rules);
        ClassNode node = newClass("thirdparty/Caps");
        MethodNode m = method(node, "debug", "()Z");
        m.instructions.add(new MethodInsnNode(INVOKESTATIC, "org/lwjgl/opengl/GL", "getCapabilities", "()Lorg/lwjgl/opengl/GLCapabilities;", false));
        m.instructions.add(new FieldInsnNode(GETFIELD, "org/lwjgl/opengl/GLCapabilities", "GL_KHR_debug", "Z"));
        m.instructions.add(new InsnNode(IRETURN));
        GlCallRewriter.Result result = rewriter.rewrite(node);
        check(result.outcome() == GlCallRewriter.Outcome.REWRITTEN && result.direct() == 1 && result.capabilities() == 1,
                "capability flag read is covered: " + result);
        check(owners(node).equals(List.of(DISPATCH, DISPATCH)), "flag read becomes a dispatch query: " + owners(node));
        MethodInsnNode query = (MethodInsnNode) m.instructions.get(m.instructions.size() - 2);
        check(query.name.equals("capability") && query.desc.equals("(Ljava/lang/String;)Z")
                && query.getPrevious() instanceof LdcInsnNode ldc && "GL_KHR_debug".equals(ldc.cst)
                && query.getPrevious().getPrevious().getOpcode() == POP, "caps popped, flag name passed");
        verify(node);
        check(rewriter.rewrite(node).outcome() == GlCallRewriter.Outcome.NO_GL, "capability rewrite is idempotent");

        for (FieldInsnNode bad : List.of(new FieldInsnNode(GETFIELD, "org/lwjgl/opengl/GLCapabilities", "glPushDebugGroup", "J"),
                new FieldInsnNode(PUTFIELD, "org/lwjgl/opengl/GLCapabilities", "OpenGL43", "Z"),
                new FieldInsnNode(GETFIELD, "org/lwjgl/opengl/WGLCapabilities", "WGL_ARB_pixel_format", "Z"))) {
            ClassNode gap = newClass("thirdparty/CapsGap");
            MethodNode g = method(gap, "gap", "()V");
            g.instructions.add(new InsnNode(ACONST_NULL));
            if (bad.getOpcode() == PUTFIELD) g.instructions.add(new InsnNode(ICONST_1));
            g.instructions.add(bad);
            if (bad.getOpcode() == GETFIELD) g.instructions.add(new InsnNode(bad.desc.equals("J") ? POP2 : POP));
            g.instructions.add(new InsnNode(RETURN));
            check(rewriter.rewrite(gap).outcome() == GlCallRewriter.Outcome.INCOMPLETE, "never assumed: " + bad.owner + "." + bad.name + ":" + bad.desc);
        }
    }

    /** A claimed OpenGLxx flag must be backed by a mapping for every function of LWJGL's GLxxC class. */
    private static void testCapabilityPolicy(java.nio.file.Path lwjglJar) throws Exception {
        try (var jar = java.nio.file.FileSystems.newFileSystem(lwjglJar)) {
            java.util.function.Function<String, List<String>> unmapped = version -> {
                String owner = "org/lwjgl/opengl/GL" + version + "C";
                try {
                    ClassNode node = new ClassNode();
                    new ClassReader(java.nio.file.Files.readAllBytes(jar.getPath("/" + owner + ".class"))).accept(node, ClassReader.SKIP_CODE);
                    List<String> gaps = new ArrayList<>();
                    for (MethodNode method : node.methods) {
                        if ((method.access & (ACC_PUBLIC | ACC_STATIC)) != (ACC_PUBLIC | ACC_STATIC) || !method.name.startsWith("gl")) continue;
                        if (!rules.isMapped(owner, method.name, method.desc)) gaps.add(method.name + method.desc);
                    }
                    return gaps;
                } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            };
            for (String claimed : net.vulkanmod.integration.opengl.GlCompatCapabilities.supported()) {
                // Extensions are reviewed one by one (GLSL-level features with no entry points of their own).
                if (claimed.startsWith("GL_")) { check(Set.of("GL_ARB_shader_bit_encoding").contains(claimed), "unreviewed extension claimed: " + claimed); continue; }
                var version = java.util.regex.Pattern.compile("OpenGL([1-4][0-9])").matcher(claimed);
                check(version.matches(), "only fully provable GL versions may be claimed: " + claimed);
                List<String> gaps = unmapped.apply(version.group(1));
                check(gaps.isEmpty(), claimed + " claimed but not fully mapped: " + gaps);
            }
            for (String open : List.of("30", "31", "32", "33")) {
                List<String> gaps = unmapped.apply(open);
                check(gaps.isEmpty(), "unmapped GL" + open + " functions: " + gaps);
                check(!net.vulkanmod.integration.opengl.GlCompatCapabilities.isSupported("OpenGL" + open),
                        "GL" + open + " requires device and semantic review before publication");
            }
        }
    }

    private static ClassNode newWith(String owner, String name, String desc) {
        ClassNode node = newClass("thirdparty/Gap");
        direct(node, "call", owner, name, desc);
        return node;
    }

    private static byte[] glClass(String name, String superName, String... statics) {
        ClassNode node = newClass(name);
        node.superName = superName;
        node.access = ACC_PUBLIC;
        for (String method : statics) {
            int split = method.indexOf('(');
            MethodNode m = method(node, method.substring(0, split), method.substring(split));
            Type returnType = Type.getReturnType(m.desc);
            m.instructions.add(returnType.getSort() == Type.VOID ? new InsnNode(RETURN) : new InsnNode(ICONST_0));
            if (returnType.getSort() != Type.VOID) m.instructions.add(new InsnNode(IRETURN));
        }
        return bytes(node);
    }

    private record ClassFile(String name, byte[] bytes) {
    }

    private static void write(Path root, ClassFile file) throws Exception {
        Path path = root.resolve(file.name + ".class");
        Files.createDirectories(path.getParent());
        Files.write(path, file.bytes);
    }

    private static ClassFile plain(String name) {
        ClassNode node = newClass(name);
        method(node, "nothing", "()V").instructions.add(new InsnNode(RETURN));
        return new ClassFile(name, bytes(node));
    }

    private static ClassFile withCall(String name, String owner, String method, String desc) {
        ClassNode node = newClass(name);
        direct(node, "call", owner, method, desc);
        return new ClassFile(name, bytes(node));
    }

    private static ClassFile mixin(String name, String target, String injectionPoint) {
        ClassNode node = newClass(name);
        AnnotationNode mixin = new AnnotationNode("Lorg/spongepowered/asm/mixin/Mixin;");
        mixin.values = new ArrayList<>(List.of("targets", List.of(target)));
        node.invisibleAnnotations = new ArrayList<>(List.of(mixin));
        MethodNode handler = method(node, "handler", "()V");
        AnnotationNode at = new AnnotationNode("Lorg/spongepowered/asm/mixin/injection/At;");
        at.values = new ArrayList<>(List.of("target", injectionPoint));
        handler.invisibleAnnotations = new ArrayList<>(List.of(at));
        handler.instructions.add(new InsnNode(RETURN));
        return new ClassFile(name, bytes(node));
    }

    private static ClassNode newClass(String name) {
        ClassNode node = new ClassNode(ASM9);
        node.version = V17;
        node.access = ACC_PUBLIC | ACC_FINAL;
        node.name = name;
        node.superName = "java/lang/Object";
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        MethodNode method = new MethodNode(ASM9, ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        node.methods.add(method);
        return method;
    }

    /** Adds a static method that pushes zero arguments for desc, calls owner.name and discards/returns cleanly. */
    private static void direct(ClassNode node, String methodName, String owner, String name, String desc) {
        MethodNode m = method(node, methodName, "()V");
        for (Type argument : Type.getArgumentTypes(desc)) m.instructions.add(new InsnNode(argument.getSort() == Type.LONG ? LCONST_0 : ICONST_0));
        m.instructions.add(new MethodInsnNode(INVOKESTATIC, owner, name, desc, false));
        Type returnType = Type.getReturnType(desc);
        if (returnType.getSize() == 1) m.instructions.add(new InsnNode(POP));
        if (returnType.getSize() == 2) m.instructions.add(new InsnNode(POP2));
        m.instructions.add(new InsnNode(RETURN));
    }

    private static List<String> owners(ClassNode node) {
        List<String> owners = new ArrayList<>();
        for (MethodNode method : node.methods) for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) owners.add(call.owner);
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof Handle h) owners.add(h.getOwner());
        }
        return owners;
    }

    private static byte[] bytes(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void verify(ClassNode node) {
        StringWriter problems = new StringWriter();
        CheckClassAdapter.verify(new ClassReader(bytes(node)), ServiceRegressionTest.class.getClassLoader(), false, new PrintWriter(problems));
        check(problems.toString().isBlank(), "ASM verification of " + node.name + ": " + problems);
    }

    private static void rejects(Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            assertions++;
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
}
