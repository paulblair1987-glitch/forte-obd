package com.fortegt.obd;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
public final class RenderPreview implements NeonLayout.Draw {
    private final Graphics2D g;
    RenderPreview(Graphics2D g){this.g=g;g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);}
    private void color(int c){g.setColor(new Color(c,true));}
    public void rect(float x,float y,float w,float h,float r,int c){color(c);g.fill(new RoundRectangle2D.Float(x,y,w,h,r*2,r*2));}
    public void line(float x,float y,float xx,float yy,float w,int c){color(c);g.setStroke(new BasicStroke(w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(new Line2D.Float(x,y,xx,yy));}
    public void text(String s,float x,float y,float size,int c,boolean bold,int align){color(c);g.setFont(new Font("SansSerif",bold?Font.BOLD:Font.PLAIN,Math.round(size)));float width=g.getFontMetrics().stringWidth(s);g.drawString(s,x-(align==1?width/2:align==2?width:0),y);}
    static int parseStyle(String name){
        if(name==null)return DashboardStyle.DEFAULT;
        name=name.trim().toLowerCase();
        if(name.startsWith("track"))return DashboardStyle.TRACK;
        if(name.startsWith("obs"))return DashboardStyle.OBSIDIAN;
        return DashboardStyle.HORIZON;
    }
    public static void main(String[] a)throws Exception{
        long now=100000;
        String out=a.length>0?a[0]:"preview.png";
        boolean demo=a.length<2||!a[1].equalsIgnoreCase("offline");
        int style=a.length>2?parseStyle(a[2]):DashboardStyle.HORIZON;
        BufferedImage image=new BufferedImage(1920,720,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();
        RenderPreview draw=new RenderPreview(g);
        String mode=a.length>1?a[1]:"demo";
        if(mode.startsWith("logger")||mode.equals("history")){
            boolean saved=mode.equals("history"), simulated=mode.equals("logger-demo");
            LoggerLayout.render(draw,style,simulated,saved,false,
                    saved?"Synthetic example session   ·   2026-12-14T15:30:00.000Z":simulated?"Simulated telemetry. Recording is disabled.":"OFFLINE | Connect in Setup to record",
                    saved?"601 samples   ·   02:00   ·   user stop   ·   0 dropped   ·   Window ends at 02:00":simulated?"Sample window includes a simulated signal dropout":"ECU rates: RPM 0.00 Hz   Speed 0.00 Hz   MAP 0.00 Hz",
                    120000,60,PerformanceLog.DEFAULT_CHANNELS,saved||simulated?LoggerLayout.demo(120000):new java.util.ArrayDeque<PerformanceLog.Frame>());
        }else if(mode.equals("bounds")){
            Telemetry edge=Telemetry.demo(now);
            edge.put(Telemetry.SPEED,125.0,now);
            edge.put(Telemetry.RPM,0.0,now);
            edge.put(Telemetry.MAP,4.2,now);
            NeonLayout.render(draw,edge,now,"LIVE | Simulated long adapter name for display bounds",false,style);
            NeonLayout.txt(draw,"SYNTHETIC BOUNDS CHECK",487,82,16,NeonLayout.AMBER,true);
        }else NeonLayout.render(draw,demo?Telemetry.demo(now):new Telemetry(),now,"OFFLINE | Select Setup to connect",demo,style);
        g.dispose();
        ImageIO.write(image,"png",new File(out));
    }
}
