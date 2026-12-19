package net.vulkanmod.render.chunk.buffer;

import it.unimi.dsi.fastutil.ints.Int2ReferenceOpenHashMap;
import net.vulkanmod.Initializer;
import net.vulkanmod.render.chunk.util.Util;
import net.vulkanmod.vulkan.Vulkan;
import net.vulkanmod.vulkan.memory.MemoryManager;
import net.vulkanmod.vulkan.memory.MemoryType;
import net.vulkanmod.vulkan.memory.MemoryTypes;
import net.vulkanmod.vulkan.memory.buffer.Buffer;
import net.vulkanmod.vulkan.memory.buffer.IndexBuffer;
import net.vulkanmod.vulkan.memory.buffer.VertexBuffer;
import org.apache.logging.log4j.Logger;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

public class AreaBuffer {
    private static boolean DEBUG = false;
    private static final Logger LOGGER = Initializer.LOGGER;
    private static final MemoryType MEMORY_TYPE = MemoryTypes.GPU_MEM;

    private final Usage usage;
    private final int elementSize;
    private final Int2ReferenceOpenHashMap<Segment> usedSegments = new Int2ReferenceOpenHashMap<>();

    Segment first;
    Segment last;
    private Buffer buffer;

    int size;
    int used = 0;
    int segments = 0;

    public AreaBuffer(Usage usage, int elementCount, int elementSize) {
        this.usage = usage;
        this.elementSize = elementSize;
        this.size = elementCount * elementSize;
        this.buffer = allocateBuffer(size);

        Segment segment = new Segment(0, this.size);
        this.segments++;
        this.first = segment;
        this.last = segment;
    }

    private Buffer allocateBuffer(int bytes) {
        return switch (usage) {
            case VERTEX -> new VertexBuffer(bytes, MEMORY_TYPE);
            case INDEX -> new IndexBuffer(bytes, MEMORY_TYPE);
            case MAPPED_INDEX -> new IndexBuffer(bytes, MemoryTypes.HOST_MEM,
                    elementSize == Short.BYTES ? IndexBuffer.IndexType.UINT16 : IndexBuffer.IndexType.UINT32);
        };
    }

    static final class MappedIndices extends AreaBuffer implements SectionIndexStream.Storage {
        MappedIndices(int indexSize) {
            super(Usage.MAPPED_INDEX, 16384, indexSize);
        }

        IndexBuffer indices() {
            return (IndexBuffer) super.buffer;
        }

        @Override
        public int indexSize() {
            return super.elementSize;
        }

        @Override
        public int reserve(int indices) {
            return allocateSegment(Math.multiplyExact(indices, indexSize())).offset / indexSize();
        }

        @Override
        public ByteBuffer range(int firstIndex, int indices) {
            long address = indices().getDataPtr() + (long) firstIndex * indexSize();
            return MemoryUtil.memByteBuffer(address, indices * indexSize());
        }

        @Override
        public void retire(int firstIndex) {
            freeSegment(firstIndex);
        }
    }

    public Segment allocateSegment(int size) {
        if (DEBUG && size % elementSize != 0) {
            throw new RuntimeException("Unaligned buffer");
        }

        Segment segment = findSegment(size);
        if (segment.size - size > 0) {
            Segment split = new Segment(segment.offset + size, segment.size - size);
            this.segments++;

            if (segment.next != null) {
                split.bindNext(segment.next);
            } else {
                this.last = split;
            }

            segment.bindNext(split);
            segment.size = size;
        }

        segment.free = false;
        this.usedSegments.put(segment.offset, segment);
        segment.drawParameters = null;
        this.used += size;

        return segment;
    }

    public void freeSegment(int offset) {
        if (offset != -1) {
            MemoryManager.getInstance().addToFreeSegment(this, offset);
        }
    }

    void uploadSection(Segment segment, ByteBuffer[] buckets) {
        if (segment.size > Vulkan.getStagingBuffer().getBufferSize()) {
            // Large modded meshes can span multiple staging batches.
            int offset = 0;
            for (ByteBuffer bucket : buckets) {
                if (bucket == null) continue;
                upload(segment, bucket, offset);
                offset += bucket.remaining();
            }
            return;
        }
        UploadManager.INSTANCE.recordSectionVertices(buffer, segment.offset, segment.size, buckets);
    }

    public void upload(Segment segment, ByteBuffer byteBuffer, int offset) {
        int size = byteBuffer.remaining();
        if (DEBUG && size % elementSize != 0) {
            throw new RuntimeException("Unaligned buffer");
        }

        if (size + offset > segment.size) {
            throw new RuntimeException("Trying to upload past allocated segment size");
        }

        UploadManager.INSTANCE.recordSectionUpload(this.buffer, segment.offset + offset, byteBuffer);
    }

    public Segment upload(ByteBuffer byteBuffer, int oldOffset, DrawBuffers.DrawParameters drawParameters) {
        freeSegment(oldOffset);

        int size = byteBuffer.remaining();
        if (DEBUG && size % elementSize != 0) {
            throw new RuntimeException("Unaligned buffer");
        }

        Segment segment = findSegment(size);
        if (segment.size - size > 0) {
            Segment split = new Segment(segment.offset + size, segment.size - size);
            this.segments++;

            if (segment.next != null) {
                split.bindNext(segment.next);
            } else {
                this.last = split;
            }

            segment.bindNext(split);
            segment.size = size;
        }

        segment.free = false;
        this.usedSegments.put(segment.offset, segment);
        segment.drawParameters = drawParameters;

        UploadManager.INSTANCE.recordSectionUpload(this.buffer, segment.offset, byteBuffer);
        this.used += size;
        return segment;
    }

