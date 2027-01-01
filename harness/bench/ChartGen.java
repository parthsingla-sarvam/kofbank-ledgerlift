import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * Generates benchmark charts from {@code reports/bench/raw.csv}.
 *
 * <p>Always writes dependency-free SVG charts; PNG copies are also attempted
 * through Java AWT/ImageIO in headless mode and are skipped with a warning if
 * a headless font environment is unavailable.</p>
 */
public final class ChartGen {

    private static final int WIDTH = 920;
    private static final int HEIGHT = 520;
    private static final int LEFT = 80;
    private static final int RIGHT = 40;
    private static final int TOP = 70;
    private static final int BOTTOM = 90;

    private ChartGen() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: ChartGen <raw.csv> <charts-dir>");
            System.exit(2);
        }
        Path csv = Path.of(args[0]);
        Path dir = Path.of(args[1]);
        Files.createDirectories(dir);
        List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            throw new IOException("raw.csv is empty");
        }
        String[] header = lines.get(0).split(",", -1);
        int colImpl = -1;
        int colTp = -1;
        int colP50 = -1;
        int colP95 = -1;
        int colP99 = -1;
        for (int i = 0; i < header.length; i++) {
            switch (header[i].trim()) {
                case "implementation" -> colImpl = i;
                case "throughput_pps" -> colTp = i;
                case "p50_ms" -> colP50 = i;
                case "p95_ms" -> colP95 = i;
                case "p99_ms" -> colP99 = i;
                default -> { }
            }
        }
        if (colImpl < 0 || colTp < 0 || colP50 < 0 || colP95 < 0 || colP99 < 0) {
            throw new IOException("raw.csv is missing required metric columns");
        }

        double cobolTp = 0;
        double javaTp = 0;
        double cobolP50 = 0;
        double cobolP95 = 0;
        double cobolP99 = 0;
        double javaP50 = 0;
        double javaP95 = 0;
        double javaP99 = 0;
        for (int r = 1; r < lines.size(); r++) {
            String line = lines.get(r);
            if (line.isBlank()) {
                continue;
            }
            String[] fields = line.split(",", -1);
            String impl = fields[colImpl].trim();
            if ("cobol".equals(impl)) {
                cobolTp = parse(fields[colTp]);
                cobolP50 = parse(fields[colP50]);
                cobolP95 = parse(fields[colP95]);
                cobolP99 = parse(fields[colP99]);
            } else if ("java".equals(impl)) {
                javaTp = parse(fields[colTp]);
                javaP50 = parse(fields[colP50]);
                javaP95 = parse(fields[colP95]);
                javaP99 = parse(fields[colP99]);
            }
        }

        Chart throughput = new Chart(
                "Throughput (postings/s, log scale)",
                new String[] {"GnuCOBOL", "Java 17 core"},
                new double[] {cobolTp, javaTp},
                new boolean[] {false, true},
                true);
        Chart latency = new Chart(
                "Journal batch latency (ms, log scale)",
                new String[] {"COBOL p50", "COBOL p95", "COBOL p99", "Java p50", "Java p95", "Java p99"},
                new double[] {cobolP50, cobolP95, cobolP99, javaP50, javaP95, javaP99},
                new boolean[] {false, false, false, true, true, true},
                true);

        writeSvg(dir.resolve("throughput.svg"), throughput);
        writeSvg(dir.resolve("latency.svg"), latency);
        try {
            writePng(dir.resolve("throughput.png"), throughput);
            writePng(dir.resolve("latency.png"), latency);
        } catch (Throwable t) {
            System.err.println("[bench] PNG charts skipped ("
                    + t.getClass().getSimpleName() + ": " + t.getMessage()
                    + "); SVG charts written");
        }
    }

    private static double parse(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (RuntimeException e) {
            return 0.0;
        }
    }

    private static String formatValue(double value) {
        if (Math.abs(value) >= 1000.0) {
            return String.format(Locale.ROOT, "%.0f", value);
        }
        if (Math.abs(value) >= 1.0) {
            return String.format(Locale.ROOT, "%.2f", value);
        }
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static double[] barHeights(Chart chart) {
        double plotH = HEIGHT - TOP - BOTTOM;
        double maxVal = 0.0;
        double minPos = Double.MAX_VALUE;
        for (double v : chart.values) {
            if (v > maxVal) {
                maxVal = v;
            }
            if (v > 0.0 && v < minPos) {
                minPos = v;
            }
        }
        if (maxVal <= 0.0) {
            maxVal = 1.0;
        }
        if (minPos == Double.MAX_VALUE) {
            minPos = 1.0;
        }
        double base;
        double top;
        if (chart.logScale) {
            double minExp = Math.floor(Math.log10(minPos));
            double baseExp = minExp - 1.0;
            double topExp = Math.ceil(Math.log10(maxVal));
            if (topExp <= baseExp) {
                topExp = baseExp + 1.0;
            }
            base = baseExp;
            top = topExp;
        } else {
            base = 0.0;
            top = maxVal;
        }
        double[] heights = new double[chart.values.length];
        for (int i = 0; i < chart.values.length; i++) {
            double v = Math.max(chart.values[i], 0.0);
            double fraction;
            if (chart.logScale) {
                fraction = v > 0.0 ? (Math.log10(v) - base) / (top - base) : 0.0;
            } else {
                fraction = v / top;
            }
            if (fraction < 0.0) {
                fraction = 0.0;
            }
            if (fraction > 1.0) {
                fraction = 1.0;
            }
            heights[i] = Math.max(v > 0.0 ? 3.0 : 0.0, fraction * plotH);
        }
        return heights;
    }

    private static String esc(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static void writeSvg(Path out, Chart chart) throws IOException {
        double plotW = WIDTH - LEFT - RIGHT;
        double plotH = HEIGHT - TOP - BOTTOM;
        int n = chart.values.length;
        double slot = plotW / n;
        double barW = Math.min(90.0, slot * 0.55);
        double[] heights = barHeights(chart);
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(WIDTH)
                .append("\" height=\"").append(HEIGHT).append("\" viewBox=\"0 0 ")
                .append(WIDTH).append(" ").append(HEIGHT).append("\">\n");
        sb.append("<rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>\n");
        sb.append("<text x=\"").append(WIDTH / 2)
                .append("\" y=\"36\" text-anchor=\"middle\" font-family=\"SansSerif,Arial\"")
                .append(" font-size=\"20\" font-weight=\"bold\" fill=\"#111111\">")
                .append(esc(chart.title)).append("</text>\n");
        sb.append("<line x1=\"").append(LEFT).append("\" y1=\"")
                .append((int) (TOP + plotH)).append("\" x2=\"").append((int) (LEFT + plotW))
                .append("\" y2=\"").append((int) (TOP + plotH))
                .append("\" stroke=\"#333333\" stroke-width=\"1\"/>\n");
        sb.append("<line x1=\"").append(LEFT).append("\" y1=\"").append(TOP)
                .append("\" x2=\"").append(LEFT).append("\" y2=\"")
                .append((int) (TOP + plotH))
                .append("\" stroke=\"#333333\" stroke-width=\"1\"/>\n");
        for (int i = 0; i < n; i++) {
            double cx = LEFT + slot * (i + 0.5);
            double bh = heights[i];
            double x = cx - barW / 2.0;
            double y = TOP + plotH - bh;
            String color = chart.javaBar[i] ? "#d9822b" : "#1f4e79";
            sb.append("<rect x=\"").append(String.format(Locale.ROOT, "%.2f", x))
                    .append("\" y=\"").append(String.format(Locale.ROOT, "%.2f", y))
                    .append("\" width=\"").append(String.format(Locale.ROOT, "%.2f", barW))
                    .append("\" height=\"").append(String.format(Locale.ROOT, "%.2f", bh))
                    .append("\" fill=\"").append(color).append("\"/>\n");
            sb.append("<text x=\"").append(String.format(Locale.ROOT, "%.2f", cx))
                    .append("\" y=\"").append(String.format(Locale.ROOT, "%.2f", y - 8.0))
                    .append("\" text-anchor=\"middle\" font-family=\"SansSerif,Arial\"")
                    .append(" font-size=\"12\" fill=\"#111111\">")
                    .append(esc(formatValue(chart.values[i]))).append("</text>\n");
            sb.append("<text x=\"").append(String.format(Locale.ROOT, "%.2f", cx))
                    .append("\" y=\"").append((int) (TOP + plotH + 24))
                    .append("\" text-anchor=\"middle\" font-family=\"SansSerif,Arial\"")
                    .append(" font-size=\"13\" fill=\"#111111\">")
                    .append(esc(chart.labels[i])).append("</text>\n");
        }
        sb.append("</svg>\n");
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }

    private static void writePng(Path out, Chart chart) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, WIDTH, HEIGHT);
            double plotW = WIDTH - LEFT - RIGHT;
            double plotH = HEIGHT - TOP - BOTTOM;
            int n = chart.values.length;
            double slot = plotW / n;
            double barW = Math.min(90.0, slot * 0.55);
            double[] heights = barHeights(chart);
            g.setColor(new Color(0x22, 0x22, 0x22));
            g.setStroke(new BasicStroke(1f));
            g.drawLine(LEFT, (int) (TOP + plotH), (int) (LEFT + plotW), (int) (TOP + plotH));
            g.drawLine(LEFT, TOP, LEFT, (int) (TOP + plotH));
            for (int i = 0; i < n; i++) {
                double cx = LEFT + slot * (i + 0.5);
                double bh = heights[i];
                int x = (int) Math.round(cx - barW / 2.0);
                int y = (int) Math.round(TOP + plotH - bh);
                int w = (int) Math.round(barW);
                int h = (int) Math.round(bh);
                g.setColor(chart.javaBar[i] ? new Color(0xd9, 0x82, 0x2b) : new Color(0x1f, 0x4e, 0x79));
                g.fillRect(x, y, w, Math.max(1, h));
                g.setColor(new Color(0x11, 0x11, 0x11));
                g.setFont(new Font("SansSerif", Font.PLAIN, 12));
                String value = formatValue(chart.values[i]);
                int vw = g.getFontMetrics().stringWidth(value);
                g.drawString(value, (int) Math.round(cx) - vw / 2, y - 6);
                g.setFont(new Font("SansSerif", Font.PLAIN, 13));
                String label = chart.labels[i];
                int lw = g.getFontMetrics().stringWidth(label);
                g.drawString(label, (int) Math.round(cx) - lw / 2, (int) (TOP + plotH + 24));
            }
            g.setFont(new Font("SansSerif", Font.BOLD, 20));
            g.setColor(new Color(0x11, 0x11, 0x11));
            int tw = g.getFontMetrics().stringWidth(chart.title);
            g.drawString(chart.title, (WIDTH - tw) / 2, 36);
        } finally {
            g.dispose();
        }
        if (!ImageIO.write(image, "png", out.toFile())) {
            throw new IOException("no PNG image writer available");
        }
    }

    private static final class Chart {
        private final String title;
        private final String[] labels;
        private final double[] values;
        private final boolean[] javaBar;
        private final boolean logScale;

        private Chart(
                String title,
                String[] labels,
                double[] values,
                boolean[] javaBar,
                boolean logScale) {
            this.title = title;
            this.labels = labels;
            this.values = values;
            this.javaBar = javaBar;
            this.logScale = logScale;
        }
    }
}
