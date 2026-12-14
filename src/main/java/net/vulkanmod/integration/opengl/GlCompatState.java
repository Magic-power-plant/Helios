package net.vulkanmod.integration.opengl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.Arrays;

/**
 * Render-thread-owned semantic state for the covered Vulkan-backed GL contract.
 * Backend fields may cache translated values, but compatibility reads come from this object.
 */
public final class GlCompatState {
    public static final int MAX_TEXTURE_UNITS = 48;
    private long drawStateVersion;
    /** O(1) prepared-draw invalidation. Versions are never captured/restored by scopes. */
    public long drawStateVersion() { return Math.addExact(drawStateVersion,GlDrawStateVersion.resourcesVersion()); }
    /** External object stores call this after actual mutations consumed by a draw. */
    public void markDrawStateChanged() { drawStateVersion = Math.incrementExact(drawStateVersion); }
    public void invalidateDrawState() { markDrawStateChanged(); }

    private final GlCompatErrors errors = new GlCompatErrors();
    private net.vulkanmod.gl.GlSamplerObjects samplers;
    private GlVertexAttributeConstants vertexAttributes;
    private GlSmallState smallState;
    private final int[] textureBindings = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindingsMS = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindingsMSArray = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindingsArray = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindingsCube = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindings3D = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindingsBuffer = new int[MAX_TEXTURE_UNITS];
    private final int[] textureBindings1D = new int[MAX_TEXTURE_UNITS];

    public static final int MAX_DRAW_BUFFERS = 8;
    private int drawBufferLimit = MAX_DRAW_BUFFERS;
    public int maxDrawBuffers() { return drawBufferLimit; }
    /** Logical-device setup only; GL operations cannot manufacture a larger hardware capacity. */
    public void configureDrawBufferLimit(int limit) {
        if (limit < 1 || limit > MAX_DRAW_BUFFERS) throw new IllegalArgumentException("Invalid draw buffer implementation limit");
        if (drawBufferLimit != limit) { drawBufferLimit = limit; markDrawStateChanged(); }
    }
    private final boolean[] indexedBlend = new boolean[MAX_DRAW_BUFFERS];
    private final int[] indexedMasks = new int[MAX_DRAW_BUFFERS];
    private boolean blendEnabled;
    private boolean cubeMapSeamless;
    private boolean lineSmooth;
    private boolean polygonSmooth;
    private boolean dither = true;
    private boolean programPointSize;
    private int blendSrcRgb;
    private int blendDstRgb;
    private int blendSrcAlpha;
    private int blendDstAlpha;
    private int blendEquationRgb;
    private int blendEquationAlpha;

    private boolean depthTestEnabled;
    private boolean depthWriteMask;
    private int depthCompareFunction;
    private float clearDepth;

    private boolean stencilTestEnabled;
    private StencilFaceState frontStencil;
    private StencilFaceState backStencil;
    private int clearStencil;
    private float clearColorRed;
    private float clearColorGreen;
    private float clearColorBlue;
    private float clearColorAlpha;

    private boolean cullEnabled;
    private int cullFace;
    private int frontFace;
    private int polygonMode;
    private boolean polygonOffsetEnabled;
    private boolean logicOpEnabled;
    private int logicOpFunction;

    private boolean colorMaskRed;
    private boolean colorMaskGreen;
    private boolean colorMaskBlue;
    private boolean colorMaskAlpha;
    private int viewportX;
    private int viewportY;
    private int viewportWidth;
    private int viewportHeight;
    private boolean scissorEnabled;
    private int scissorX;
    private int scissorY;
    private int scissorWidth;
    private int scissorHeight;

    private int activeTexture;
    private int arrayBuffer;
    private int elementArrayBuffer;
    private int vertexArray;
    private int drawFramebuffer;
    private int readFramebuffer;
    private int renderbuffer;
    private int currentProgram;

    private int packAlignment;
    private int unpackAlignment;
    private int packRowLength;
    private int unpackRowLength;
    private int packSkipPixels;
    private int unpackSkipPixels;
    private int packSkipRows;
    private int unpackSkipRows;
    private int packImageHeight, unpackImageHeight, packSkipImages, unpackSkipImages;

    public GlCompatState() {
        reset();
    }

