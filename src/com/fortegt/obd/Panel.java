package com.fortegt.obd;
import java.util.*;
import static com.fortegt.obd.NeonLayout.*;

/** Fixed, bounded slots keep controls reachable on the Gen5W. */
final class Panel {
    static final int FACTORY_PAGE=11;
    static final String[] PAGES={"Cockpit","Tuner","Engine","Power","Health","Min / Max","My gauges","Temperatures","Fuel system","DCT Experimental","Fueling","Factory signals"};
    private static final int[] FACTORY_FIELDS={1,2,3,0,6,4};
    private static final String[] FACTORY_LABELS={
        "Steering angle (°)","Brake input (raw)","Accelerator input (raw)",
        "Factory speed (km/h)","12 V charge (%)","Selector code (raw)"
    };
    static final int[][] FIELDS={{},{12,0,52,14,6,7,17,69,13,68,35,15},
        {12,4,67,17,5,15,14,66,11,51,98,99},
        {12,0,13,256,98,99,257,258,5,15,14,17},
        {1,66,31,47,6,7,52,68,5,15,60,70},
        {12,0,13,17,5,15,14,98,4,69,35,66},
        {12,0,13,5,15,17,14,256,257,6,7,52},
        {5,15,70,60,12,0,13,66,11,51,17,4},
        {6,7,52,68,35,47,46,73,74,76,17,69}};
    static final String[] PALETTES={"Aurora","Amber","Ice","Red"};
    static final int[] ACCENTS={0xff51f2db,0xffffba69,0xff85caff,0xffff7487};
    static final String[] KINDS=Tiles.KINDS;
    static final int[] OPTIONS=Tiles.OPTIONS;
    int page,palette;
    int[] custom=FIELDS[6].clone(),kind=new int[12];
    final double[][] trail=new double[12][60];
    long last=-1;int cursor,size,prior=-1;
    String warning="";
    void reset(){size=cursor=0;last=-1;}
    static String sources(Telemetry t,long n,boolean demo){
        if(demo)return "Demo · simulated values only";
        StringBuilder s=new StringBuilder(t.driveId.isEmpty()?"Radio / direct or offline":"Phone relay / OBDLink LX");
        for(int p:Tiles.OPTIONS){
            String via="ECU 01 "+String.format(Locale.US,"%02X",p);
            boolean available=value(t,p,n,false)!=null;
            long age;
            switch(p){
                case 0:via="MAP − BARO";age=Math.max(t.age(11,n),t.age(51,n));break;
                case 256:via="RPM + torque model";age=Math.max(t.age(12,n),Math.max(t.age(98,n),t.age(99,n)));break;
                case 257:via="speed model";age=t.age(13,n);break;
                case 258:via=t.transmission(n)!=null?"TCM":"ECU A4";age=t.gearAge(n);break;
                default:age=t.age(p,n);
            }
            String state=Profiles.fuelChannel(p)?t.fuelState(p,n):available&&age>=0?age+" ms":"—";
            s.append('\n').append(label(p)).append("  /  ").append(via).append("  /  ").append(state);
        }
        Dct.Sample block=t.transmission(n);
        return s.append("\nNext gear, slip, provisional temperatures / TCM / ")
            .append(block==null?"—":(n-block.time)+" ms").toString();
    }
    static String label(int p){return Tiles.label(p);}
    static Double value(Telemetry t,int p,long n,boolean peak){
        if(peak)return t.peak(p);
        if(p==0)return t.boost(n);
        if(p==256)return t.engineHp(n);
        if(p==257)return t.wheelHp(n);
        if(p==258){Integer g=t.reportedGear(n);return g==null?null:g.doubleValue();}
        return t.get(p,n);
    }
    static double fraction(int p,double v){
        double min=p==0?-15:p==6||p==7?-40:p==14?-30:0;
        double max=p==12?8000:p==0?30:p==13?160:p==52||p==68||p==164?2:p==66?18:p==5||p==15?260:p==60?2000:p==35?4000:p==51?20:p==11?40:p==14?60:p==99?500:p==256||p==257?400:p==258?7:p==6||p==7?40:p==31?7200:100;
        return Math.min(1,Math.max(0,(v-min)/(max-min)));
    }
    private void renderDct(Draw d,Telemetry t,long n,boolean demo,int accent){
        Dct.Sample s=t.transmission(n);
        final int pink=0xffff95bc;
        String[] labels={"C1    /    ODD SHAFT","CURRENT GEAR","C2    /    EVEN SHAFT"};
        for(int i=0;i<3;i++){
            int x=42+616*i,c=i==2?pink:accent;
            d.rect(x,181,598,331,18,0xff161e32);
            d.rect(x+24,182,550,5,2,c);
            center(d,labels[i],x+299,236,25,c,true);
            String v=s==null?"—":i==1?Dct.gear(s.current):String.format(Locale.US,"%+.1f",i==0?s.odd:s.even);
            center(d,v,x+299,368,i==1?124:94,s==null?MUTED:WHITE,true);
            center(d,i==1?(s==null?"TCM":"NEXT   "+Dct.gear(s.next)):"SLIP   /   RPM",x+299,421,25,MUTED,true);
            if(i!=1)center(d,"TEMP   "+(s==null?"—":s.degrees(i==0?1:2))+" °F",x+299,486,40,c,true);
            else if(s!=null)center(d,t.dctRate(n),x+299,483,32,accent,true);
        }
        String detail=s!=null?String.format(Locale.US,"TCM   /   %.0f RPM      •      SAMPLE AGE   %d ms",s.rpm,n-s.time):
            demo?"No simulated transmission data":t.dctState.isEmpty()?"Park and enable 7-DCT before starting a drive on the phone":"TCM live".equals(t.dctState)?"Waiting for a fresh sample":t.dctState;
        if(s!=null&&!"TCM live".equals(t.dctState)&&!t.dctState.isEmpty())detail=t.dctState+"   /   "+(n-s.time)+" ms";
        center(d,detail,960,598,33,WHITE,true);
        center(d,"TEMPERATURES PROVISIONAL    /    Shaft speed differences during shifts do not measure wear",960,675,22,MUTED,false);
    }
    private String missing(Telemetry t,int p,long n){
        if(p==256)return Profiles.fueling(t.profile)&&!t.dctState.isEmpty()?"Limited with DCT":"Check torque / RPM timing";
        if(p==257)return "Needs acceleration";
        if(p==258)return "Needs fresh gear";
        if(p==0)return "Needs MAP + BARO";
        if(t.scanned()&&!t.supports(p))return "Unsupported";
        if((p==52||p==68||p==35)&&Profiles.cadence(t.profile,p,-1)==0)return "Select Fueling";
        if(Profiles.fuelChannel(p))return t.fuelState(p,n);
        return t.state(p,n);
    }
    private void renderFuel(Draw d,Telemetry t,long n,int accent){
        int ratio=t.showAfr?t.ratio:0;
        String unit=t.showAfr?"AFR":"LAMBDA";
        for(int i=0;i<2;i++){
            int x=42+i*926,p=i==0?52:68,c=i==0?accent:0xffff80ac;
            d.rect(x,178,910,306,18,0xff161e32);
            d.rect(x+30,178,850,5,2,c);
            center(d,(i==0?"MEASURED   /   ":"COMMANDED   /   ")+unit,x+455,241,32,c,true);
            Double v=t.get(p,n);
            center(d,Profiles.mix(v,ratio),x+455,393,148,v==null?MUTED:Profiles.excursion(v)?0xffffc459:WHITE,true);
            center(d,v==null?missing(t,p,n):"λ  "+Profiles.mix(v,0)+"     /     "+t.fuelState(p,n),x+455,454,26,Profiles.excursion(v)?0xffffc459:MUTED,true);
        }
        int[] ids={12,35,0};
        String[] names={"RPM","RAIL PSI","ECU BOOST PSI"};
        for(int i=0;i<3;i++){
            int x=42+i*616,p=ids[i];Double v=value(t,p,n,false);
            d.rect(x,503,598,134,15,0xff161e32);
            txt(d,names[i],x+24,581,24,accent,true);
            right(d,v==null?missing(t,p,n):Profiles.value(p,v),x+570,584,v==null?22:49,WHITE,true);
        }
        txt(d,"AFR = λ × "+Profiles.mix(1.,t.ratio)+"    /    SET FUEL ON PHONE BEFORE DRIVE",44,692,21,MUTED,true);
        right(d,Profiles.fueling(t.profile)?"REVIEW = λ OUTSIDE 0.70–1.20":"MODE   →   FUELING FOR BOTH CHANNELS",1870,692,21,accent,true);
    }
    private void renderFactory(Draw d,Double[] signals,boolean demo,int accent){
        for(int i=0;i<FACTORY_FIELDS.length;i++){
            int x=42+i%3*618,y=178+i/3*239;
            Double value=signals==null?null:signals[FACTORY_FIELDS[i]];
            String display=value==null?"—":String.format(Locale.US,i==5?"%.0f":"%.1f",value);
            d.rect(x,y,596,219,14,0xff171e32);
            txt(d,FACTORY_LABELS[i],x+24,y+51,27,accent,true);
            txt(d,display,x+24,y+157,76,value==null?MUTED:WHITE,true);
        }
        txt(d,demo?"SIMULATED FACTORY SIGNALS":"GEN5W   /   ENABLE FACTORY SIGNALS IN PARKED OPTIONS",44,695,21,MUTED,true);
        right(d,"RAW INPUTS ARE UNCALIBRATED   /   SELECTOR 0 IS UNKNOWN",1872,695,21,MUTED,true);
    }
    void render(Draw d,Telemetry t,long n,boolean demo,String status){
        render(d,t,n,demo,status,null);
    }
    void render(Draw d,Telemetry t,long n,boolean demo,String status,Double[] factory){
        int accent=ACCENTS[palette];
        d.rect(482,19,181,70,10,0xff202338);
        center(d,"MODE",572,44,17,accent,true);
        center(d,Profiles.LABEL[t.profile],572,74,23,WHITE,true);
        d.rect(1125,19,145,70,10,0xff202338);
        center(d,"PAGES",1198,62,24,accent,true);
        if(page!=prior){reset();prior=page;}
        if(page==0){
            if(!demo&&!warning.isEmpty()){d.rect(575,669,790,47,8,0xff482835);center(d,warning,970,702,24,AMBER,true);}
            return;
        }
        d.rect(0,105,1920,615,0,0xff0a0e1a);
        txt(d,String.format(Locale.US,"%02d   /   %s",page+1,PAGES[page].toUpperCase(Locale.US)),44,150,26,accent,true);
        if(!warning.isEmpty()&&!demo)center(d,warning,935,150,24,AMBER,true);
        String source=page==FACTORY_PAGE?(factory==null?"FACTORY FEED UNAVAILABLE":"FACTORY POLL   /   EXPERIMENTAL"):
            page==5?"SESSION RANGE   /   HELD":status.startsWith("LIVE")?"CONNECTED   /   — UNAVAILABLE":"OFFLINE";
        right(d,demo?"SIMULATION":source,1872,150,22,stateColor(status,demo),true);
        if(page==FACTORY_PAGE){renderFactory(d,factory,demo,accent);return;}
        if(page==10){renderFuel(d,t,n,accent);return;}
        if(page==9){renderDct(d,t,n,demo,accent);return;}
        int[] fields=page==6?custom:FIELDS[page];
        boolean add=last<0||n-last>=180;
        if(add){cursor=(cursor+1)%60;size=Math.min(60,size+1);last=n;}
        for(int i=0;i<12;i++){
            int p=fields[i],x=42+i%4*462,y=172+i/4*166,style=page==6?kind[i]:0;
            int col=i%4==2?0xffff95bc:accent;
            Double v=value(t,p,n,page==5);
            if(add)trail[i][cursor]=v==null?Double.NaN:fraction(p,v);
            d.rect(x,y,448,152,14,0xff171e32);
            boolean mixture=p==52||p==68;
            txt(d,mixture?(p==52?"Measured ":"Target ")+(t.showAfr?"AFR":"lambda"):label(p),x+19,y+36,23,MUTED,true);
            if(page==5){
                txt(d,Profiles.range(t,p),x+19,y+106,Profiles.range(t,p).length()>15?32:42,v==null?MUTED:WHITE,true);
                continue;
            }
            String text=mixture?Profiles.mix(v,t.showAfr?t.ratio:0):Profiles.value(p,v);
            if(p==258&&v!=null)text=Dct.gear(v.intValue());
            txt(d,text,x+17,y+107,text.length()>7?48:61,v==null?MUTED:WHITE,true);
            if(v==null){
                String why=missing(t,p,n);
                right(d,why,x+425,y+98,21,MUTED,false);
            }else if(style==0&&p!=1){
                d.rect(x+20,y+125,408,7,3,0xff303b56);
                double f=fraction(p,v);
                if(f>0)d.rect(x+20,y+125,(float)(408*f),7,3,col);
            }else if(style==2){
                for(int j=1;j<size;j++){
                    int a=(cursor+60-j)%60,b=(a+1)%60;
                    if(!Double.isNaN(trail[i][a])&&!Double.isNaN(trail[i][b]))
                        d.line(x+426-3*j,y+125-(float)trail[i][a]*68,x+429-3*j,y+125-(float)trail[i][b]*68,2,col);
                }
            }else if(style==3){
                arc(d,x+363,y+79,47,130,410,8,0xff344059);
                arc(d,x+363,y+79,47,130,130+280*fraction(p,v),8,col);
            }
        }
        txt(d,page==6?"HOLD A TILE TO EDIT WHILE PARKED":"SWIPE TO CHANGE PAGE",45,699,18,MUTED,true);
        right(d,"—   UNAVAILABLE     /     MODE CHANGES WHAT THE PHONE READS",1870,699,18,MUTED,true);
    }
}
