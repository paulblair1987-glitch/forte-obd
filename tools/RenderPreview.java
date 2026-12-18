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
    public void badge(float x,float y,float width){RenderBadge.paint(g,x,y,width,false);}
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
                    "8:42 PM",120000,60,PerformanceLog.DEFAULT_CHANNELS,saved||simulated?LoggerLayout.demo(120000):new java.util.ArrayDeque<PerformanceLog.Frame>());
        }else if(mode.equals("bounds")){
            Telemetry edge=Telemetry.demo(now);
            edge.put(Telemetry.SPEED,125.0,now);
            edge.put(Telemetry.RPM,0.0,now);
            edge.put(Telemetry.MAP,4.2,now);
            NeonLayout.render(draw,edge,now,"LIVE | Simulated long adapter name for display bounds",false,style,"20:42");
            NeonLayout.txt(draw,"SYNTHETIC BOUNDS CHECK",510,37,16,NeonLayout.AMBER,true);
        }else NeonLayout.render(draw,demo?Telemetry.demo(now):new Telemetry(),now,"Wait for Ready on phone • tap RELAY",demo,style,"8:42 PM");
        if(mode.startsWith("page")){
            Panel panel=new Panel();panel.page=Integer.parseInt(mode.substring(4));
            Telemetry t=Telemetry.demo(now);t.profile=panel.page==10?Profiles.FUEL:Profiles.TUNE;
            if(panel.page==9){
                byte[] sample=new byte[49];sample[26]=7;sample[27]=6;
                sample[33]=81;sample[35]=82;sample[7]=0x1b;sample[8]=0x58;sample[19]=37;sample[20]=(byte)0xfb;sample[21]=(byte)0xaf;
                for(int k=15;k>=0;k--)t.acceptDct(new Dct.Sample(sample,now-132-k*300));
            }
            boolean[] support=new boolean[256];java.util.Arrays.fill(support,true);t.configure(support,"SIMULATED");
            int[] extra={52,68,35,6,7,69,1,66};
            double[] vals={.989,1,2056,3.2,-2.3,59,0,14.1};
            for(int j=0;j<extra.length;j++)t.put(extra[j],vals[j],now);
            NeonLayout.render(draw,t,now,"DEMO",true,style,"8:42 PM");
            Double[] factory=panel.page==Panel.FACTORY_PAGE?new Double[]{0.,-11.6,24.5,0.,0.,1.,64.}:null;
            panel.render(draw,t,now,true,"DEMO",factory);
        }
        g.dispose();
        ImageIO.write(image,"png",new File(out));
    }
}
