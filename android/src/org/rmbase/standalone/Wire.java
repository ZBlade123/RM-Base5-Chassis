package org.rmbase.standalone;
import java.util.Arrays;
final class Wire {
    static final int SIZE=18;
    static byte hex(int n){return (byte)(n<10?48+n:55+n);}
    static int hexValue(int c){
        if(c>='0'&&c<='9')return c-'0';
        if(c>='A'&&c<='F')return c-'A'+10;
        return -1;
    }
    static int crc(byte[] f,int count){
        int crc=0;
        for(int i=0;i<count;i++){crc^=f[i]&255;for(int j=0;j<8;j++)crc=((crc<<1)^((crc&128)!=0?7:0))&255;}
        return crc;
    }
    static byte[] message(char op,int session,int seq,int direction){
        byte[] f=new byte[SIZE]; f[0]=126; f[1]=66; f[2]=53; f[3]=(byte)op;
        for(int i=0;i<8;i++) f[11-i]=hex((session>>>(4*i))&15);
        f[12]=hex((seq>>>4)&15); f[13]=hex(seq&15); f[14]=hex(direction);
        int crc=crc(f,15);
        f[15]=hex(crc>>>4);f[16]=hex(crc&15);f[17]=10;return f;
    }
    static boolean confirmed(byte[] response,int session,int seq,int dir,boolean armed){
        return Arrays.equals(response,message(armed?'R':'L',session,seq,dir));
    }
    /** Vehicle-layer frame: the three hex digits carry a value, not seq+direction. */
    static byte[] ext(char op,int session,int value){
        byte[] f=new byte[SIZE]; f[0]=126; f[1]=66; f[2]=53; f[3]=(byte)op;
        for(int i=0;i<8;i++) f[11-i]=hex((session>>>(4*i))&15);
        f[12]=hex((value>>>8)&15); f[13]=hex((value>>>4)&15); f[14]=hex(value&15);
        int crc=crc(f,15);
        f[15]=hex(crc>>>4);f[16]=hex(crc&15);f[17]=10;return f;
    }
    /** Reply for an extension frame: same session, expected letter, any value. */
    static boolean extConfirmed(byte[] r,int session,char op){
        if(r.length!=SIZE||r[0]!=126||r[1]!=66||r[2]!=53||r[3]!=(byte)op||r[17]!=10)return false;
        int s=0;
        for(int i=4;i<=16;i++){int d=hexValue(r[i]);if(d<0)return false;}
        for(int i=4;i<12;i++) s=(s<<4)|hexValue(r[i]);
        if(s!=session)return false;
        return crc(r,15)==(hexValue(r[15])*16+hexValue(r[16]));
    }
    /** Any well-formed frame belonging to this session, whatever its letter. */
    static boolean valid(byte[] r,int session){
        if(r.length!=SIZE||r[0]!=126||r[1]!=66||r[2]!=53||r[17]!=10)return false;
        int s=0;
        for(int i=4;i<=16;i++){if(hexValue(r[i])<0)return false;}
        for(int i=4;i<12;i++) s=(s<<4)|hexValue(r[i]);
        if(s!=session)return false;
        return crc(r,15)==(hexValue(r[15])*16+hexValue(r[16]));
    }
    static int valueOf(byte[] r){
        return (hexValue(r[12])<<8)|(hexValue(r[13])<<4)|hexValue(r[14]);
    }
    /** Analog drive packing: 6 bits per axis, 31 = centred. */
    static int stick(int vx,int vy){
        // Quantise toward zero so the wire cannot round above a PWM speed ceiling.
        int xc=31+vx*31/1000;
        int yc=31+vy*31/1000;
        if(xc<0)xc=0; if(xc>63)xc=63;
        if(yc<0)yc=0; if(yc>63)yc=63;
        return (xc<<6)|yc;
    }
    static final class Reader {
        final byte[] data=new byte[SIZE]; int used;
        boolean push(int v){
            if(v==126){used=0;data[used++]=(byte)v;return false;}
            if(used==0)return false;
            data[used++]=(byte)v;
            if(used<SIZE&&v!=10)return false;
            boolean ok=used==SIZE&&v==10;used=0;return ok;
        }
    }
}
