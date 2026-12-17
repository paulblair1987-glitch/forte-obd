package com.fortegt.obd;
import java.util.*;
/** Identical timing input on both releases. Simulated responses, no vehicle communication. */
public final class FuelTiming {
 public static void main(String[] args)throws Exception {
  RateCheck.Sim clock=new RateCheck.Sim(false,false);
  clock.engine=RateCheck.fixture("fueling-ms.txt").stream().mapToInt(Integer::parseInt).toArray();
  Telemetry t=new Telemetry();
  ScanLoop loop=new ScanLoop(clock,()->clock.now,clock::log,s->{},t,"sim");
  loop.select(Profiles.FUEL);loop.prime(true);
  long start=clock.now,last=start;int before=t.count(12),prior=before;
  ArrayList<Long> gaps=new ArrayList<>();
  while(clock.now-start<360000){
   long wait=loop.step();clock.now+=wait;
   if(t.count(12)>prior){gaps.add(clock.now-last);last=clock.now;prior=t.count(12);}
  }
  Collections.sort(gaps);
  double sec=(clock.now-start)/1000.;
  System.out.printf(Locale.US,"Fueling simulation: RPM %.3f Hz, speed %.3f Hz, measured %.3f Hz, target %.3f Hz, rail %.3f Hz, RPM p95 %d ms, max %d ms%n",
      (prior-before)/sec,t.count(13)/sec,t.count(52)/sec,t.count(68)/sec,t.count(35)/sec,gaps.get((int)(gaps.size()*.95)),Collections.max(gaps));
  assert t.count(52)>sec*2.55 && t.count(68)>sec*2.55 && t.count(35)>sec*2.55 && t.count(13)>sec*3 && (prior-before)>sec*3 && gaps.get((int)(gaps.size()*.95))<600;
 }
}
