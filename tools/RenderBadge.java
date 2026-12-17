package com.fortegt.obd;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Run from the project root. Makes both launcher variants from the dashboard path. */
public final class RenderBadge {
    private static final Path2D.Float PATH=new Path2D.Float();
    static {
        GtMark.trace(new GtMark.Outline(){
            public void move(float x,float y){PATH.moveTo(x,y);}
            public void line(float x,float y){PATH.lineTo(x,y);}
            public void curve(float a,float b,float c,float d,float x,float y){PATH.curveTo(a,b,c,d,x,y);}
            public void close(){PATH.closePath();}
        });
    }
    static void paint(Graphics2D target,float x,float y,float width,boolean small){
        Graphics2D g=(Graphics2D)target.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
        g.translate(x,y);
        g.scale(width/GtMark.WIDTH,width/GtMark.WIDTH);
        g.setPaint(gloss(GtMark.FACE));
        g.fill(PATH);
        for(int i=0;i<GtMark.INK.length;i++){
            float offset=GtMark.OFFSET[i];
            g.translate(0,offset);
            g.setPaint(i==2?gloss(GtMark.RED):i==3?gloss(GtMark.SHINE):new Color(GtMark.INK[i],true));
            float line=small && i==2?20:GtMark.STROKE[i];
            g.setStroke(new BasicStroke(line,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.draw(PATH);
            g.translate(0,-offset);
        }
        g.dispose();
    }
    private static Paint gloss(int[] colors){
        Color[] stops=new Color[colors.length];
        for(int i=0;i<colors.length;i++)stops[i]=new Color(colors[i],true);
        return new LinearGradientPaint(0,0,8,GtMark.HEIGHT,GtMark.LIGHT,stops);
    }
    private static void panel(Graphics2D g,int size,boolean round){
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        float r=round?size*.39f:0;
        g.setPaint(new LinearGradientPaint(0,0,0,size,new float[]{0,.44f,.72f,1},
                new Color[]{new Color(0x33363e),new Color(0x161820),new Color(0x0b0c11),new Color(0x171820)}));
        g.fill(new RoundRectangle2D.Float(0,0,size,size,r,r));
        if(round){
            g.setPaint(new GradientPaint(0,0,new Color(0x616470),0,size,new Color(0x24252c)));
            g.setStroke(new BasicStroke(2));
            g.draw(new RoundRectangle2D.Float(1,1,size-2,size-2,r,r));
        }
    }
    private static BufferedImage icon(int size,boolean background,boolean foreground,boolean adaptive){
        BufferedImage image=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        if(background)panel(g,size,!adaptive);
        float width=size*(adaptive?64f/108:.88f);
        if(foreground)paint(g,(size-width)/2,(size-width/6)/2,width,true);
        g.dispose();
        return image;
    }
    private static void write(String name,BufferedImage image)throws IOException{
        File file=new File(name);
        file.getParentFile().mkdirs();
        ImageIO.write(image,"png",file);
    }
    public static void main(String[] args)throws Exception{
        BufferedImage legacy=icon(192,true,true,false);
        BufferedImage bg=icon(432,true,false,true),fg=icon(432,false,true,true);
        write("res/drawable-xxxhdpi/app_icon.png",legacy);
        write("res/drawable-nodpi/gt_foreground.png",fg);
        write("res/drawable-nodpi/gt_background.png",bg);
        BufferedImage badge=new BufferedImage(1248,208,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=badge.createGraphics();paint(g,0,0,1248,false);g.dispose();
        write("out/GT-badge.png",badge);
        BufferedImage proof=new BufferedImage(1000,300,BufferedImage.TYPE_INT_RGB);
        g=proof.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(new Color(0x08091a));g.fillRect(0,0,1000,300);
        paint(g,40,102,576,false);
        g.drawImage(legacy,663,78,144,144,null);
        g.setClip(new Ellipse2D.Double(830,78,144,144));
        g.drawImage(bg,794,42,216,216,null);g.drawImage(fg,794,42,216,216,null);
        g.dispose();write("out/GT-icons.png",proof);
    }
}
