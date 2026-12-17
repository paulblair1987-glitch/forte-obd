package com.fortegt.obd;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.*;
import javax.imageio.metadata.*;
import org.w3c.dom.*;
import javax.imageio.stream.ImageOutputStream;

/** Native 8:3 wallpaper and optional narrower splash. No text or embedded controls. */
public final class RenderTheme {
    private static void jpeg(BufferedImage canvas,int width)throws Exception{
        ImageWriter w=ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param=w.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(.96f);
        IIOMetadata m=w.getDefaultImageMetadata(new ImageTypeSpecifier(canvas),param);
        String format=m.getNativeMetadataFormatName();
        IIOMetadataNode tree=(IIOMetadataNode)m.getAsTree(format);
        NodeList components=tree.getElementsByTagName("componentSpec");
        for(int i=0;i<components.getLength();i++){
            Element e=(Element)components.item(i);
            e.setAttribute("HsamplingFactor","1");
            e.setAttribute("VsamplingFactor","1");
        }
        m.setFromTree(format,tree);
        try(ImageOutputStream dest=ImageIO.createImageOutputStream(new File("out/GT-"+width+".jpg"))){
            w.setOutput(dest);w.write(null,new IIOImage(canvas,null,m),param);
        }finally{w.dispose();}
    }
    public static void main(String[] args)throws Exception{
        for(int w:new int[]{1920,1280}){
            BufferedImage canvas=new BufferedImage(w,720,BufferedImage.TYPE_INT_RGB);
            Graphics2D g=canvas.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new RadialGradientPaint(w*.5f,342,w*.53f,
                    new float[]{0,.42f,.80f,1},
                    new Color[]{new Color(0x232631),new Color(0x13151e),new Color(0x080910),new Color(0x030409)}));
            g.fillRect(0,0,w,720);
            for(int i=-500;i<w+500;i+=6){
                g.setColor(new Color(0x11000000,true));
                g.drawLine(i,720,i+414,0);
            }
            for(int side:new int[]{0,1}){
                Graphics2D edge=(Graphics2D)g.create();
                if(side==1){edge.translate(w,720);edge.rotate(Math.PI);}
                edge.setPaint(new GradientPaint(0,0,new Color(0x40343948,true),w*.34f,100,new Color(0x00000000,true)));
                edge.fillPolygon(new int[]{0,w/3,w/3-110,0},new int[]{0,0,190,190},4);
                edge.setPaint(new GradientPaint(0,0,new Color(0xa2de252c,true),w*.37f,0,new Color(0x00de252c,true)));
                edge.setStroke(new BasicStroke(2));
                edge.drawPolyline(new int[]{0,w/7,w/7+55,w/2},new int[]{189,189,96,96},4);
                edge.dispose();
            }
            float size=Math.min(900,w*.56f);
            RenderBadge.paint(g,(w-size)/2,(720-size/6)/2,size,false);
            g.dispose();
            jpeg(canvas,w);
            ImageIO.write(canvas,"png",new File("out/GT-"+w+".png"));
        }
    }
}
