package org.rmbase.standalone;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class Interop {
    static final int SESSION=0xCA118840;
    static final int[][] W={{0,0,0,0},{300,300,300,300},{-300,-300,-300,-300},
        {-300,300,-300,300},{300,-300,300,-300},{-300,-300,300,300},{300,300,-300,-300}};
    static Process child; static PrintWriter writer; static BufferedReader reader; static int checks;
    static void check(boolean condition,String msg){if(!condition)throw new AssertionError(msg);checks++;}
    static String raw(long t,String frame,boolean armed,int d)throws Exception{
        writer.print(t+" "+frame+"\n");writer.flush(); String line=reader.readLine();
        if(line==null)throw new EOFException("host process exited");String[] p=line.split(" ");
        check(Integer.parseInt(p[0])==(armed?1:0)&&Integer.parseInt(p[1])==d,"state at "+t+": "+line);
        for(int i=0;i<4;i++)check(Integer.parseInt(p[2+i])==W[d][i],"wheel "+i+" direction "+d);
        return p[6];
    }
    static String line(byte[] f){return new String(f,0,f.length-1,StandardCharsets.US_ASCII);}
    static void exchange(long t,char op,int s,int seq,int d,boolean armed,int expected,boolean ack)throws Exception{
        String reply=raw(t,line(Wire.message(op,s,seq,d)),armed,expected);
        if(!ack){check(reply.equals("-"),"invalid frame accepted");return;}
        Wire.Reader parser=new Wire.Reader();byte[] data=(reply+"\n").getBytes(StandardCharsets.US_ASCII);
        check(data.length==18,"reply length");for(int i=0;i<data.length;i++)check(parser.push(data[i])==(i==17),"fragment boundary");
        check(Wire.confirmed(parser.data,s,seq,expected,armed),"mobile rejected C reply");
        check(!Wire.confirmed(parser.data,s+1,seq,expected,armed),"stale session accepted");
        data[16]^=1;check(!Wire.confirmed(data,s,seq,expected,armed),"corrupt reply accepted");
    }
    public static void main(String[] args)throws Exception{
        child=new ProcessBuilder(args[0]).start(); writer=new PrintWriter(new OutputStreamWriter(child.getOutputStream(),StandardCharsets.US_ASCII)); reader=new BufferedReader(new InputStreamReader(child.getInputStream(),StandardCharsets.US_ASCII));
        try{
            exchange(0,'M',SESSION,0,1,false,0,false);
            exchange(1,'H',SESSION,252,0,false,0,true);
            exchange(2,'M',SESSION,253,1,false,0,false);
            exchange(3,'A',SESSION,253,0,true,0,true);
            for(int d=1;d<=6;d++)exchange(10+d*30,'M',SESSION,253+d,d,true,d,true);
            exchange(200,'M',SESSION,259,1,true,6,false);
            exchange(201,'M',SESSION+1,260,1,true,6,false);
            byte[] bad=Wire.message('M',SESSION,260,1);bad[15]^=1;check(raw(202,line(bad),true,6).equals("-"),"bad CRC");
            exchange(203,'M',SESSION,260,0,true,0,true);
            exchange(204,'S',SESSION,261,0,false,0,true);
            exchange(205,'M',SESSION,262,3,false,0,false);
            exchange(206,'A',SESSION,262,0,true,0,true);
            exchange(207,'M',SESSION,263,2,true,2,true);
            check(raw(556,"!",true,2).equals("-"),"premature timeout");
            check(raw(557,"!",false,0).equals("-"),"no watchdog stop");
            exchange(558,'A',SESSION,264,0,false,0,false);
            exchange(0xffffff00L,'H',SESSION+2,41,0,false,0,true);
            exchange(0xffffff01L,'A',SESSION+2,42,0,true,0,true);
            exchange(0xffffff02L,'M',SESSION+2,43,1,true,1,true);
            check(raw(95,"!",true,1).equals("-"),"wrap early");check(raw(96,"!",false,0).equals("-"),"wrap timeout");
            String partial=line(Wire.message('A',SESSION,1,0)).substring(0,8);
            check(raw(100,partial,false,0).equals("-"),"partial frame");
            String hello=line(Wire.message('H',SESSION,6,0));check(!raw(101,"noise"+partial+hello,false,0).equals("-"),"frame resync");
            for(char op:new char[]{'F','G','P','V','X'})exchange(102,op,SESSION,7,0,false,0,false);
            writer.close();check(child.waitFor()==0,"host failure");System.out.println("PASS: "+checks+" assertions; C firmware / Java app handshake, directions, latch, timeout and framing");
        }finally{child.destroy();}
    }
}
