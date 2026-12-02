package org.rmbase.linkcheck;

final class Probe {
    static final int SILENT=0, UNKNOWN=1, ONE_WAY=2, VERIFIED=3, STALE=4;
    private int token, kind, value, used;
    private long bytes, lastPeer=-1, lastWrite=-1;
    private boolean verified;
    Probe(int token) { this.token=token & 255; }
    private static int check(int kind,int val) { return 0x90 | ((kind^(val>>4)^val)&15); }
    synchronized void feed(int b,long now) {
        bytes++;
        if(b==0xF1 || b==0xF3) { kind=b; used=1; return; }
        if((used==1 || used==2) && (b&0xF0)==0x80) {
            value=used==1 ? (b&15)<<4 : value|(b&15); used++; return;
        }
        boolean valid=used==3 && b==check(kind,value); used=0;
        if(!valid) return;
        if(kind==0xF1 && value==0x83) {
            if(lastPeer>=0 && now-lastPeer>=3000) { verified=false; lastWrite=-1; token=(token+1)&255; }
            lastPeer=now;
        } else if(kind==0xF3 && value==token && lastWrite>=0 && now-lastPeer<3000) {
            verified=true; lastPeer=now;
        }
    }
    synchronized int phase(long now) {
        if(lastPeer<0) return bytes==0 ? SILENT : UNKNOWN;
        if(now-lastPeer>=3000) return STALE;
        return verified ? VERIFIED : ONE_WAY;
    }
    synchronized byte[] poll(long now) {
        if(phase(now)!=ONE_WAY || (lastWrite>=0 && now-lastWrite<1500)) return null;
        lastWrite=now;
        return new byte[]{(byte)0xF2,(byte)(0x80|(token>>4)),(byte)(0x80|(token&15)),(byte)check(0xF2,token)};
    }
    synchronized long bytes() { return bytes; }
}
