package org.rmbase.standalone;
import java.util.Arrays;
final class Wire {
    static final int SIZE=18;
    static byte hex(int n){return (byte)(n<10?48+n:55+n);}
    static byte[] message(char op,int session,int seq,int direction){
        byte[] f=new byte[SIZE]; f[0]=126; f[1]=66; f[2]=53; f[3]=(byte)op;
        for(int i=0;i<8;i++) f[11-i]=hex((session>>>(4*i))&15);
        f[12]=hex((seq>>>4)&15); f[13]=hex(seq&15); f[14]=hex(direction);
        int crc=0;
        for(int i=0;i<15;i++){crc^=f[i]&255;for(int j=0;j<8;j++)crc=((crc<<1)^((crc&128)!=0?7:0))&255;}
        f[15]=hex(crc>>>4);f[16]=hex(crc&15);f[17]=10;return f;
    }
    static boolean confirmed(byte[] response,int session,int seq,int dir,boolean armed){
        return Arrays.equals(response,message(armed?'R':'L',session,seq,dir));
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
