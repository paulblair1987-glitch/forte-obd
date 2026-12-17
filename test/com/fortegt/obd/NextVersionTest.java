package com.fortegt.obd;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

public final class NextVersionTest {
    static int assertions;
    static void check(boolean b,String s){assertions++;if(!b)throw new AssertionError(s);}
    static void near(Double a,double b){check(a!=null&&Math.abs(a-b)<.001,"Expected "+b+", got "+a);}
    static byte[] bytes(int...x){byte[] b=new byte[x.length];for(int i=0;i<x.length;i++)b[i]=(byte)x[i];return b;}
    static boolean[] all(){boolean[] b=new boolean[256];for(int p:Obd.PIDS)b[p]=true;return b;}
    static Telemetry data(){Telemetry t=new Telemetry();t.configure(all(),"fixture");return t;}
    public static void main(String[] args)throws Exception{
        // Full continuation chain through A0, including conflicting replies and raw A4.
        Map<String,String> f=new HashMap<>();for(String c:new String[]{"ATE0","ATL0","ATS0","ATH0","ATSP0"})f.put(c,"OK");
        f.put("0100","410000380001\r410008000001");f.put("0120","412000002001");f.put("0140","414000000001");f.put("0160","416060000001");f.put("0180","418000000001");f.put("01A0","41A010000000");f.put("01A4","41A403300722");f.put("0162","4162D4");f.put("0163","4163012C");
        List<String> requests=new ArrayList<>();Obd obd=new Obd((c,t)->{requests.add(c);if(!f.containsKey(c))throw new IOException(c);return f.get(c);});
        check(obd.supports(0xA4)&&obd.supports(0x63)&&obd.supports(5),"union and continuation");near(obd.read(0xA4),1.826);check(obd.gearStatus()==3,"gear code");near(obd.read(0x62),87);near(obd.read(0x63),300);check(obd.read(0x0F)==null&&!requests.contains("010F"),"unsupported skipped");
        check(Obd.payload("410C0100\r410C0200",12,2)==null,"conflicting ECU values rejected");check(Obd.payload("410C010000",12,2)==null,"extra bytes rejected");check(Obd.decodeGearStatus(bytes(0,0x30,0,0))==null,"A0 invalid");check(Obd.decodeGearStatus(bytes(1,0x30,0,0))==3,"A0 valid only");check(Obd.decode(0xA4,bytes(1,0x30,0,0))==null,"A1 invalid");check(!Obd.allowed("04")&&!Obd.allowed("22F190")&&!Obd.allowed("ATSH7E0")&&Obd.allowed("01A4"),"read-only allowlist");
        near(Obd.decode(5,bytes(130)),194);near(Obd.decode(15,bytes(70)),86);near(Obd.decode(17,bytes(255)),100);near(Obd.decode(14,bytes(152)),12);
        Telemetry t=data();t.put(12,0.0,1000);near(t.get(12,1000),0);check(t.get(12,2501)==null,"RPM expires");t.put(11,25.0,3000);t.put(51,14.5,3000);near(t.boost(3000),10.5);check(t.boost(4501)==null,"stale boost");t.put(11,25.0,5000);t.put(51,null,5000);check(t.boost(5000)==null,"NO DATA invalidates baro");t.put(12,4000.0,6000);t.put(0x62,80.0,6000);t.put(0x63,300.0,6000);near(t.engineHp(6000),960000/7120.909);check(t.engineHp(7501)==null,"stale power");
        t=data();for(int i=0;i<3;i++){long now=1000+i*350;t.put(13,50.0,now);t.put(12,50*Telemetry.rpmPerMph(3),now);Integer g=t.gear(now);check(i<2?g==null:g==3,"gear confidence");}check(t.gearLabel().equals("Estimated"),"estimated label");t.putGearStatus(3,1700);check(t.gear(1700)==3&&t.gearLabel().equals("ECU reported"),"ECU gear");t.putGearStatus(4,1800);check(t.gear(1800)==null,"gear mismatch");t.putGearStatus(null,1900);t.put(12,50*Telemetry.rpmPerMph(4),1900);check(t.gear(1900)==null,"shift hides immediately");t.put(13,0.0,2000);check(t.gear(2000)==null,"stop hides gear");
        t=data();for(int i=0;i<3;i++){long now=1000+i*350;t.put(13,12.0,now);t.put(12,12*Telemetry.rpmPerMph(1),now);check(t.gear(now)==null,"first/reverse ambiguous");}t.put(0xA4,3.643,1700);check(t.gear(1700)==null,"new valid gear still needs stability");
        t=Telemetry.demo(100000);check(t.wheelHp(100000)>0,"accelerating demo wheel estimate");check(t.wheelHp(104000)==null,"stale wheel estimate");Telemetry old=t.offlineCopy();check(old.get(12,100000)==null&&old.count(12)==5,"disconnect preserves stats not readings");
        Generation gen=new Generation();int pair=gen.next();check(gen.active(pair),"pair started");gen.next();check(!gen.active(pair),"timeout ignores late token");int connection=gen.next();gen.next();check(!gen.active(connection),"disconnect rejects callback");int reconnect=gen.next();check(gen.active(reconnect)&&!gen.active(connection),"reconnect has fresh token");
        // Deterministic simulated 45 ms service time, 60-second model, all channels advertised.
        t=data();PollPlan plan=new PollPlan(all());long now=0;while(now<60000){int index=plan.next(now);now=Math.max(now,plan.due(index))+45;if(now>=60000)break;int pid=Obd.PIDS[index];t.put(pid,1.0,now);plan.complete(index,now);}check(t.hz(12)>t.hz(5)&&t.hz(5)>t.hz(51),"poll priority");check(t.count(0xA4)>0&&t.count(0x63)>0,"extended no starvation");System.out.println("Simulated 45 ms service time, 60 s, all PIDs supported (NOT vehicle measurements):");System.out.print(t.summary(now));
        File dir=Files.createTempDirectory("forte-csv").toFile();CsvLog log=new CsvLog(dir);log.row(123,"reply","010C","","","a\r\nb,\"c\"");ByteArrayOutputStream copy=new ByteArrayOutputStream();log.close();log.await(3000);log.copyTo(copy);String csv=copy.toString("UTF-8");check(csv.contains("utc,elapsed_ms,event")&&csv.contains("a\\r\\nb,\"\"c\"\"")&&csv.contains(",123,"),"CSV timestamp and escaping");check(log.file().delete()&&dir.delete(),"clean test output");
        // The dashboard and logger's Home control uses the same bounds as the renderer.
        for (NeonLayout.DashboardButton button : NeonLayout.DashboardButton.values()) {
            check(NeonLayout.DashboardButton.at(button.x + button.width / 2f, 55) == button,
                    "tap in center of " + button);
            check(NeonLayout.DashboardButton.at(button.x + button.width, 55) == null,
                    "right edge falls outside " + button);
        }
        check(NeonLayout.DashboardButton.at(1800, 19) == null, "above Home");
        check(NeonLayout.DashboardButton.at(1800, 92) == null, "below Home");
        check(NeonLayout.DashboardButton.at(1729, 55) == null, "gap before Home");
        System.out.println("NextVersionTest passed: "+assertions+" assertions");
    }
}
