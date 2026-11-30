import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;

public class ProcessIcon {
    public static void main(String[] args) throws Exception {
        BufferedImage src = ImageIO.read(new File(args[0]));
        int w = src.getWidth(), h = src.getHeight();
        // Crop slightly inside the outer cream margin so the rounded Liquid Glass frame fills the icon cleanly.
        int padX = (int) Math.round(w * 0.085);
        int padY = (int) Math.round(h * 0.085);
        int cropW = w - 2 * padX;
        int cropH = h - 2 * padY;
        int outSize = 512;
        BufferedImage out = new BufferedImage(outSize, outSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        float arc = outSize * 0.24f;
        g.setClip(new RoundRectangle2D.Float(0, 0, outSize, outSize, arc, arc));
        g.drawImage(src, 0, 0, outSize, outSize, padX, padY, padX + cropW, padY + cropH, null);
        g.dispose();
        File dest = new File(args[1]);
        dest.getParentFile().mkdirs();
        ImageIO.write(out, "png", dest);
        System.out.println("Wrote " + dest.getAbsolutePath() + " (" + outSize + "x" + outSize + ")");
    }
}
