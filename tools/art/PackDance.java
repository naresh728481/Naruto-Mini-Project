import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayDeque;
import java.util.Arrays;

/** Run with Java 17: PackDance.java sheet.png outputDirectory name1,name2,name3,name4,name5 */
class PackDance {
    public static void main(String[] args) throws Exception {
        BufferedImage sheet=ImageIO.read(new File(args[0]));
        File dir=new File(args[1]); dir.mkdirs();
        String[] names=args[2].split(",");
        int width=sheet.getWidth(), height=sheet.getHeight();
        int[] cuts=new int[names.length+1]; cuts[names.length]=height;
        for(int row=1;row<names.length;row++){
            int nominal=row*height/names.length, best=Integer.MAX_VALUE;
            for(int y=nominal-height/25;y<=nominal+height/25;y++){
                int count=0;
                for(int x=0;x<width;x++) if((sheet.getRGB(x,y)>>>24)>80) count++;
                int score=count*100+Math.abs(y-nominal);
                if(score<best){best=score;cuts[row]=y;}
            }
        }
        for(int row=0;row<names.length;row++){
            BufferedImage[] frames=new BufferedImage[6];
            int largest=1;
            for(int col=0;col<6;col++){
                int x0=col*width/6, w=(col+1)*width/6-x0, h=cuts[row+1]-cuts[row];
                int[] pixels=sheet.getRGB(x0,cuts[row],w,h,null,0,w);
                // Remove disconnected scraps from adjacent cells, retaining detached hair and accessories.
                boolean[] seen=new boolean[pixels.length];
                int[] ids=new int[pixels.length]; int id=0, biggest=0, main=0;
                Rectangle[] boxes=new Rectangle[pixels.length+1];
                int[] sizes=new int[pixels.length+1];
                for(int i=0;i<pixels.length;i++){
                    if(seen[i] || (pixels[i]>>>24)<48)continue;
                    id++; ArrayDeque<Integer> q=new ArrayDeque<>(); q.add(i);seen[i]=true;
                    Rectangle box=new Rectangle(i%w,i/w,1,1);
                    while(!q.isEmpty()){
                        int j=q.removeFirst();ids[j]=id;sizes[id]++;box.add(new Rectangle(j%w,j/w,1,1));
                        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                            int x=j%w+dx,y=j/w+dy,k=y*w+x;
                            if(x>=0 && x<w && y>=0 && y<h && !seen[k] && (pixels[k]>>>24)>=48){seen[k]=true;q.add(k);}
                        }
                    }
                    boxes[id]=box;if(sizes[id]>biggest){biggest=sizes[id];main=id;}
                }
                Rectangle near=new Rectangle(boxes[main]);near.grow(12,10);
                Rectangle bounds=new Rectangle(boxes[main]);
                for(int n=1;n<=id;n++)if(sizes[n]>=18 && near.intersects(boxes[n]))bounds.add(boxes[n]);
                for(int i=0;i<pixels.length;i++)if(ids[i]==0 || sizes[ids[i]]<18 || !near.intersects(boxes[ids[i]]))pixels[i]=0;
                BufferedImage cell=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                cell.setRGB(0,0,w,h,pixels,0,w);
                frames[col]=cell.getSubimage(bounds.x,bounds.y,bounds.width,bounds.height);
                largest=Math.max(largest,Math.max(bounds.width,bounds.height));
            }
            int size=240; BufferedImage atlas=new BufferedImage(size*6,size,BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=atlas.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            double scale=(size-12.0)/largest;
            for(int i=0;i<6;i++){
                int w=(int)Math.round(frames[i].getWidth()*scale),h=(int)Math.round(frames[i].getHeight()*scale);
                g.drawImage(frames[i],size*i+(size-w)/2,size-5-h,w,h,null);
            }
            g.dispose();ImageIO.write(atlas,"png",new File(dir,names[row]+".png"));
        }
    }
}
