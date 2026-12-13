package example.iris.mixin;

/** Class resource fixture. Its descriptor names an Iris duck interface unavailable to the test loader. */
final class SheetsMixin {
    static final String INTERFACE = "Lnet/irisshaders/iris/vertices/BlendingStateHolder;";
    static {
        if (System.getProperty("java.version") != null) throw new AssertionError("Mixin initialized during discovery");
    }
}
