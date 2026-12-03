package org.rmbase.standalone;

import java.io.*;

final class ReplyInputTest {
    private static void check(boolean condition, String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args) throws Exception {
        int session=0x13572468; PipedInputStream pipe=new PipedInputStream();
        try(PipedOutputStream writer=new PipedOutputStream(pipe)) {
            InputStream opaque=new FilterInputStream(pipe){@Override public int available(){return 0;}};
            ReplyInput input=new ReplyInput(opaque,session);
            input.expect(3,0,false); Thread worker=new Thread(input);worker.setDaemon(true);worker.start();
            check(!input.await(30) && input.bytes()==0,"silence must not verify");
            writer.write(Wire.message('L',session+1,3,0));writer.flush();
            byte[] answer=Wire.message('L',session,3,0);
            writer.write(answer,0,7);writer.flush();check(!input.await(30),"partial or other session accepted");
            writer.write(answer,7,answer.length-7);writer.flush();
            check(input.await(1500) && input.bytes()==36,"blocking read missed delayed split reply");
            input.expect(4,0,false);writer.write(answer);writer.flush();check(!input.await(30),"stale sequence accepted");
            input.session(session+2);input.expect(0,0,false);
            writer.write(Wire.message('L',session,0,0));writer.flush();
            check(!input.await(30),"old-session hello accepted after recovery");
            writer.write(Wire.message('L',session+2,0,0));writer.flush();
            check(input.await(1500),"new-session hello not accepted");
            writer.close();worker.join(1500);check(!worker.isAlive(),"reader did not finish on EOF");
            try{input.await(50);throw new AssertionError("EOF reported as timeout");}catch(EOFException expected){}
            input.cancel();check(!input.await(50),"canceled reader did not wake");
            System.out.println("PASS: zero-available stream, silence, delayed fragments, wrong session, old sequence, EOF and cancellation");
        }
    }
}
