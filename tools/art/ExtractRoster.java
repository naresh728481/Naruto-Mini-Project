import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Extract five aligned poses per character. Arguments: first sheet, second sheet, output directory. */
public class ExtractRoster {
    static final int CELL = 176;
    static final String[] NAMES = {"hinata","mikasa","alya","sakura","ino","naruto","levi","eren",
        "sasuke","shikamaru","ayanokoji","gojo","sukuna","yuji","edward"};

    static BufferedImage cut(BufferedImage source, int x, int y, int w, int h) {
        int[] pixels = source.getRGB(x,y,w,h,null,0,w);
        int[] queue = new int[w*h];
        boolean[] outside = new boolean[w*h];
        int head=0, tail=0;
        for (int i=0;i<pixels.length;i++) {
            if (i<w || i>=w*(h-1) || i%w==0 || i%w==w-1) {
                outside[i]=true;
                queue[tail++]=i;
            }
        }
        while (head<tail) {
            int p=queue[head++];
            pixels[p]=0;
            for(int d : new int[]{-1,1,-w,w}) {
                int n=p+d;
                if(n<0 || n>=pixels.length || outside[n]) continue;
                int rgb=pixels[n], r=rgb>>16&255, g=rgb>>8&255, b=rgb&255;
                if(Math.min(r,Math.min(g,b))>=220 && Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<=27) {
                    outside[n]=true;
                    queue[tail++]=n;
                }
            }
        }
        int left=w,right=0,top=h,bottom=0;
        for(int i=0;i<pixels.length;i++) if(pixels[i]!=0) {
            left=Math.min(left,i%w); right=Math.max(right,i%w);
            top=Math.min(top,i/w); bottom=Math.max(bottom,i/w);
        }
        if(right-left<40 || bottom-top<65) throw new IllegalStateException("Incomplete sprite");
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,w,h,pixels,0,w);
        return image.getSubimage(left,top,right-left+1,bottom-top+1);
    }

    public static void main(String[] args) throws Exception {
        BufferedImage[] sheets={ImageIO.read(new File(args[0])),ImageIO.read(new File(args[1]))};
        File out=new File(args[2]);
        out.mkdirs();
        for(int i=1;i<NAMES.length;i++) {
            boolean first=i<7;
            int row=first?i:i-7;
            int[] columns=first?new int[]{257,400,577,753,928,1097}:new int[]{309,465,625,786,947,1117};
            int[] tops=first?new int[]{120,319,518,717,917,1117,1317}:new int[]{104,282,459,637,815,992,1171,1348};
            int[] ends=first?new int[]{300,500,699,899,1098,1298,1497}:new int[]{264,442,620,797,975,1152,1331,1509};
            BufferedImage[] poses=new BufferedImage[5];
            for(int c=0;c<5;c++) poses[c]=cut(sheets[first?0:1],columns[c],tops[row],
                columns[c+1]-columns[c],ends[row]-tops[row]);
            double scale=Math.min(158.0/poses[0].getHeight(),Math.min(
                164.0/Arrays.stream(poses).mapToInt(BufferedImage::getWidth).max().getAsInt(),
                164.0/Arrays.stream(poses).mapToInt(BufferedImage::getHeight).max().getAsInt()));
            BufferedImage atlas=new BufferedImage(5*CELL,CELL,BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=atlas.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            for(int c=0;c<5;c++) {
                int width=(int)Math.round(poses[c].getWidth()*scale),height=(int)Math.round(poses[c].getHeight()*scale);
                g.drawImage(poses[c],c*CELL+(CELL-width)/2,CELL-5-height,width,height,null);
            }
            g.dispose();
            ImageIO.write(atlas,"png",new File(out,NAMES[i]+".png"));
        }
    }
}