    public Segment findSegment(int size) {
        Segment segment = null;
        Segment cursor = this.first;
        while (cursor != null) {
            if (cursor.isFree() && cursor.size >= size) {
                if (segment == null || cursor.size < segment.size) {
                    segment = cursor;
                }
            }
            cursor = cursor.next;
        }

        if (segment == null || segment.size < size) {
            return this.reallocate(size);
        }

        return segment;
    }

    public Segment reallocate(int uploadSize) {
        int oldSize = this.size;
        int growth = usage == Usage.MAPPED_INDEX ? size / 2 : size >> 3;
        int minIncrement = (int) Util.align(growth, this.elementSize);
        int increment = Math.max(minIncrement, uploadSize << 1);

        if (increment < uploadSize) {
            throw new RuntimeException(String.format("Size increment %d < %d (Upload size)", increment, uploadSize));
        }

        int newSize = Math.addExact(oldSize, increment);
        Buffer dst = allocateBuffer(newSize);
        if (usage == Usage.MAPPED_INDEX) {
            // The current draw can use the new buffer immediately. Keep old bindings alive until the fence.
            MemoryUtil.memCopy(buffer.getDataPtr(), dst.getDataPtr(), oldSize);
        } else {
            UploadManager.INSTANCE.copySectionBuffer(this.buffer, dst);
        }
        this.size = newSize;
        this.buffer.scheduleFree();
        this.buffer = dst;

        if (this.last.isFree()) {
            this.last.size += increment;
        } else {
            int offset = this.last.offset + this.last.size;
            Segment segment = new Segment(offset, newSize - offset);
            this.segments++;
            this.last.bindNext(segment);
            this.last = segment;
        }

        if (DEBUG) {
            checkSegments();
        }

        return this.last;
    }

    public void setSegmentFree(int offset) {
        Segment segment = usedSegments.remove(offset * elementSize);
        if (segment == null) {
            return;
        }

        this.used -= segment.size;
        segment.free = true;
        segment.drawParameters = null;

        Segment next = segment.next;
        if (next != null && next.isFree()) {
            mergeSegments(segment, next);
        }

        Segment prev = segment.prev;
        if (prev != null && prev.isFree()) {
            mergeSegments(prev, segment);
        }
    }

    private void mergeSegments(Segment segment, Segment next) {
        segment.size += next.size;

        if (next.next != null) {
            next.next.prev = segment;
        } else {
            this.last = segment;
        }

        segment.next = next.next;
        this.segments--;
    }

    public long getId() {
        return this.buffer.getId();
    }

    public void freeBuffer() {
        this.buffer.scheduleFree();
    }

    public int fragmentation() {
        return (size - used) - (last.isFree() ? last.size : 0);
    }

    public void checkSegments() {
        Segment segment = first;
        Segment prev = null;
        int i = 0;
        int usedSegments = 0;

        if (segment.offset != 0) {
            LOGGER.error(String.format("expected first offset 0 but got %d", segment.offset));
        }

        while (segment != null) {
            if (i >= this.segments) {
                LOGGER.error("Count is greater than segments");
                break;
            }

            if (segment.prev != prev) {
                LOGGER.error(String.format("expected previous segment not matching (segment %d)", i));
            }

            if (!segment.isFree()) {
                usedSegments++;
            }

            if (segment.offset % elementSize != 0) {
                LOGGER.error(String.format("offset %d misaligned (segment %d)", segment.offset, i));
            }

            Segment next = segment.next;
            if (next != null) {
                int offset = segment.offset + segment.size;
                if (offset != next.offset) {
                    LOGGER.error(String.format("expected offset %d but got %d (segment %d)", offset, next.offset, i));
                }

                if (next.prev != segment) {
                    LOGGER.error(String.format("segment pointer not correct (segment %d)", i));
                }
            } else {
                if (segment != this.last) {
                    LOGGER.error(String.format("segment has no next pointer and it's not last (segment %d)", i));
                } else {
                    int segmentEnd = segment.offset + segment.size;
                    if (segmentEnd != this.size) {
                        LOGGER.error(String.format("last segment end (%d) does not match buffer size (%d)", segmentEnd, this.size));
                    }

                    if (segment.offset != this.used) {
                        LOGGER.error(String.format("last segment offset (%d) does not match buffer used size (%d)", segmentEnd, this.size));
                    }
                }
            }

            prev = segment;
            segment = next;
            i++;
        }

        if (i != this.segments) {
            LOGGER.error("Count do not match segments");
        }

        if (usedSegments != this.usedSegments.size()) {
            LOGGER.error("Counted used segment do not match used segments map size");
        }
    }

    public int getSize() {
        return size;
    }

    public int getUsed() {
        return used;
    }

    public static class Segment {
        int offset;
        int size;
        boolean free = true;
        DrawBuffers.DrawParameters drawParameters;

        Segment next;
        Segment prev;

        private Segment(int offset, int size) {
            this.offset = offset;
            this.size = size;
        }

        public int getOffset() {
            return offset;
        }

        public int getSize() {
            return size;
        }

        public boolean isFree() {
            return free;
        }

        public void bindNext(Segment segment) {
            this.next = segment;
            segment.prev = this;
        }
    }

    public enum Usage {
        VERTEX, INDEX, MAPPED_INDEX
    }
}