    /** Restores the renderer's verified initial state, including its pre-existing blend default. */
    public void reset() {
        errors.clear();
        samplers = new net.vulkanmod.gl.GlSamplerObjects(MAX_TEXTURE_UNITS, errors::record, this::markDrawStateChanged);
        vertexAttributes = new GlVertexAttributeConstants(16, errors::record, this::markDrawStateChanged);
        smallState = new GlSmallState(errors::record, this::markDrawStateChanged);
        Arrays.fill(textureBindings, 0);
        Arrays.fill(textureBindingsArray, 0);
        Arrays.fill(textureBindingsMS, 0);
        Arrays.fill(textureBindingsMSArray, 0);
        Arrays.fill(textureBindingsCube, 0);
        Arrays.fill(textureBindings3D, 0);
        Arrays.fill(textureBindingsBuffer, 0);
        Arrays.fill(textureBindings1D, 0);

        blendEnabled = true;
        Arrays.fill(indexedBlend, true);
        Arrays.fill(indexedMasks, 15);
        cubeMapSeamless = false;
        lineSmooth = polygonSmooth = false;
        dither = true;
        programPointSize = false;
        blendSrcRgb = GL11.GL_SRC_ALPHA;
        blendDstRgb = GL11.GL_ONE_MINUS_SRC_ALPHA;
        blendSrcAlpha = GL11.GL_ONE;
        blendDstAlpha = GL11.GL_ZERO;
        blendEquationRgb = GL14.GL_FUNC_ADD;
        blendEquationAlpha = GL14.GL_FUNC_ADD;

        depthTestEnabled = true;
        depthWriteMask = true;
        depthCompareFunction = GL11.GL_LEQUAL;
        clearDepth = 1.0f;

        stencilTestEnabled = false;
        frontStencil = StencilFaceState.defaults();
        backStencil = StencilFaceState.defaults();
        clearStencil = 0;
        clearColorRed = clearColorGreen = clearColorBlue = 0.0f;
        clearColorAlpha = 0.0f;

        cullEnabled = true;
        cullFace = GL11.GL_BACK;
        frontFace = GL11.GL_CCW;
        polygonMode = GL11.GL_FILL;
        polygonOffsetEnabled = false;
        logicOpEnabled = false;
        logicOpFunction = GL11.GL_COPY;

        colorMaskRed = true;
        colorMaskGreen = true;
        colorMaskBlue = true;
        colorMaskAlpha = true;
        viewportX = viewportY = viewportWidth = viewportHeight = 0;
        scissorEnabled = false;
        scissorX = scissorY = scissorWidth = scissorHeight = 0;

        activeTexture = GL13.GL_TEXTURE0;
        arrayBuffer = elementArrayBuffer = vertexArray = 0;
        drawFramebuffer = readFramebuffer = renderbuffer = currentProgram = 0;

        packAlignment = unpackAlignment = 4;
        packRowLength = unpackRowLength = 0;
        packSkipPixels = unpackSkipPixels = 0;
        packSkipRows = unpackSkipRows = 0;
        packImageHeight = unpackImageHeight = packSkipImages = unpackSkipImages = 0;
        markDrawStateChanged();
    }

    public GlVertexAttributeConstants vertexAttributes() { return vertexAttributes; }
    public GlSmallState smallState() { return smallState; }
    public float[] blendColor() { return smallState.blendColor(); }
    public double[] depthRange() { return smallState.depthRange(); }
    public double depthRangeNear() { return smallState.depthRangeNear(); }
    public double depthRangeFar() { return smallState.depthRangeFar(); }
    public float pointSize() { return smallState.pointSize(); }
    public float sampleCoverageValue() { return smallState.sampleCoverageValue(); }
    public boolean sampleCoverageInvert() { return smallState.sampleCoverageInvert(); }
    public int sampleMask(int word) { return smallState.sampleMask(word); }
    public int maxSampleMaskWords() { return GlSmallState.SAMPLE_MASK_WORDS; }
    public boolean sampleCoverageEnabled() { return smallState.sampleCoverageEnabled(); }
    public boolean sampleMaskEnabled() { return smallState.sampleMaskEnabled(); }
    public int provokingVertex() { return smallState.provokingVertex(); }
    public int primitiveRestartIndex() { return smallState.primitiveRestartIndex(); }
    public boolean primitiveRestartEnabled() { return smallState.primitiveRestartEnabled(); }
    public int clampReadColor() { return smallState.clampReadColor(); }

    // Core point parameters (GL 1.4/2.0); validation and rendering limits live in GlPointParameters.
    private float pointFadeThresholdSize = 1.0f;
    private int pointSpriteCoordOrigin = 0x8CA2; // GL_UPPER_LEFT
    public float pointFadeThresholdSize() { return pointFadeThresholdSize; }
    public int pointSpriteCoordOrigin() { return pointSpriteCoordOrigin; }
    public void setPointFadeThresholdSize(float value) { pointFadeThresholdSize = value; }
    public void setPointSpriteCoordOrigin(int value) { pointSpriteCoordOrigin = value; }

    public net.vulkanmod.gl.GlSamplerObjects samplers() {
        return samplers;
    }

    public GlCompatErrors errors() {
        return errors;
    }

    public boolean enable(int cap) {
        return setCapability(cap, true);
    }

    public boolean disable(int cap) {
        return setCapability(cap, false);
    }

    public boolean isEnabled(int cap) {
        return switch (cap) {
            case GlSmallState.SAMPLE_COVERAGE, GlSmallState.SAMPLE_MASK, GlSmallState.MULTISAMPLE, GlSmallState.PRIMITIVE_RESTART -> smallState.isEnabled(cap);
            case GL11.GL_BLEND -> blendEnabled;
            case 0x884F -> cubeMapSeamless; // GL_TEXTURE_CUBE_MAP_SEAMLESS
            case GL11.GL_LINE_SMOOTH -> lineSmooth;
            case GL11.GL_POLYGON_SMOOTH -> polygonSmooth;
            case GL11.GL_DITHER -> dither;
            case 0x8642 -> programPointSize;
            case GL11.GL_DEPTH_TEST -> depthTestEnabled;
            case GL11.GL_STENCIL_TEST -> stencilTestEnabled;
            case GL11.GL_CULL_FACE -> cullEnabled;
            case GL11.GL_SCISSOR_TEST -> scissorEnabled;
            case GL11.GL_POLYGON_OFFSET_FILL -> polygonOffsetEnabled;
            case GL11.GL_COLOR_LOGIC_OP -> logicOpEnabled;
            default -> unsupportedBoolean(cap);
        };
    }

