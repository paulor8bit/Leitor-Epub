import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Launcher icon: a chat bubble holding an open book on a violet gradient. */
public class MakeIcon {
    public static void main(String[] a) throws Exception {
        int s = 192;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setPaint(new GradientPaint(0, 0, new Color(139, 108, 255), s, s, new Color(79, 140, 255)));
        g.fill(new Ellipse2D.Float(0, 0, s, s));
        // bubble
        Area bubble = new Area(new RoundRectangle2D.Float(36, 44, 120, 92, 36, 36));
        Path2D tail = new Path2D.Float();
        tail.moveTo(56, 126); tail.lineTo(46, 154); tail.lineTo(84, 132); tail.closePath();
        bubble.add(new Area(tail));
        g.setColor(new Color(0, 0, 0, 40));
        g.translate(0, 4); g.fill(bubble); g.translate(0, -4);
        g.setColor(Color.WHITE);
        g.fill(bubble);
        // open book
        g.setColor(new Color(108, 77, 245));
        g.setStroke(new BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D b = new Path2D.Float();
        b.moveTo(96, 72); b.curveTo(86, 64, 72, 62, 60, 64); b.lineTo(60, 112);
        b.curveTo(72, 110, 86, 112, 96, 118); b.curveTo(106, 112, 120, 110, 132, 112);
        b.lineTo(132, 64); b.curveTo(120, 62, 106, 64, 96, 72); b.lineTo(96, 118);
        g.draw(b);
        g.dispose();
        File out = new File(a[0]);
        out.getParentFile().mkdirs();
        ImageIO.write(img, "png", out);
    }
}
