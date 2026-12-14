package net.vulkanmod.gametest;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("vulkanmod_gametest")
@PrefixGameTestTemplate(false)
public final class GameTestHarnessSanityTest {
    private GameTestHarnessSanityTest() {
    }

    @GameTest(templateNamespace = "forge", template = "empty", timeoutTicks = 40)
    public static void runsOnServerThreadAcrossTicks(GameTestHelper helper) {
        helper.assertTrue(helper.getLevel().getServer().isSameThread(), "GameTest must run on the server thread");
        int[] delayedRuns = {0};

        helper.runAfterDelay(1, () -> delayedRuns[0]++);
        helper.succeedWhen(() -> {
            if (delayedRuns[0] != 1) {
                helper.fail("delayed GameTest action did not run exactly once");
            }
        });
    }
}
