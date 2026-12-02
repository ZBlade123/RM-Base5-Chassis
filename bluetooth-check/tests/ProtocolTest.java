package org.rmbase.linkcheck;

import java.io.*;
import java.util.Arrays;

public final class ProtocolTest {
    static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
    static byte[] read(InputStream in) throws IOException {
        byte[] frame = new byte[4]; new DataInputStream(in).readFully(frame); return frame;
    }
    public static void main(String[] args) throws Exception {
        Process host = new ProcessBuilder(args[0]).start();
        try {
            InputStream from = host.getInputStream(); OutputStream to = host.getOutputStream();
            byte[] beacon = read(from);
            check(Arrays.equals(beacon,new byte[]{(byte)241,(byte)136,(byte)131,(byte)154}),"firmware signature");
            Probe app = new Probe(0x45);
            check(app.poll(6000)==null && app.phase(6000)==Probe.SILENT,"no writes on silence");
            for(int b:new int[]{0,126,66,53,241,136,131,153,243,132,133,146}) app.feed(b,6100);
            check(app.poll(6100)==null && app.phase(6100)==Probe.UNKNOWN,"noise, bad checksum and unsolicited replies");
            for(byte b:beacon) app.feed(b & 255,6200);
            byte[] request=app.poll(6200);
            check(Arrays.equals(request,new byte[]{(byte)242,(byte)132,(byte)133,(byte)147}),"first probe after beacon");
            check(app.poll(6250)==null && app.phase(6250)==Probe.ONE_WAY,"no false verification");
            check(Arrays.equals(request,app.poll(7700)),"lost request retried");
            for(int b:new int[]{243,132,134,145}) app.feed(b,7701);
            check(app.phase(7701)==Probe.ONE_WAY,"another session ignored");
            to.write(new byte[]{1,2,(byte)242,(byte)132,(byte)133,(byte)150});
            to.write(request); to.flush(); byte[] reply=read(from);
            check(Arrays.equals(reply,new byte[]{(byte)243,(byte)132,(byte)133,(byte)146}),"firmware reply");
            for(byte b:reply) app.feed(b & 255,7800);
            check(app.phase(7800)==Probe.VERIFIED && app.poll(7800)==null,"bidirectional handshake");
            check(app.phase(14000)==Probe.STALE && app.poll(14000)==null,"stale peer not presented as live");
            for(byte b:beacon) app.feed(b & 255,14001);
            check(app.phase(14001)==Probe.ONE_WAY && app.poll(14001)!=null,"fresh handshake after silence");
            to.close(); check(host.waitFor()==0 && from.read()==-1,"no extra traffic");
        } finally { host.destroy(); }
        System.out.println("PASS: real C/Java handshake, silence, noise, corruption, stale/wrong replies, retry and recovery");
    }
}
