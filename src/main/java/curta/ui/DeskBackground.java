package curta.ui;

import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

/** Surfaces the machine can stand on, generated procedurally (no image files). */
public final class DeskBackground {

    public enum Surface {
        STUDIO("Studio grey", true),
        WALNUT("Walnut desk", false),
        FELT("Green desk mat", false);

        private final String label;
        private final boolean light;

        Surface(String label, boolean light) {
            this.label = label;
            this.light = light;
        }

        public String label() {
            return label;
        }

        /** True when captions on top of it should be dark. */
        public boolean isLight() {
            return light;
        }
    }

    private static final int W = 1600;
    private static final int H = 1000;
    private static final Map<Surface, Background> CACHE = new EnumMap<>(Surface.class);

    private DeskBackground() {
    }

    public static Background of(Surface surface) {
        return CACHE.computeIfAbsent(surface, s -> new Background(new BackgroundImage(render(s),
                BackgroundRepeat.NO_REPEAT, BackgroundRepeat.NO_REPEAT, BackgroundPosition.CENTER,
                new BackgroundSize(1, 1, true, true, false, true))));
    }

    private static Image render(Surface surface) {
        WritableImage img = new WritableImage(W, H);
        PixelWriter pw = img.getPixelWriter();
        Noise noise = new Noise(surface.ordinal() * 7919L + 1954);
        Random grain = new Random(surface.ordinal() + 31);
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double[] rgb = switch (surface) {
                    case STUDIO -> studio(x, y, noise, grain);
                    case WALNUT -> walnut(x, y, noise, grain);
                    case FELT -> felt(x, y, noise, grain);
                };
                // soft light from above, darker towards the edges
                double dx = (x - W * 0.42) / W;
                double dy = (y - H * 0.40) / H;
                double light = 1.12 - 0.85 * (dx * dx + dy * dy * 1.3);
                light = Math.max(0.55, Math.min(1.15, light));
                pw.setArgb(x, y, argb(rgb[0] * light, rgb[1] * light, rgb[2] * light));
            }
        }
        return img;
    }

    private static double[] studio(int x, int y, Noise n, Random r) {
        double v = 0.50 + 0.03 * n.fbm(x * 0.004, y * 0.004, 3) + (r.nextDouble() - 0.5) * 0.018;
        return new double[]{v * 1.04, v * 1.0, v * 0.95};
    }

    private static double[] walnut(int x, int y, Noise n, Random r) {
        int plank = y / 250;
        double py = y + plank * 913.0;
        double warp = n.fbm(x * 0.0018, py * 0.006, 4) * 5.0;
        double rings = Math.sin((py * 0.045 + warp) * Math.PI);
        double ring = Math.pow(0.5 + 0.5 * rings, 3);
        double fibre = n.fbm(x * 0.002, py * 0.35, 2) * 0.10 + (r.nextDouble() - 0.5) * 0.035;
        double t = 0.55 + 0.25 * ring + fibre + 0.10 * n.fbm(x * 0.0008 + plank * 3.1, plank, 2);
        double seam = Math.abs((y % 250) - 0.5) < 1.5 ? 0.55 : 1.0;
        double[] dark = {0.18, 0.105, 0.06};
        double[] lite = {0.47, 0.30, 0.18};
        return new double[]{
            (dark[0] + (lite[0] - dark[0]) * t) * seam,
            (dark[1] + (lite[1] - dark[1]) * t) * seam,
            (dark[2] + (lite[2] - dark[2]) * t) * seam};
    }

    private static double[] felt(int x, int y, Noise n, Random r) {
        double v = 1 + 0.06 * n.fbm(x * 0.02, y * 0.02, 3) + (r.nextDouble() - 0.5) * 0.10;
        return new double[]{0.12 * v, 0.26 * v, 0.17 * v};
    }

    private static int argb(double r, double g, double b) {
        int ri = (int) Math.round(Math.max(0, Math.min(1, r)) * 255);
        int gi = (int) Math.round(Math.max(0, Math.min(1, g)) * 255);
        int bi = (int) Math.round(Math.max(0, Math.min(1, b)) * 255);
        return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
    }

    /** Small value-noise generator with fractal sums, returns roughly [-1, 1]. */
    private static final class Noise {
        private final int[] perm = new int[512];

        Noise(long seed) {
            Random r = new Random(seed);
            int[] p = new int[256];
            for (int i = 0; i < 256; i++) {
                p[i] = i;
            }
            for (int i = 255; i > 0; i--) {
                int j = r.nextInt(i + 1);
                int t = p[i];
                p[i] = p[j];
                p[j] = t;
            }
            for (int i = 0; i < 512; i++) {
                perm[i] = p[i & 255];
            }
        }

        private double lattice(int x, int y) {
            return perm[(perm[x & 255] + y) & 511] / 127.5 - 1;
        }

        double value(double x, double y) {
            int xi = (int) Math.floor(x);
            int yi = (int) Math.floor(y);
            double fx = x - xi;
            double fy = y - yi;
            double u = fx * fx * (3 - 2 * fx);
            double v = fy * fy * (3 - 2 * fy);
            double a = lattice(xi, yi);
            double b = lattice(xi + 1, yi);
            double c = lattice(xi, yi + 1);
            double d = lattice(xi + 1, yi + 1);
            return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
        }

        double fbm(double x, double y, int octaves) {
            double sum = 0;
            double amp = 0.5;
            double norm = 0;
            for (int i = 0; i < octaves; i++) {
                sum += amp * value(x, y);
                norm += amp;
                x *= 2.03;
                y *= 2.03;
                amp *= 0.5;
            }
            return sum / norm;
        }
    }
}
