package net.vulkanmod.integration.render;

public final class RenderTargetAllocationScopeTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    @org.junit.jupiter.api.Test
    public void junitTest() throws Exception {
        main(new String[0]);
    }

    public static void main(String[] args) throws Exception {
        int[] notifications = {0};
        RenderTargetAllocationScope.enter();
        RenderTargetAllocationScope.enter();
        check(RenderTargetAllocationScope.isAllocating(), "nested allocation active");
        RenderTargetAllocationScope.requestResize(() -> notifications[0] = 1);
        RenderTargetAllocationScope.requestResize(() -> notifications[0] = 2);
        check(notifications[0] == 0, "allocation must not notify");
        check(!RenderTargetAllocationScope.drainPendingResize(), "nested drain must defer");
        RenderTargetAllocationScope.exit();
        check(RenderTargetAllocationScope.isAllocating(), "inner exit retains depth");
        RenderTargetAllocationScope.exit();
        check(notifications[0] == 0, "outer exit must not notify before caller putstatic");
        check(RenderTargetAllocationScope.hasPendingResize(), "pending survives until safe frame");
        check(RenderTargetAllocationScope.drainPendingResize(), "safe frame drains");
        check(notifications[0] == 2, "latest notification wins");
        check(!RenderTargetAllocationScope.hasPendingResize(), "pending consumed once");
        check(!RenderTargetAllocationScope.drainPendingResize(), "no duplicate notification");
        boolean[] entered = {false};
        RenderTargetAllocationScope.requestResize(() -> {
            check(!entered[0], "notification never recursively executes");
            entered[0] = true;
            RenderTargetAllocationScope.requestResize(() -> {
                check(!entered[0], "nested request waits for later boundary");
                notifications[0]++;
            });
            check(!RenderTargetAllocationScope.drainPendingResize(), "callback cannot drain itself");
            entered[0] = false;
        });
        check(RenderTargetAllocationScope.hasPendingResize(), "nested request not lost");
        check(RenderTargetAllocationScope.drainPendingResize(), "nested request later replayed");
        check(notifications[0] == 3, "nested request replayed exactly once");
        int[] attempts = {0};
        try {
            RenderTargetAllocationScope.requestResize(() -> {
                if (++attempts[0] == 1) throw new IllegalStateException("expected fixture failure");
            });
            throw new AssertionError("callback failure swallowed");
        } catch (IllegalStateException expected) { assertions++; }
        check(RenderTargetAllocationScope.hasPendingResize(), "failed callback remains pending");
        check(RenderTargetAllocationScope.drainPendingResize(), "failed callback can retry at boundary");
        check(attempts[0] == 2, "failure retried once");
        RenderTargetAllocationScope.enter();
        try { throw new IllegalArgumentException("allocation failed"); }
        catch (IllegalArgumentException expected) { assertions++; }
        finally { RenderTargetAllocationScope.exit(); }
        check(!RenderTargetAllocationScope.isAllocating(), "exception finally restores depth");
        try { RenderTargetAllocationScope.exit(); throw new AssertionError("unbalanced exit accepted"); }
        catch (IllegalStateException expected) { assertions++; }
        RenderTargetAllocationScope.enter();
        Thread isolated = new Thread(() -> check(!RenderTargetAllocationScope.isAllocating(), "scope thread confinement"));
        isolated.start(); isolated.join();
        RenderTargetAllocationScope.exit();
        check(!RenderTargetAllocationScope.hasPendingResize(), "test leaves no pending callback");
        System.out.println("PASS " + assertions + " render-target allocation/deferred-resize assertions; no GPU or game");
    }
}
