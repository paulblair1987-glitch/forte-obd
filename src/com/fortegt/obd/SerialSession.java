package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;

final class SerialSession implements Runnable, Closeable {
    private final BluetoothAttempt attempt;
    interface Listener{void status(String message);void ended(String message);}
    private final BluetoothDevice device; private final Listener listener; private final Telemetry data; private final CsvLog log;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private volatile boolean reachedLimit;
    private String lastLabel="",lastTcm="";
    private int validSamples;
    private BluetoothSocket socket; private volatile boolean stopped; private long operation; private boolean timedOut;
    SerialSession(BluetoothAttempt attempt, Telemetry t, Listener listener) {
        this.attempt = attempt;
        device = attempt.device;
        log = attempt.log;
        data = t;
        this.listener = listener;
    }
    private void record(String event,String p,String v,String u,String raw){if(log!=null)log.row(SystemClock.elapsedRealtime(),event,p,v,u,raw);}
    private void status(String s){record("state","",s,"","");listener.status(s);}
    @Override public void run(){String end="Disconnected";try{
        if (attempt.parkedActive()) {
            timer.schedule(this::finishParkedRun,BluetoothAttempt.RUN_MS,TimeUnit.MILLISECONDS);
        }
        status("OPENING SERIAL | Bluetooth SPP");BluetoothSocket connection=openSocket();
        if (stopped) return;
        attempt.link(LinkWatch.Kind.SOCKET_OPEN);
        attempt.success("SPP socket open");
        if (attempt.socketOnly()) {
            end = "SECURE RFCOMM PASSED | Use Already paired for live OBD";
            return;
        }
        InputStream input=connection.getInputStream();OutputStream output=connection.getOutputStream();
        if (attempt.relay()) {
            if(attempt.stream){receive(input,output);return;}
            status("PHONE RELAY | Checking connection");
            long token = begin();
            ScheduledFuture<?> deadline = timer.schedule(() -> expire(token), 5, TimeUnit.SECONDS);
            try {
                RelayProtocol.checkGreeting(input);
                attempt.success("Phone relay ready");
            } finally {
                deadline.cancel(false);
                if (finish(token)) throw new IOException("Phone relay handshake timed out");
            }
        }
        Obd obd=new Obd((command,timeout)->request(input,output,command,timeout),(c,r) -> {
            record("reply", c, "", "", r);
            if (c.startsWith("AT") && r.toUpperCase(Locale.US).contains("OK"))
                attempt.success("Accepted " + c);
        }, s -> {
            if (s.startsWith("WAITING FOR ECU")) attempt.success("ELM setup complete");
            else if (s.startsWith("PID SCAN")) attempt.success("ECU replied to 0100");
            status(s);
        });
        data.configure(obd.supported(),obd.bitmapReport());record("supported","",obd.bitmapReport(),"bitmap","");
        attempt.success("PID scan complete");
        status("WAITING FOR LIVE DATA | PID scan complete");
        PollPlan plan=new PollPlan(obd.supported());long lastPrimary=SystemClock.elapsedRealtime();boolean live=false;
        while(!stopped){long now=SystemClock.elapsedRealtime();int next=plan.next(now);
            if(now-lastPrimary>12000)throw new IOException("No valid RPM, speed or MAP for 12 seconds. Check ignition / reconnect");
            if(next<0)throw new IOException("No supported dashboard PIDs advertised");
            if(plan.due(next)>now){Thread.sleep(Math.min(50,plan.due(next)-now));continue;}
            int pid=Obd.PIDS[next];Double value=obd.read(pid);now=SystemClock.elapsedRealtime();if(stopped)break;
            if(pid==Telemetry.GEAR){Integer gear=obd.gearStatus();data.putGear(value,gear,obd.gearRaw(),now);record("sample","A4.status",gear==null?"":gear.toString(),gear==null?"NO_VALID_REPLY":"ECU gear code", "");}
            else data.put(pid,value,now);
            if (value != null) validSamples++;
            plan.complete(next,now);
            record("sample",String.format(Locale.US,"%02X",pid),value==null?"":Double.toString(value),value==null?"NO_VALID_REPLY":Obd.NAMES[next],"");
            if(pid==Telemetry.RPM||pid==Telemetry.SPEED||pid==Telemetry.MAP){if(value!=null){lastPrimary=now;if(!live){live=true;attempt.success("Primary PID received");status("LIVE | "+attempt.familyLabel());}}}
            if(live&&now-lastPrimary>3000){live=false;status("WAITING FOR LIVE DATA | no fresh primary reply");}
        }
    }catch(IOException|RuntimeException e){end=e.getMessage()==null?"Bluetooth or adapter connection ended":e.getMessage();}catch(InterruptedException e){Thread.currentThread().interrupt();}finally{
        closeSocket();
        timer.shutdownNow();
        String outcome = reachedLimit ? "Parked test time limit | " + validSamples + " valid readings"
                : stopped ? "Disconnected" : end;
        record("state","",outcome,"","");
        attempt.observe("valid_samples",Integer.toString(validSamples));
        // Keep the receiver active briefly for asynchronous disconnect notifications.
        // The socket has already closed. A late ACL event alone cannot identify who hung up.
        if (!stopped && !attempt.socketOnly()) {
            attempt.observe("post_close","Observing for 1000 ms");
            try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        // 0.4.5: relate the loss to the adapter's own link and profile broadcasts, after the late ones arrive.
        String loss = attempt.lossClass();
        if (!loss.isEmpty()) attempt.observe("link_loss", loss);
        attempt.finish(outcome);
        listener.ended(outcome);
    }}
    private void receive(InputStream input,OutputStream output)throws IOException,InterruptedException{
        status("PHONE | Waiting for phone stream");
        DataInputStream in=new DataInputStream(new BufferedInputStream(input));
        DataOutputStream out=new DataOutputStream(output);
        DriveStream feed=null;
        boolean live=false; int packet=0;
        while(!stopped){
            long token=begin();
            ScheduledFuture<?> deadline=timer.schedule(()->expire(token),5,TimeUnit.SECONDS);
            long start;
            DriveStream.Frame frame;
            try{
                if(feed==null){
                    feed=DriveStream.readHeader(in,data);
                    record("drive","",feed.id,feed.extended?"GT/6":"GT/5",data.bitmap());
                    attempt.success(feed.extended?"Phone V6 connected":"Phone V5 ready");
                }
                start=SystemClock.elapsedRealtime();
                out.writeInt(++packet);out.writeByte(data.requested.getAndSet(-1)+1);out.flush();
                frame=new DriveStream.Frame(in,packet,feed.extended);
            }finally{
                deadline.cancel(false);
                if(finish(token))throw new IOException("Phone stream timeout");
            }
            long now=SystemClock.elapsedRealtime(),rtt=now-start;
            if(stopped)break;
            validSamples+=feed.apply(frame,now,rtt,(event,detail)->{
                if(event.equals("dct")){record("dct","TCM",detail,"ms / current / next / rpm / C1 / C2 / F1 / F2","phone relay");return;}
                String[] fields=detail.split(";");
                String channel=Integer.toHexString(Integer.parseInt(fields[1])).toUpperCase(Locale.US);
                record(event,channel,fields[2],"seq "+fields[0],(event.equals("timing_hold")?"backstep_ms "+fields[2]+" / ":"")+"age_max_ms "+fields[3]);
            });
            data.timing((feed.extended?"V6":"V5")+"   RTT "+rtt+" ms   |   RPM age <= "+data.age(12,now)+" ms   |   frame "+packet);
            if(packet%10==1||rtt>=350)record("stream",""+packet,""+rtt,"rtt_ms","phone_ms "+frame.phoneNow+" request_ms "+start+" received_ms "+now);
            boolean active=data.get(12,now)!=null||data.get(13,now)!=null||data.get(11,now)!=null;
            String label=active?"LIVE | "+data.relayLabel(now):"WAITING | Stale phone data";
            if(active!=live||!label.equals(lastLabel)){live=active;lastLabel=label;status(label);}
            if(feed.extended&&!lastTcm.equals(data.dctState)){
                lastTcm=data.dctState;record("dct_status","",lastTcm,"","");}
            if(rtt<65)Thread.sleep(65-rtt);
        }
    }

    private synchronized void finishParkedRun() {
        if (stopped || timer.isShutdown()) return;
        reachedLimit = true;
        close();
    }
    private synchronized BluetoothSocket createSocket()throws IOException{if(stopped)throw new IOException("Disconnected");socket=device.createRfcommSocketToServiceRecord(attempt.serviceId());return socket;}
    private synchronized long begin(){timedOut=false;return ++operation;}
    private synchronized void expire(long token){if(operation==token){timedOut=true;closeSocket();}}
    private synchronized boolean finish(long token){if(operation!=token)return false;operation++;return timedOut;}
    /** True when this app's own deadline closed the socket for the operation that just failed. */
    private synchronized boolean deadlineFired(long token){return operation==token&&timedOut;}
    /** Adapter text only, shortened and made printable. Shows what arrived before a read failed. */
    static String printable(CharSequence text) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < text.length() && i < 24; i++) {
            char c = text.charAt(i);
            if (c == '\r') s.append("\\r");
            else if (c == '\n') s.append("\\n");
            else s.append(c >= 0x20 && c < 0x7F && c != '"' ? c : '?');
        }
        return text.length() > 24 ? s.append("...").toString() : s.toString();
    }
    private BluetoothSocket openSocket() throws IOException {
        attempt.socketOpening();
        BluetoothSocket connection = createSocket();
        long token = begin();
        int deadlineMs = attempt.socketOnly() ? 30000 : 14000;
        ScheduledFuture<?> deadline = timer.schedule(() -> expire(token),deadlineMs,TimeUnit.MILLISECONDS);
        try { connection.connect(); }
        catch (IOException e) {
            attempt.observe("socket_error",e.getClass().getSimpleName());
            attempt.failure(SystemClock.elapsedRealtime(), stopped || deadlineFired(token), true);
            throw new IOException(attempt.relay() ? "Wait for Ready on your phone, then tap RELAY"
                    : "Bluetooth serial failed. Check pairing / adapter",e);
        } finally {
            boolean expired = finish(token);
            deadline.cancel(false);
            if(expired) throw new IOException("Bluetooth serial timeout (" + (deadlineMs / 1000) + " s)");
        }
        return connection;
    }
    private String request(InputStream in,OutputStream out,String command,int timeout) throws IOException {
        if (stopped) throw new IOException("Disconnected");
        if (!Obd.allowed(command)) throw new IOException("Blocked command");
        long token = begin();
        ScheduledFuture<?> deadline = timer.schedule(() -> expire(token),timeout,TimeUnit.MILLISECONDS);
        String stage = "write";
        StringBuilder reply = new StringBuilder();
        long start = SystemClock.elapsedRealtime();
        try {
            out.write((command+"\r").getBytes(StandardCharsets.US_ASCII));
            stage = "flush";
            out.flush();
            stage = "read";
            while (reply.length() < 4096) {
                int x = in.read();
                if (x < 0) throw new EOFException();
                if (x == '>') return reply.toString();
                reply.append((char)x);
            }
            stage = "limit";
            throw new IOException("Reply too long");
        } catch (IOException e) {
            long failed = SystemClock.elapsedRealtime();
            boolean watchdog = deadlineFired(token);
            attempt.observe("io_error",command + " " + stage + " " + e.getClass().getSimpleName()
                    + " bytes=" + reply.length() + " ms=" + (failed-start)
                    + " localStop=" + stopped + " watchdog=" + watchdog + " partial=" + printable(reply));
            // A stop, this app's reply deadline or an oversized reply is local. Anything else is a lost link.
            attempt.failure(failed, stopped || watchdog || "limit".equals(stage), false);
            throw new IOException("Adapter link ended during "+command,e);
        } finally {
            boolean expired = finish(token);
            deadline.cancel(false);
            if (expired) throw new IOException("Adapter timeout: "+command+" ("+timeout+" ms)");
        }
    }
    private synchronized void closeSocket(){if(socket!=null){try{socket.close();}catch(IOException ignored){}socket=null;}}
    @Override public void close(){stopped=true;closeSocket();}
}
