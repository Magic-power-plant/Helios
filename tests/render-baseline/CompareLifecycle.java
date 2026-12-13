import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Compare the fixed 2x GUI in physical pixels. Save absolute RGB differences for inspection. */
class CompareLifecycle {
    private final BufferedImage reference;
    private final BufferedImage actual;
    private final BufferedImage difference;
    private final String name;

    CompareLifecycle(Path root, String name) throws Exception {
        this.name = name;
        reference = ImageIO.read(root.resolve("opengl/" + name + ".png").toFile());
        actual = ImageIO.read(root.resolve("vulkan/" + name + ".png").toFile());
        int width = name.equals("resized") ? 1040 : 960;
        int height = name.equals("resized") ? 600 : 540;
        if (reference.getWidth() != width || actual.getWidth() != width ||
                reference.getHeight() != height || actual.getHeight() != height) throw new AssertionError(name);
        difference = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int a = reference.getRGB(x, y);
                int b = actual.getRGB(x, y);
                int delta = 0;
                for (int shift = 0; shift <= 16; shift += 8) {
                    delta |= Math.abs(((a >> shift) & 255) - ((b >> shift) & 255)) << shift;
                }
                difference.setRGB(x, y, delta);
            }
        }
        ImageIO.write(difference, "png", root.resolve("diff/" + name + ".png").toFile());
    }

    void region(String label, int left, int top, int width, int height, int tolerance, int allowed, int minBright) {
        int outside = 0;
        int bright = 0;
        for (int y = top; y < top + height; y++) {
            for (int x = left; x < left + width; x++) {
                int d = difference.getRGB(x, y);
                if (((d >> 16) & 255) > tolerance || ((d >> 8) & 255) > tolerance || (d & 255) > tolerance) outside++;
                if ((actual.getRGB(x, y) & 255) > 60) bright++;
            }
        }
        System.out.printf("%s %s outside=%d bright=%d%n", name, label, outside, bright);
        if (outside > allowed || bright < minBright) throw new AssertionError(name + " " + label);
    }

    void world() {
        int matched = 0;
        for (int y = 180; y < 365; y++) {
            for (int x = 390; x < 570; x++) {
                if (reference.getRGB(x, y) == 0xffff00ff && actual.getRGB(x, y) == 0xffff00ff) matched++;
            }
        }
        System.out.printf("%s overlay=%d%n", name, matched);
        if (matched < 1800) throw new AssertionError(name + " overlay");
        region("sky", 50, 25, 100, 80, 1, 0, 8000);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Files.createDirectories(root.resolve("diff"));
        for (String name : new String[]{"ldlib", "rotated", "resized", "restored"}) {
            var scene = new CompareLifecycle(root, name);
            scene.region("background", 0, 30, 350, 510, 0, 0, 0);
            scene.region("model", 350, 30, 260, 330, 4, 250, 8000);
            scene.region("stone", 430, 245, 80, 65, 4, 40, 2000);
        }
        for (String name : new String[]{"offscreen", "reopened"}) {
            var scene = new CompareLifecycle(root, name);
            scene.region("preview", 160, 50, 640, 440, 4, 100, 45000);
            scene.region("transparent", 170, 230, 125, 200, 0, 0, 0);
            scene.region("text", 0, 0, 140, 46, 3, 0, 200);
            scene.region("item", 0, 46, 70, 60, 3, 0, 200);
            scene.region("player", 820, 20, 125, 200, 8, 1600, 1500);
        }
        for (String name : new String[]{"returned", "final"}) new CompareLifecycle(root, name).world();
    }
}
