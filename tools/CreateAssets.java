import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.nio.file.*;

import javax.imageio.ImageIO;

class CreateAssets {
    static void draw(Path output, Path fontFile, int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(8, 10, 11));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(20, 24, 23));
        for (int x = 0; x < w; x += 20) g.drawLine(x, 0, x, h);
        for (int y = 0; y < h; y += 20) g.drawLine(0, y, w, y);
        int bw = w - 32, bh = w == h ? 64 : 66, x = 16, y = (h - bh) / 2, cut = 10;
        Path2D p = new Path2D.Float();
        p.moveTo(x, y);
        p.lineTo(x + bw - cut, y);
        p.lineTo(x + bw, y + cut);
        p.lineTo(x + bw, y + bh);
        p.lineTo(x + cut, y + bh);
        p.lineTo(x, y + bh - cut);
        p.closePath();
        g.setColor(new Color(244, 222, 23));
        g.fill(p);
        g.setFont(
                Font.createFont(Font.TRUETYPE_FONT, fontFile.toFile())
                        .deriveFont(w == h ? 48f : 50f));
        FontMetrics metrics = g.getFontMetrics();
        g.setColor(new Color(8, 10, 11));
        g.drawString(
                "sirsean",
                (w - metrics.stringWidth("sirsean")) / 2,
                (h - metrics.getHeight()) / 2 + metrics.getAscent());
        g.dispose();
        Files.createDirectories(output.getParent());
        ImageIO.write(image, "png", output.toFile());
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        Path font = root.resolve("shared/res/font/share_tech_mono.ttf");
        draw(root.resolve("shared/res/drawable/icon.png"), font, 320, 320);
        draw(root.resolve("shared/res/drawable-xhdpi/banner.png"), font, 320, 180);
    }
}