    private boolean setCapability(int cap, boolean enabled) {
        switch (cap) {
            case GlSmallState.SAMPLE_COVERAGE, GlSmallState.SAMPLE_MASK, GlSmallState.MULTISAMPLE, GlSmallState.PRIMITIVE_RESTART -> { return smallState.setCapability(cap,enabled); }
            case GL11.GL_BLEND -> {
                boolean same=blendEnabled==enabled;
                for(boolean value:indexedBlend) same &= value==enabled;
                if(same)return true;
                blendEnabled = enabled; Arrays.fill(indexedBlend, enabled);
            }
            case 0x884F -> { if(cubeMapSeamless==enabled)return true; cubeMapSeamless=enabled; }
            case GL11.GL_LINE_SMOOTH -> { if (lineSmooth == enabled) return true; lineSmooth = enabled; }
            case GL11.GL_POLYGON_SMOOTH -> { if (polygonSmooth == enabled) return true; polygonSmooth = enabled; }
            case GL11.GL_DITHER -> { if (dither == enabled) return true; dither = enabled; }
            case 0x8642 -> { if (programPointSize == enabled) return true; programPointSize = enabled; }
            case GL11.GL_DEPTH_TEST -> { if(depthTestEnabled==enabled)return true; depthTestEnabled=enabled; }
            case GL11.GL_STENCIL_TEST -> { if(stencilTestEnabled==enabled)return true; stencilTestEnabled=enabled; }
            case GL11.GL_CULL_FACE -> { if(cullEnabled==enabled)return true; cullEnabled=enabled; }
            case GL11.GL_SCISSOR_TEST -> { if(scissorEnabled==enabled)return true; scissorEnabled=enabled; }
            case GL11.GL_POLYGON_OFFSET_FILL -> { if(polygonOffsetEnabled==enabled)return true; polygonOffsetEnabled=enabled; }
            case GL11.GL_COLOR_LOGIC_OP -> { if(logicOpEnabled==enabled)return true; logicOpEnabled=enabled; }
            default -> {
                errors.record(GlCompatErrors.GL_INVALID_ENUM);
                return false;
            }
        }
        markDrawStateChanged();
        return true;
    }

    private boolean unsupportedBoolean(int value) {
        errors.record(GlCompatErrors.GL_INVALID_ENUM);
        return false;
    }

    public boolean setBlendFunc(int src, int dst) {
        return setBlendFuncSeparate(src, dst, src, dst);
    }

    public boolean setBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        if (!isBlendFactor(srcRgb) || !isBlendFactor(dstRgb)
                || !isBlendFactor(srcAlpha) || !isBlendFactor(dstAlpha)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        if(blendSrcRgb==srcRgb && blendDstRgb==dstRgb && blendSrcAlpha==srcAlpha && blendDstAlpha==dstAlpha)return true;
        blendSrcRgb = srcRgb;
        blendDstRgb = dstRgb;
        blendSrcAlpha = srcAlpha;
        blendDstAlpha = dstAlpha;
        markDrawStateChanged();
        return true;
    }

