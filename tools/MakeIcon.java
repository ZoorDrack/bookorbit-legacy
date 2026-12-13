import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Run java -Djava.awt.headless=true tools/MakeIcon.java from the project root. */
public class MakeIcon {
    static final Color GOLD=new Color(0xffc45b);
    static void page(Graphics2D g) {
        Path2D p=new Path2D.Double();
        p.moveTo(62,52);
        p.curveTo(53,45,41,41,29,41);
        p.quadTo(26,41,26,44);
        p.lineTo(26,80);
        p.quadTo(26,82,29,82);
        p.quadTo(46,82,62,91);
        p.closePath();
        g.setPaint(new GradientPaint(42,53,new Color(0xfff9e6),61,85,new Color(0xffe6b2)));
        g.fill(p);
        p.reset();
        p.moveTo(20,50); p.lineTo(20,88); p.quadTo(42,87,62,96);
        g.setStroke(new BasicStroke(3.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0x87e3ce)); g.draw(p);
    }

    static void render(String dir,String name,int n,boolean adaptive) throws Exception {
        int k=6;
        BufferedImage large=new BufferedImage(n*k,n*k,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=large.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(n*k/128.,n*k/128.);
        if (adaptive) {
            g.translate(64,64); g.scale(.68,.68); g.translate(-64,-64);
        } else {
            g.setPaint(new GradientPaint(20,4,new Color(0x12837c),86,124,new Color(0x052a36)));
            g.fill(new RoundRectangle2D.Double(3,3,122,122,31,31));
        }
        g.setColor(GOLD);
        g.setStroke(new BasicStroke(3.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        Path2D orbit=new Path2D.Double();
        orbit.moveTo(13,86);
        orbit.curveTo(16,54,93,15,111,29);
        orbit.curveTo(115,32,115,37,113,42);
        g.draw(orbit);
        page(g);
        g.translate(128,0); g.scale(-1,1); page(g);
        g.scale(-1,1); g.translate(-128,0);
        orbit.reset(); orbit.moveTo(13,86);
        orbit.curveTo(7,119,103,79,113,42);
        g.setColor(new Color(0x064047));
        g.setStroke(new BasicStroke(8f)); g.draw(orbit);
        g.setColor(GOLD);
        g.setStroke(new BasicStroke(4.5f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND)); g.draw(orbit);
        g.fill(new Ellipse2D.Double(89,18,17,17));
        g.setColor(new Color(0xffefb4));
        g.fillPolygon(new int[]{38,41,49,41,38,35,27,35},new int[]{14,23,26,29,38,29,26,23},8);
        g.dispose();
        BufferedImage small=new BufferedImage(n,n,BufferedImage.TYPE_INT_ARGB);
        g=small.createGraphics();
        g.drawImage(large.getScaledInstance(n,n,Image.SCALE_AREA_AVERAGING),0,0,null);
        g.dispose();
        File folder=new File("app/src/main/res/"+dir);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new java.io.IOException(dir);
        ImageIO.write(small,"png",new File(folder,name+".png"));
    }
    public static void main(String[] args) throws Exception {
        String[] densities={"mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"};
        int[] sizes={48,72,96,144,192};
        for(int i=0;i<sizes.length;i++) render("mipmap-"+densities[i],"ic_launcher",sizes[i],false);
        render("drawable-xxxhdpi","orbit_foreground",432,true);
    }
}
