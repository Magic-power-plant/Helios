package net.vulkanmod.render.chunk.build.task;

import net.vulkanmod.render.chunk.RenderSection;
import net.vulkanmod.render.chunk.WorldRenderer;

/** Deliberately finish a build after its section moved, without modifying the live grid. */
public final class RecycledSectionTrial {
    public static void enqueue() {
        RenderSection section = new RenderSection(0, 0, 0, 0);
        BuildTask build = ChunkTask.createBuildTask(section, null, 0, 0, 0, false, null, 0, null, 0);
        CompileResult stale = new CompileResult(build, true, null, 0, null, 0, null);
        WorldRenderer.getInstance().getTaskDispatcher().scheduleSectionUpdate(stale);
        section.setOrigin(16, 0, 0);
        section.setOrigin(0, 0, 0);
        if (stale.current()) throw new AssertionError("A recycled section accepted an old ticket");
    }
}
