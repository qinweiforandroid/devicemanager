import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class IconGenerator {
    private IconGenerator() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: IconGenerator <output-path>");
        }

        File output = new File(args[0]);
        File parent = output.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("Cannot create directory: " + parent);
        }

        int size = 256;
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

        GradientPaint background = new GradientPaint(
            0, 0, new Color(27, 94, 70),
            size, size, new Color(100, 181, 111)
        );
        g.setPaint(background);
        g.fill(new RoundRectangle2D.Double(8, 8, 240, 240, 64, 64));

        g.setColor(new Color(255, 255, 255, 35));
        g.fill(new RoundRectangle2D.Double(20, 18, 216, 84, 52, 52));

        Color robot = new Color(214, 255, 204);
        g.setColor(robot);
        g.fillRoundRect(68, 86, 120, 98, 34, 34);
        g.fillRoundRect(78, 62, 100, 58, 30, 30);

        g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(96, 58, 82, 34);
        g.drawLine(160, 58, 174, 34);

        g.setColor(new Color(44, 78, 58));
        g.fillOval(102, 82, 11, 11);
        g.fillOval(143, 82, 11, 11);

        g.setColor(robot);
        g.fillRoundRect(52, 100, 22, 66, 18, 18);
        g.fillRoundRect(182, 100, 22, 66, 18, 18);
        g.fillRoundRect(92, 180, 18, 38, 16, 16);
        g.fillRoundRect(146, 180, 18, 38, 16, 16);

        g.setColor(new Color(15, 56, 44, 210));
        g.setStroke(new BasicStroke(9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(154, 34, 56, 56, 286, 96, Arc2D.OPEN));
        g.draw(new Arc2D.Double(170, 18, 42, 42, 288, 84, Arc2D.OPEN));

        g.setFont(new Font("SansSerif", Font.BOLD, 30));
        g.drawString("ADB", 88, 155);

        g.dispose();
        ImageIO.write(image, "png", output);
    }
}