    public boolean setBlendEquation(int rgb, int alpha) {
        if (!isBlendEquation(rgb) || !isBlendEquation(alpha)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        if(blendEquationRgb==rgb && blendEquationAlpha==alpha)return true;
        blendEquationRgb = rgb;
        blendEquationAlpha = alpha;
        markDrawStateChanged();
        return true;
    }

    public boolean setDepthFunc(int function) {
        if (!isCompareFunction(function)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        if(depthCompareFunction!=function){depthCompareFunction=function;markDrawStateChanged();}
        return true;
    }

    public void setDepthMask(boolean enabled) {
        if(depthWriteMask!=enabled){depthWriteMask=enabled;markDrawStateChanged();}
    }

    public boolean setClearDepth(double depth) {
        if (Double.isNaN(depth) || depth < 0.0 || depth > 1.0) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return false;
        }
        if(Float.floatToIntBits(clearDepth)!=Float.floatToIntBits((float)depth)){clearDepth=(float)depth;markDrawStateChanged();}
        return true;
    }

    public void setStencilFunc(int function, int reference, int mask) {
        setStencilFuncSeparate(GL11.GL_FRONT_AND_BACK, function, reference, mask);
    }

    public void setStencilFuncSeparate(int face, int function, int reference, int mask) {
        if (!isCompareFunction(function)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if (!validStencilFace(face)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if (face == GL11.GL_FRONT || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=frontStencil.withFunction(function, reference, mask);
            if(!frontStencil.equals(replacement)){frontStencil=replacement;markDrawStateChanged();}
        }
        if (face == GL11.GL_BACK || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=backStencil.withFunction(function, reference, mask);
            if(!backStencil.equals(replacement)){backStencil=replacement;markDrawStateChanged();}
        }
    }

    public void setStencilMask(int mask) {
        setStencilMaskSeparate(GL11.GL_FRONT_AND_BACK, mask);
    }

    public void setStencilMaskSeparate(int face, int mask) {
        if (!validStencilFace(face)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if (face == GL11.GL_FRONT || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=frontStencil.withWriteMask(mask);
            if(!frontStencil.equals(replacement)){frontStencil=replacement;markDrawStateChanged();}
        }
        if (face == GL11.GL_BACK || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=backStencil.withWriteMask(mask);
            if(!backStencil.equals(replacement)){backStencil=replacement;markDrawStateChanged();}
        }
    }

    public void setStencilOp(int fail, int depthFail, int pass) {
        setStencilOpSeparate(GL11.GL_FRONT_AND_BACK, fail, depthFail, pass);
    }

    public void setStencilOpSeparate(int face, int fail, int depthFail, int pass) {
        if (!isStencilOperation(fail) || !isStencilOperation(depthFail) || !isStencilOperation(pass)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if (!validStencilFace(face)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if (face == GL11.GL_FRONT || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=frontStencil.withOperations(fail, depthFail, pass);
            if(!frontStencil.equals(replacement)){frontStencil=replacement;markDrawStateChanged();}
        }
        if (face == GL11.GL_BACK || face == GL11.GL_FRONT_AND_BACK) {
            StencilFaceState replacement=backStencil.withOperations(fail, depthFail, pass);
            if(!backStencil.equals(replacement)){backStencil=replacement;markDrawStateChanged();}
        }
    }

    public void setClearStencil(int value) {
        if(clearStencil!=value){clearStencil=value;markDrawStateChanged();}
    }

    public void setClearColor(float red, float green, float blue, float alpha) {
        if(Float.floatToIntBits(clearColorRed)==Float.floatToIntBits(red) && Float.floatToIntBits(clearColorGreen)==Float.floatToIntBits(green)
                && Float.floatToIntBits(clearColorBlue)==Float.floatToIntBits(blue) && Float.floatToIntBits(clearColorAlpha)==Float.floatToIntBits(alpha))return;
        clearColorRed = red;
        clearColorGreen = green;
        clearColorBlue = blue;
        clearColorAlpha = alpha;
        markDrawStateChanged();
    }

    public boolean setLogicOp(int operation) {
        if (!isLogicOperation(operation)) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        if(logicOpFunction!=operation){logicOpFunction=operation;markDrawStateChanged();}
        return true;
    }

    public void setCullFace(int face) {
        if (face != GL11.GL_FRONT && face != GL11.GL_BACK && face != GL11.GL_FRONT_AND_BACK) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if(cullFace!=face){cullFace=face;markDrawStateChanged();}
    }

    public void setFrontFace(int face) {
        if (face != GL11.GL_CW && face != GL11.GL_CCW) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if(frontFace!=face){frontFace=face;markDrawStateChanged();}
    }

    public boolean setPolygonMode(int mode) {
        if (mode != GL11.GL_POINT && mode != GL11.GL_LINE && mode != GL11.GL_FILL) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        if(polygonMode!=mode){polygonMode=mode;markDrawStateChanged();}
        return true;
    }

    public void setColorMask(boolean red, boolean green, boolean blue, boolean alpha) {
        int bits=colorBits(red,green,blue,alpha);
        boolean same=colorMaskRed==red && colorMaskGreen==green && colorMaskBlue==blue && colorMaskAlpha==alpha;
        for(int mask:indexedMasks)same &= mask==bits;
        if(same)return;
        colorMaskRed = red;
        colorMaskGreen = green;
        colorMaskBlue = blue;
        colorMaskAlpha = alpha;
        Arrays.fill(indexedMasks,bits);
        markDrawStateChanged();
    }

    private static int colorBits(boolean r, boolean g, boolean b, boolean a) {
        return (r ? 1 : 0) | (g ? 2 : 0) | (b ? 4 : 0) | (a ? 8 : 0);
    }
    private boolean validDrawIndex(int index) {
        if (index < 0 || index >= drawBufferLimit) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE); return false;
        }
        return true;
    }
    public boolean indexedBlendEnabled(int index) {
        return validDrawIndex(index) && indexedBlend[index];
    }
    /** RGBA write bits, matching Vulkan VkColorComponentFlagBits. */
    public int indexedColorMask(int index) {
        return validDrawIndex(index) ? indexedMasks[index] : 0;
    }
    public boolean setIndexedBlendEnabled(int index, boolean enabled) {
        if (!validDrawIndex(index)) return false;
        if(indexedBlend[index]==enabled && (index!=0 || blendEnabled==enabled))return true;
        indexedBlend[index] = enabled;
        if (index == 0) blendEnabled = enabled;
        markDrawStateChanged();
        return true;
    }
    public boolean setIndexedColorMask(int index, boolean r, boolean g, boolean b, boolean a) {
        if (!validDrawIndex(index)) return false;
        int bits=colorBits(r,g,b,a);
        if(indexedMasks[index]==bits)return true;
        indexedMasks[index]=bits;
        if (index == 0) { colorMaskRed=r; colorMaskGreen=g; colorMaskBlue=b; colorMaskAlpha=a; }
        markDrawStateChanged();
        return true;
    }
    public boolean setIndexedCapability(int cap, int index, boolean enabled) {
        if (cap != GL11.GL_BLEND) { errors.record(GlCompatErrors.GL_INVALID_ENUM); return false; }
        return setIndexedBlendEnabled(index, enabled);
    }
    public boolean isEnabledIndexed(int cap, int index) {
        if (cap != GL11.GL_BLEND) { errors.record(GlCompatErrors.GL_INVALID_ENUM); return false; }
        return indexedBlendEnabled(index);
    }
    public static final class IndexedColorState {
        private final int blendBits;
        private final int maskBits;

        public IndexedColorState(java.util.List<Boolean> blends, java.util.List<Integer> masks) {
            if (blends.size() != MAX_DRAW_BUFFERS || masks.size() != MAX_DRAW_BUFFERS)
                throw new IllegalArgumentException("Eight indexed blend/mask states required");
            int packedBlends = 0;
            int packedMasks = 0;
            for (int i = 0; i < MAX_DRAW_BUFFERS; i++) {
                if (blends.get(i)) packedBlends |= 1 << i;
                int mask = masks.get(i);
                if (mask < 0 || mask > 15)
                    throw new IllegalArgumentException("Eight valid indexed blend/mask states required");
                packedMasks |= mask << (i * 4);
            }
            this.blendBits = packedBlends;
            this.maskBits = packedMasks;
        }

        private IndexedColorState(int blendBits, int maskBits) {
            this.blendBits = blendBits;
            this.maskBits = maskBits;
        }

        public static IndexedColorState packed(int blendBits, int maskBits) {
            return new IndexedColorState(blendBits & 0xFF, maskBits);
        }

        public static IndexedColorState capture(boolean[] blends, int[] masks) {
            int blendBits = 0;
            int maskBits = 0;
            for (int i = 0; i < MAX_DRAW_BUFFERS; i++) {
                if (blends[i]) blendBits |= 1 << i;
                maskBits |= masks[i] << (i * 4);
            }
            return new IndexedColorState(blendBits, maskBits);
        }

        public boolean blend(int index) { return (blendBits & (1 << index)) != 0; }
        public int mask(int index) { return (maskBits >>> (index * 4)) & 15; }

        public java.util.List<Boolean> blends() {
            var values = new java.util.ArrayList<Boolean>(MAX_DRAW_BUFFERS);
            for (int i = 0; i < MAX_DRAW_BUFFERS; i++) values.add(blend(i));
            return java.util.List.copyOf(values);
        }

        public java.util.List<Integer> masks() {
            var values = new java.util.ArrayList<Integer>(MAX_DRAW_BUFFERS);
            for (int i = 0; i < MAX_DRAW_BUFFERS; i++) values.add(mask(i));
            return java.util.List.copyOf(values);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof IndexedColorState state
                    && blendBits == state.blendBits && maskBits == state.maskBits;
        }

        @Override
        public int hashCode() { return 31 * blendBits + maskBits; }
    }
    public IndexedColorState indexedColorState() {
        return IndexedColorState.capture(indexedBlend, indexedMasks);
    }
    /** Trusted immutable scope restore; generic setters would overwrite all indices. */
    public void restoreIndexedColorState(IndexedColorState saved) {
        for(int i=0;i<MAX_DRAW_BUFFERS;i++){indexedBlend[i]=saved.blend(i);indexedMasks[i]=saved.mask(i);}
        blendEnabled=indexedBlend[0];
        int mask=indexedMasks[0];
        colorMaskRed=(mask&1)!=0; colorMaskGreen=(mask&2)!=0;
        colorMaskBlue=(mask&4)!=0; colorMaskAlpha=(mask&8)!=0;
        markDrawStateChanged();
    }

    public void setViewport(int x, int y, int width, int height) {
        if (width < 0 || height < 0) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        if(viewportX==x && viewportY==y && viewportWidth==width && viewportHeight==height)return;
        viewportX = x;
        viewportY = y;
        viewportWidth = width;
        viewportHeight = height;
        markDrawStateChanged();
    }

    public void setScissorBox(int x, int y, int width, int height) {
        if (width < 0 || height < 0) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        if(scissorX==x && scissorY==y && scissorWidth==width && scissorHeight==height)return;
        scissorX = x;
        scissorY = y;
        scissorWidth = width;
        scissorHeight = height;
        markDrawStateChanged();
    }

    public void activeTexture(int texture) {
        if (texture < GL13.GL_TEXTURE0 || texture >= GL13.GL_TEXTURE0 + MAX_TEXTURE_UNITS) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return;
        }
        if(activeTexture!=texture){activeTexture=texture;markDrawStateChanged();}
    }

    public void bindTexture2D(int texture) {
        bindTexture(GL11.GL_TEXTURE_2D, texture);
    }

    private int[] textureBindingsForTarget(int target) {
        return switch (target) {
            case GL11.GL_TEXTURE_2D -> textureBindings;
            case 0x9100 -> textureBindingsMS;
            case 0x9102 -> textureBindingsMSArray;
            case 0x8C1A -> textureBindingsArray; // GL_TEXTURE_2D_ARRAY
            case GL13.GL_TEXTURE_CUBE_MAP -> textureBindingsCube;
            case GL12.GL_TEXTURE_3D -> textureBindings3D;
            case 0x8C2A -> textureBindingsBuffer; // GL_TEXTURE_BUFFER
            case 0x0DE0 -> textureBindings1D; // GL_TEXTURE_1D
            default -> null;
        };
    }

    /** Binding state only: name creation and immutable target validation belong to the object store. */
    public boolean bindTexture(int target, int texture) {
        int[] bindings = textureBindingsForTarget(target);
        if (bindings == null) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return false;
        }
        int unit=activeTexture-GL13.GL_TEXTURE0;
        if(bindings[unit]!=texture){bindings[unit]=texture;markDrawStateChanged();}
        return true;
    }

    public int textureBinding(int unit, int target) {
        int[] bindings = textureBindingsForTarget(target);
        if (bindings == null) {
            errors.record(GlCompatErrors.GL_INVALID_ENUM);
            return 0;
        }
        if (unit < 0 || unit >= MAX_TEXTURE_UNITS) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return 0;
        }
        return bindings[unit];
    }

    public void deleteTextureBindings(int texture) {
        for (int[] bindings : new int[][] { textureBindings, textureBindingsMS, textureBindingsMSArray, textureBindingsArray, textureBindingsCube, textureBindings3D, textureBindingsBuffer, textureBindings1D }) {
            for (int unit = 0; unit < bindings.length; unit++)
                if (bindings[unit] == texture) { bindings[unit]=0;markDrawStateChanged(); }
        }
    }

    public void bindArrayBuffer(int buffer) {
        if(validBinding(buffer) && arrayBuffer!=buffer){arrayBuffer=buffer;markDrawStateChanged();}
    }

    public void bindElementArrayBuffer(int buffer) {
        if(validBinding(buffer) && elementArrayBuffer!=buffer){elementArrayBuffer=buffer;markDrawStateChanged();}
    }

    public void bindVertexArray(int array) {
        if(validBinding(array) && vertexArray!=array){vertexArray=array;markDrawStateChanged();}
    }

    public void bindDrawFramebuffer(int framebuffer) {
        if(validBinding(framebuffer) && drawFramebuffer!=framebuffer){drawFramebuffer=framebuffer;markDrawStateChanged();}
    }

    public void bindReadFramebuffer(int framebuffer) {
        if(validBinding(framebuffer) && readFramebuffer!=framebuffer){readFramebuffer=framebuffer;markDrawStateChanged();}
    }

    public void bindRenderbuffer(int buffer) {
        if(validBinding(buffer) && renderbuffer!=buffer){renderbuffer=buffer;markDrawStateChanged();}
    }

    public void useProgram(int program) {
        if(validBinding(program) && currentProgram!=program){currentProgram=program;markDrawStateChanged();}
    }

    private boolean validBinding(int id) {
        if (id < 0) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return false;
        }
        return true;
    }

