package net.vulkanmod.integration.opengl;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.Callback;
import org.lwjgl.system.CallbackI;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.libffi.FFICIF;
import org.lwjgl.system.libffi.LibFFI;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL32.*;

/** Real libffi closure, native argument memory and GL sync semantics; no GL context or renderer. */
public final class NativeAbiRegressionTest {
    private static int assertions;
    private static long expectedTimeout, expectedHandle;
    private static int expectedFlags;
    private static void check(boolean value, String message) {
        assertions++; if (!value) throw new AssertionError(message);
    }
    private static final class WaitCallback extends Callback implements CallbackI {
        private final FFICIF cif;
        WaitCallback(FFICIF cif) { super(cif); this.cif=cif; }
        @Override public FFICIF getCallInterface() { return cif; }
        @Override public void callback(long ret, long args) {
            long handle=GlNativeCall.pointerArg(args,0);
            int flags=GlNativeCall.intArg(args,1);
            long timeout=GlNativeCall.longArg(args,2);
            check(handle==expectedHandle,"GLsync pointer argument preserved");
            check(flags==expectedFlags,"flags argument preserved");
            check(timeout==expectedTimeout,"fixed uint64 timeout preserves all bits");
            GlNativeCall.returnInt(ret,GlSyncObjects.glClientWaitSync(handle,flags,timeout));
        }
    }
    private static final class NumericCallback extends Callback implements CallbackI {
        private final FFICIF cif;
        private final boolean returnsDouble;
        private short signed;
        private int unsigned,word,floatBits;
        private long doubleBits;
        NumericCallback(FFICIF cif,boolean returnsDouble){super(cif);this.cif=cif;this.returnsDouble=returnsDouble;}
        @Override public FFICIF getCallInterface(){return cif;}
        @Override public void callback(long ret,long args){
            check(GlNativeCall.shortArg(args,0)==signed,"signed sixteen-bit argument sign preserved");
            check(GlNativeCall.unsignedByteArg(args,1)==unsigned,"unsigned byte preserves 0..255, not boolean");
            check(GlNativeCall.intArg(args,2)==word,"uint32 bit pattern preserved");
            check(Float.floatToRawIntBits(GlNativeCall.floatArg(args,3))==floatBits,"float argument all bits preserved");
            check(Double.doubleToRawLongBits(GlNativeCall.doubleArg(args,4))==doubleBits,"double argument all bits preserved");
            if(returnsDouble)GlNativeCall.returnDouble(ret,Double.longBitsToDouble(doubleBits));
            else GlNativeCall.returnFloat(ret,Float.intBitsToFloat(floatBits));
        }
    }
    private static void testNumericAbi(){
        check(GlNativeKind.SINT16.ffiType().size()==2,"GLshort FFI width is two bytes");
        check(GlNativeKind.UINT8.ffiType().size()==1,"GLubyte FFI width is one byte");
        check(GlNativeKind.FLOAT.ffiType().size()==4,"GLfloat FFI width is four bytes");
        check(GlNativeKind.DOUBLE.ffiType().size()==8,"GLdouble FFI width is eight bytes");
        for(boolean returnsDouble:new boolean[]{false,true}){
            var signature=GlNativeSignature.of(returnsDouble?GlNativeKind.DOUBLE:GlNativeKind.FLOAT,
                    GlNativeKind.SINT16,GlNativeKind.UINT8,GlNativeKind.SINT32,GlNativeKind.FLOAT,GlNativeKind.DOUBLE);
            try(FFICIF cif=signature.createCif();NumericCallback cb=new NumericCallback(cif,returnsDouble);MemoryStack stack=MemoryStack.stackPush()){
                ByteBuffer s=stack.malloc(2),u=stack.malloc(1),word=stack.malloc(4),f=stack.malloc(4),d=stack.malloc(8);
                PointerBuffer arguments=stack.pointers(org.lwjgl.system.MemoryUtil.memAddress(s),org.lwjgl.system.MemoryUtil.memAddress(u),
                        org.lwjgl.system.MemoryUtil.memAddress(word),org.lwjgl.system.MemoryUtil.memAddress(f),org.lwjgl.system.MemoryUtil.memAddress(d));
                ByteBuffer result=stack.malloc(16);
                int[] floats={0x00000000,0x80000000,0x3fa00000,0xc0200000,0x00000001,0x7fc12345};
                long[] doubles={0L,0x8000000000000000L,0x3ff4000000000000L,0xc004000000000000L,1L,0x7ff8123456789abcL};
                int sequence=0;
                for(short value:new short[]{Short.MIN_VALUE,-1,0,1,Short.MAX_VALUE})for(int byteValue:new int[]{0,1,0x7f,0x80,0xff}){
                    int i=sequence++%floats.length;
                    cb.signed=value;cb.unsigned=byteValue;cb.word=(byteValue&1)==0?0x80000000:0xffffffff;
                    cb.floatBits=floats[i];cb.doubleBits=doubles[i];
                    s.putShort(0,value);u.put(0,(byte)byteValue);word.putInt(0,cb.word);f.putInt(0,cb.floatBits);d.putLong(0,cb.doubleBits);
                    for(int at=0;at<16;at++)result.put(at,(byte)0x5a);
                    LibFFI.ffi_call(cif,cb.address(),result,arguments);
                    if(returnsDouble)check(result.getLong(0)==cb.doubleBits,"native double return preserves all 64 bits");
                    else check(result.getInt(0)==cb.floatBits,"native float return preserves all 32 bits");
                    check(result.getLong(8)==0x5a5a5a5a5a5a5a5aL,"floating return does not overrun native result storage");
                }
            }
        }
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) {
        testNumericAbi();
        check(GlNativeKind.UINT64.ffiType().size()==8,"uint64 FFI size is fixed eight bytes");
        check(GlNativeKind.POINTER.ffiType().size()==PointerBuffer.POINTER_SIZE,"GLsync is pointer shaped");
        var signature=GlNativeSignature.of(GlNativeKind.SINT32,GlNativeKind.POINTER,GlNativeKind.SINT32,GlNativeKind.UINT64);
        var copy=signature.argumentKinds(); copy[2]=GlNativeKind.SINT32;
        check(signature.argumentKinds()[2]==GlNativeKind.UINT64,"signature metadata is immutable");
        long handle=GlSyncObjects.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);
        check(handle!=0,"real sync object created after completion boundary");
        try (FFICIF cif=signature.createCif(); WaitCallback callback=new WaitCallback(cif); MemoryStack stack=MemoryStack.stackPush()) {
            check(cif.nargs()==3,"native wait signature has exactly three arguments");
            var handleMemory=stack.pointers(handle);
            var flagMemory=stack.ints(0);
            var timeoutMemory=stack.longs(0);
            PointerBuffer nativeArgs=stack.pointers(org.lwjgl.system.MemoryUtil.memAddress(handleMemory),
                    org.lwjgl.system.MemoryUtil.memAddress(flagMemory),org.lwjgl.system.MemoryUtil.memAddress(timeoutMemory));
            ByteBuffer result=stack.malloc(8);
            expectedHandle=handle;
            for(long timeout:new long[]{0,1,0x123456789abcdefL,Long.MAX_VALUE,Long.MIN_VALUE,-1L}) {
                expectedTimeout=timeout;timeoutMemory.put(0,timeout);
                for(int flags:new int[]{0,GL_SYNC_FLUSH_COMMANDS_BIT}) {
                    expectedFlags=flags;flagMemory.put(0,flags);
                    LibFFI.ffi_call(cif,callback.address(),result,nativeArgs);
                    check(result.getInt(0)==GL_ALREADY_SIGNALED,"real native wait returns actual completed status");
                }
            }
        }
        GlSyncObjects.glDeleteSync(handle);
        check(net.vulkanmod.vulkan.VRenderSystem.getCompatState().errors().getAndClear()==GL_NO_ERROR,"ABI calls have no GL errors");
        System.out.println("PASS real native sync ABI assertions="+assertions);
    }
}
