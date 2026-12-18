package net.vulkanmod.vulkan.shader;

import java.nio.IntBuffer;

/** Last graphics set 0 bound in one command buffer recording. */
public final class DescriptorBindCache {
    private Object owner;
    private long layout;
    private long set;
    private long writeVersion;
    private long drawVersion;
    private int[] offsets = new int[0];
    private int count;

    public void reset() {
        owner = null;
    }

    public boolean matches(Object owner, long layout, long set, long writeVersion, long drawVersion,
                           IntBuffer offsets) {
        if (this.owner != owner || this.layout != layout || this.set != set
                || this.writeVersion != writeVersion || this.drawVersion != drawVersion
                || count != offsets.remaining()) return false;
        for (int i = 0; i < count; i++) {
            if (this.offsets[i] != offsets.get(offsets.position() + i)) return false;
        }
        return true;
    }

    public void record(Object owner, long layout, long set, long writeVersion, long drawVersion,
                       IntBuffer offsets) {
        this.owner = owner;
        this.layout = layout;
        this.set = set;
        this.writeVersion = writeVersion;
        this.drawVersion = drawVersion;
        count = offsets.remaining();
        if (this.offsets.length < count) this.offsets = new int[count];
        offsets.get(offsets.position(), this.offsets, 0, count);
    }
}