    public void pixelStore(int pname, int value) {
        if (value < 0) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return;
        }
        switch (pname) {
            case GL11.GL_PACK_ALIGNMENT -> {
                if (!validAlignment(value)) return;
                if(packAlignment!=value){packAlignment=value;markDrawStateChanged();}
            }
            case GL11.GL_UNPACK_ALIGNMENT -> {
                if (!validAlignment(value)) return;
                if(unpackAlignment!=value){unpackAlignment=value;markDrawStateChanged();}
            }
            case GL12.GL_PACK_ROW_LENGTH -> { if(packRowLength!=value){packRowLength=value;markDrawStateChanged();} }
            case GL12.GL_UNPACK_ROW_LENGTH -> { if(unpackRowLength!=value){unpackRowLength=value;markDrawStateChanged();} }
            case GL12.GL_PACK_SKIP_PIXELS -> { if(packSkipPixels!=value){packSkipPixels=value;markDrawStateChanged();} }
            case GL12.GL_UNPACK_SKIP_PIXELS -> { if(unpackSkipPixels!=value){unpackSkipPixels=value;markDrawStateChanged();} }
            case GL12.GL_PACK_SKIP_ROWS -> { if(packSkipRows!=value){packSkipRows=value;markDrawStateChanged();} }
            case GL12.GL_UNPACK_SKIP_ROWS -> { if(unpackSkipRows!=value){unpackSkipRows=value;markDrawStateChanged();} }
            case GL12.GL_PACK_IMAGE_HEIGHT -> { if(packImageHeight!=value){packImageHeight=value;markDrawStateChanged();} }
            case GL12.GL_UNPACK_IMAGE_HEIGHT -> { if(unpackImageHeight!=value){unpackImageHeight=value;markDrawStateChanged();} }
            case GL12.GL_PACK_SKIP_IMAGES -> { if(packSkipImages!=value){packSkipImages=value;markDrawStateChanged();} }
            case GL12.GL_UNPACK_SKIP_IMAGES -> { if(unpackSkipImages!=value){unpackSkipImages=value;markDrawStateChanged();} }
            default -> errors.record(GlCompatErrors.GL_INVALID_ENUM);
        }
    }

    private boolean validAlignment(int value) {
        if (value != 1 && value != 2 && value != 4 && value != 8) {
            errors.record(GlCompatErrors.GL_INVALID_VALUE);
            return false;
        }
        return true;
    }

    public int getInteger(int pname) {
        return switch (pname) {
            case GL13.GL_ACTIVE_TEXTURE -> activeTexture;
            case 0x884F -> cubeMapSeamless ? 1 : 0;
            case GL11.GL_LINE_SMOOTH, GL11.GL_POLYGON_SMOOTH, GL11.GL_DITHER, 0x8642 -> isEnabled(pname) ? 1 : 0;
            case GL11.GL_TEXTURE_BINDING_2D -> textureBindings[activeTexture - GL13.GL_TEXTURE0];
            case GL12.GL_TEXTURE_BINDING_3D -> textureBindings3D[activeTexture - GL13.GL_TEXTURE0];
            case GL13.GL_TEXTURE_BINDING_CUBE_MAP -> textureBindingsCube[activeTexture - GL13.GL_TEXTURE0];
            case 0x9104 -> textureBindingsMS[activeTexture - GL13.GL_TEXTURE0];
            case 0x9105 -> textureBindingsMSArray[activeTexture - GL13.GL_TEXTURE0];
            case 0x8C1D -> textureBindingsArray[activeTexture - GL13.GL_TEXTURE0]; // GL_TEXTURE_BINDING_2D_ARRAY
            case 0x8068 -> textureBindings1D[activeTexture - GL13.GL_TEXTURE0]; // GL_TEXTURE_BINDING_1D
            case GL15.GL_ARRAY_BUFFER_BINDING -> arrayBuffer;
            case GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING -> elementArrayBuffer;
            case GL30.GL_VERTEX_ARRAY_BINDING -> vertexArray;
            case GL30.GL_DRAW_FRAMEBUFFER_BINDING -> drawFramebuffer;
            case GL30.GL_READ_FRAMEBUFFER_BINDING -> readFramebuffer;
            case GL30.GL_RENDERBUFFER_BINDING -> renderbuffer;
            case GL20.GL_CURRENT_PROGRAM -> currentProgram;
            case GL11.GL_DEPTH_FUNC -> depthCompareFunction;
            case GL11.GL_DEPTH_WRITEMASK -> depthWriteMask ? 1 : 0;
            case GL14.GL_BLEND_SRC_RGB -> blendSrcRgb;
            case GL14.GL_BLEND_DST_RGB -> blendDstRgb;
            case GL14.GL_BLEND_SRC_ALPHA -> blendSrcAlpha;
            case GL14.GL_BLEND_DST_ALPHA -> blendDstAlpha;
            case GL20.GL_BLEND_EQUATION_RGB -> blendEquationRgb;
            case GL20.GL_BLEND_EQUATION_ALPHA -> blendEquationAlpha;
            case GL11.GL_STENCIL_FUNC -> frontStencil.compareFunction;
            case GL11.GL_STENCIL_REF -> frontStencil.reference;
            case GL11.GL_STENCIL_VALUE_MASK -> frontStencil.compareMask;
            case GL11.GL_STENCIL_WRITEMASK -> frontStencil.writeMask;
            case GL20.GL_STENCIL_BACK_FUNC -> backStencil.compareFunction;
            case GL20.GL_STENCIL_BACK_REF -> backStencil.reference;
            case GL20.GL_STENCIL_BACK_VALUE_MASK -> backStencil.compareMask;
            case GL20.GL_STENCIL_BACK_WRITEMASK -> backStencil.writeMask;
            case GL11.GL_CULL_FACE_MODE -> cullFace;
            case GL11.GL_FRONT_FACE -> frontFace;
            case GL11.GL_STENCIL_CLEAR_VALUE -> clearStencil;
            case GL11.GL_PACK_ALIGNMENT -> packAlignment;
            case GL11.GL_UNPACK_ALIGNMENT -> unpackAlignment;
            case GL12.GL_PACK_ROW_LENGTH -> packRowLength;
            case GL12.GL_UNPACK_ROW_LENGTH -> unpackRowLength;
            case GL12.GL_PACK_SKIP_PIXELS -> packSkipPixels;
            case GL12.GL_UNPACK_SKIP_PIXELS -> unpackSkipPixels;
            case GL12.GL_PACK_SKIP_ROWS -> packSkipRows;
            case GL12.GL_UNPACK_SKIP_ROWS -> unpackSkipRows;
            case GL12.GL_PACK_IMAGE_HEIGHT -> packImageHeight;
            case GL12.GL_UNPACK_IMAGE_HEIGHT -> unpackImageHeight;
            case GL12.GL_PACK_SKIP_IMAGES -> packSkipImages;
            case GL12.GL_UNPACK_SKIP_IMAGES -> unpackSkipImages;
            default -> unsupportedInteger(pname);
        };
    }

    private int unsupportedInteger(int pname) {
        errors.record(GlCompatErrors.GL_INVALID_ENUM);
        return 0;
    }

    private static boolean validStencilFace(int face) {
        return face == GL11.GL_FRONT || face == GL11.GL_BACK || face == GL11.GL_FRONT_AND_BACK;
    }

    private static boolean isCompareFunction(int value) {
        return value >= GL11.GL_NEVER && value <= GL11.GL_ALWAYS;
    }

    private static boolean isBlendEquation(int value) {
        return value == GL14.GL_FUNC_ADD || value == GL14.GL_MIN || value == GL14.GL_MAX
                || value == GL14.GL_FUNC_SUBTRACT || value == GL14.GL_FUNC_REVERSE_SUBTRACT;
    }

    private static boolean isBlendFactor(int value) {
        return value == GL11.GL_ZERO || value == GL11.GL_ONE
                || value == GL11.GL_SRC_COLOR || value == GL11.GL_ONE_MINUS_SRC_COLOR
                || value == GL11.GL_DST_COLOR || value == GL11.GL_ONE_MINUS_DST_COLOR
                || value == GL11.GL_SRC_ALPHA || value == GL11.GL_ONE_MINUS_SRC_ALPHA
                || value == GL11.GL_DST_ALPHA || value == GL11.GL_ONE_MINUS_DST_ALPHA
                || value == GL14.GL_CONSTANT_COLOR || value == GL14.GL_ONE_MINUS_CONSTANT_COLOR
                || value == GL14.GL_CONSTANT_ALPHA || value == GL14.GL_ONE_MINUS_CONSTANT_ALPHA
                || value == GL14.GL_SRC_ALPHA_SATURATE
                // GL 3.3 dual-source factors: SRC1_COLOR, ONE_MINUS_SRC1_COLOR, SRC1_ALPHA, ONE_MINUS_SRC1_ALPHA.
                || value == 0x88F9 || value == 0x88FA || value == 0x8589 || value == 0x88FB;
    }

    private static boolean isStencilOperation(int value) {
        return value == GL11.GL_KEEP || value == GL11.GL_ZERO || value == GL11.GL_REPLACE
                || value == GL11.GL_INCR || value == GL11.GL_DECR || value == GL11.GL_INVERT
                || value == GL14.GL_INCR_WRAP || value == GL14.GL_DECR_WRAP;
    }

    private static boolean isLogicOperation(int value) {
        return value == GL11.GL_CLEAR || value == GL11.GL_SET || value == GL11.GL_COPY
                || value == GL11.GL_COPY_INVERTED || value == GL11.GL_NOOP || value == GL11.GL_INVERT
                || value == GL11.GL_AND || value == GL11.GL_NAND || value == GL11.GL_OR
                || value == GL11.GL_NOR || value == GL11.GL_XOR || value == GL11.GL_EQUIV
                || value == GL11.GL_AND_REVERSE || value == GL11.GL_AND_INVERTED
                || value == GL11.GL_OR_REVERSE || value == GL11.GL_OR_INVERTED;
    }

    public boolean cubeMapSeamless() { return cubeMapSeamless; }
    public boolean blendEnabled() { return blendEnabled; }
    public int blendSrcRgb() { return blendSrcRgb; }
    public int blendDstRgb() { return blendDstRgb; }
    public int blendSrcAlpha() { return blendSrcAlpha; }
    public int blendDstAlpha() { return blendDstAlpha; }
    public int blendEquationRgb() { return blendEquationRgb; }
    public int blendEquationAlpha() { return blendEquationAlpha; }
    public boolean depthTestEnabled() { return depthTestEnabled; }
    public boolean depthWriteMask() { return depthWriteMask; }
    public int depthCompareFunction() { return depthCompareFunction; }
    public float clearDepth() { return clearDepth; }
    public boolean stencilTestEnabled() { return stencilTestEnabled; }
    public StencilFaceState frontStencil() { return frontStencil; }
    public StencilFaceState backStencil() { return backStencil; }
    public int clearStencil() { return clearStencil; }
    public float clearColorRed() { return clearColorRed; }
    public float clearColorGreen() { return clearColorGreen; }
    public float clearColorBlue() { return clearColorBlue; }
    public float clearColorAlpha() { return clearColorAlpha; }
    public boolean cullEnabled() { return cullEnabled; }
    public int cullFace() { return cullFace; }
    public int frontFace() { return frontFace; }
    public int polygonMode() { return polygonMode; }
    public boolean polygonOffsetEnabled() { return polygonOffsetEnabled; }
    public boolean logicOpEnabled() { return logicOpEnabled; }
    public int logicOpFunction() { return logicOpFunction; }
    public boolean colorMaskRed() { return colorMaskRed; }
    public boolean colorMaskGreen() { return colorMaskGreen; }
    public boolean colorMaskBlue() { return colorMaskBlue; }
    public boolean colorMaskAlpha() { return colorMaskAlpha; }
    public boolean scissorEnabled() { return scissorEnabled; }
    public int scissorX() { return scissorX; }
    public int scissorY() { return scissorY; }
    public int scissorWidth() { return scissorWidth; }
    public int scissorHeight() { return scissorHeight; }
    public int viewportX() { return viewportX; }
    public int viewportY() { return viewportY; }
    public int viewportWidth() { return viewportWidth; }
    public int viewportHeight() { return viewportHeight; }
    public int activeTexture() { return activeTexture; }
    public int textureBinding2D() { return textureBindings[activeTexture - GL13.GL_TEXTURE0]; }
    public int textureBinding2D(int unit) { return textureBindings[unit]; }
    public int arrayBuffer() { return arrayBuffer; }
    public int elementArrayBuffer() { return elementArrayBuffer; }
    public int vertexArray() { return vertexArray; }
    public int drawFramebuffer() { return drawFramebuffer; }
    public int readFramebuffer() { return readFramebuffer; }
    public int renderbuffer() { return renderbuffer; }
    public int currentProgram() { return currentProgram; }
    public int packAlignment() { return packAlignment; }
    public int packRowLength() { return packRowLength; }
    public int packSkipPixels() { return packSkipPixels; }
    public int packSkipRows() { return packSkipRows; }
    public int unpackAlignment() { return unpackAlignment; }
    public int unpackRowLength() { return unpackRowLength; }
    public int unpackSkipPixels() { return unpackSkipPixels; }
    public int unpackSkipRows() { return unpackSkipRows; }
    public int packImageHeight() { return packImageHeight; }
    public int unpackImageHeight() { return unpackImageHeight; }
    public int packSkipImages() { return packSkipImages; }
    public int unpackSkipImages() { return unpackSkipImages; }

    public record StencilFaceState(int compareFunction, int reference, int compareMask, int writeMask,
                                   int failOperation, int depthFailOperation, int passOperation) {
        static StencilFaceState defaults() {
            return new StencilFaceState(GL11.GL_ALWAYS, 0, ~0, ~0,
                    GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        }

        StencilFaceState withFunction(int function, int reference, int mask) {
            return new StencilFaceState(function, reference, mask, writeMask,
                    failOperation, depthFailOperation, passOperation);
        }

        StencilFaceState withWriteMask(int mask) {
            return new StencilFaceState(compareFunction, reference, compareMask, mask,
                    failOperation, depthFailOperation, passOperation);
        }

        StencilFaceState withOperations(int fail, int depthFail, int pass) {
            return new StencilFaceState(compareFunction, reference, compareMask, writeMask,
                    fail, depthFail, pass);
        }
    }
}
