using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Ports;
using System.Security.Cryptography;
using System.Text.RegularExpressions;
using System.Threading;

namespace RmControl {
    public interface ITransport : IDisposable {
        int Read(byte[] bytes);
        void Write(byte[] bytes);
    }
    public sealed class SerialTransport : ITransport {
        readonly SerialPort port;
        public SerialTransport(string name){
            if(!Regex.IsMatch(name??"","^COM[0-9]+$",RegexOptions.IgnoreCase))throw new ArgumentException("请选择有效串口");
            port=new SerialPort(name,9600,Parity.None,8,StopBits.One){ReadTimeout=5,WriteTimeout=150,DtrEnable=false,RtsEnable=false,Handshake=Handshake.None};
            try{port.Open();}catch{port.Dispose();throw;}
        }
        public int Read(byte[] bytes){try{return port.Read(bytes,0,bytes.Length);}catch(TimeoutException){return 0;}}
        public void Write(byte[] bytes){port.Write(bytes,0,bytes.Length);}
        public void Dispose(){port.Dispose();}
    }
    public sealed class Connection : IDisposable {
        readonly Func<ITransport> factory;
        readonly Thread worker;
        readonly Stopwatch time=Stopwatch.StartNew();
        volatile bool cancelled;
        ITransport transport;
        public readonly VehicleSession Session;
        public long Now{get{return time.ElapsedMilliseconds;}}
        public Connection(Func<ITransport> factory){
            this.factory=factory;byte[] random=new byte[4];using(var rng=RandomNumberGenerator.Create())rng.GetBytes(random);
            uint id=BitConverter.ToUInt32(random,0);Session=new VehicleSession(id==0?1:id);
            worker=new Thread(Run){IsBackground=true,Name="rm-desktop-spp"};worker.Start();
        }
        void Run(){
            try{
                ITransport channel=factory();Interlocked.Exchange(ref transport,channel);
                if(cancelled){channel.Dispose();return;}
                byte[] bytes=new byte[128];
                while(!cancelled&&!Session.Snapshot().Ended){
                    Request request=Session.Next(Now);if(request!=null)channel.Write(request.Bytes);
                    int count=channel.Read(bytes);for(int i=0;i<count;i++)Session.Feed(bytes[i],Now);
                    if(count==0)Thread.Sleep(1);
                }
            }catch(Exception e){if(!cancelled)Session.Fail("连接已结束："+e.Message);}
            finally{var old=Interlocked.Exchange(ref transport,null);if(old!=null)try{old.Dispose();}catch{};}
        }
        public void Beat(){Session.Beat(Now);}
        public void Dispose(){
            cancelled=true;Session.Stop();
            var channel=Interlocked.Exchange(ref transport,null);if(channel!=null)try{channel.Dispose();}catch{}
        }
    }
    /// <summary>In-memory demonstration only. No sockets, serial, telemetry or persistent settings.</summary>
    public sealed class DemoTransport : ITransport {
        readonly Queue<byte> bytes=new Queue<byte>();
        uint session;int sequence,yaw=900,pitch=900,count;bool armed,disposed;
        long coolingUntil;
        readonly Stopwatch clock=Stopwatch.StartNew();
        public int Read(byte[] output){lock(bytes){if(disposed)throw new ObjectDisposedException("demo");int n=0;while(bytes.Count>0&&n<output.Length)output[n++]=bytes.Dequeue();return n;}}
        public void Write(byte[] f){lock(bytes){
            if(disposed)throw new ObjectDisposedException("demo");
            if(f.Length!=18)return;
            uint id=0;for(int i=4;i<12;i++){int d=Wire.Digit(f[i]);if(d<0)return;id=(id<<4)|(uint)d;}
            if(!Wire.Valid(f,id))return;char op=(char)f[3],reply='\0';int v=Wire.Value(f),result=v;
            if(op=='H'&&(v&15)==0){session=id;sequence=v>>4;armed=false;reply='L';}
            else if(id!=session||session==0)return;
            else if(op=='A'||op=='M'||op=='S'){
                if((v>>4)!=((sequence+1)&255))return;
                if(op=='A'){if((v&15)!=0||armed)return;armed=true;}
                if(op=='S'){if((v&15)!=0)return;armed=false;}
                if(op=='M'&&((v&15)>6||((v&15)!=0&&!armed)))return;
                sequence=v>>4;reply=armed?'R':'L';
            }else if(op=='Q'){
                if(v==8){reply='c';result=0x132;}
                if(v==1){reply='j';result=yaw;}if(v==2){reply='k';result=pitch;}
                if(v==3){reply='l';result=(clock.ElapsedMilliseconds<coolingUntil?256:0)|(count&255);}
            }else if(op=='V'||op=='Z'){reply=armed?Char.ToLowerInvariant(op):'l';result=armed?v:0;}
            else if(op=='Y'){yaw=Math.Max(0,Math.Min(1800,v));reply='y';result=yaw;}
            else if(op=='P'){pitch=Math.Max(200,Math.Min(1600,v));reply='p';result=pitch;}
            else if(op=='X'&&v==0){yaw=pitch=900;reply='x';result=0;}
            else if(op=='F'&&v>=0&&v<=2){reply='f';result=armed&&clock.ElapsedMilliseconds>=coolingUntil?(v==2?3:v):0;if(result>0){count+=result;coolingUntil=clock.ElapsedMilliseconds+500;}}
            if(reply=='\0')return;foreach(byte b in Wire.Frame(reply,session,result))bytes.Enqueue(b);
        }}
        public void Dispose(){lock(bytes)disposed=true;}
    }
}
