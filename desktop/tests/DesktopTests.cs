using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Collections.Concurrent;
using System.IO;
using System.Threading;

namespace RmControl {
    static class DesktopTests {
        static void Check(bool value,string message){if(!value)throw new Exception(message);}
        static void Wait(Func<bool> condition,int ms,string message){var watch=Stopwatch.StartNew();while(!condition()&&watch.ElapsedMilliseconds<ms)Thread.Sleep(5);Check(condition(),message);}
        static void Basic(){
            byte[] frame=Wire.Frame('H',0x12345678,0);
            Check(frame.Length==18&&Wire.Valid(frame,0x12345678),"frame envelope");
            Check(System.Text.Encoding.ASCII.GetString(frame)=="~B5H123456780009D\n","CRC fixture");
            var parser=new FrameReader();byte[] answer=null;
            foreach(byte b in new byte[]{1,2,3,126,66})Check(parser.Push(b)==null,"partial accepted");
            foreach(byte b in frame){var f=parser.Push(b);if(f!=null)answer=f;}
            Check(answer!=null&&Wire.Valid(answer,0x12345678),"resync");
            frame[16]^=1;Check(!Wire.Valid(frame,0x12345678),"bad CRC");
            var input=new InputState();input.Set('W',true);var demand=input.Demand();
            Check(demand[0]==300&&demand[1]==0&&demand[2]==0,"default 30 percent");
            input.Set('D',true);input.Set('E',true);demand=input.Demand();
            Check(Math.Abs(demand[0])+Math.Abs(demand[1])+Math.Abs(demand[2])<=300,"combined speed limit");
            input.Speed=0;demand=input.Demand();Check(demand[0]==0&&demand[1]==0&&demand[2]==0,"zero output");
            input.Clear();Check(input.Neutral,"clear input");
            Check(!input.CanArm(key=>key=='W'),"physically held W allowed arm after logical clear");
            Check(input.CanArm(key=>false),"all physically released should allow arm");
            for(int speed=0;speed<=100;speed++){
                input.Speed=speed;input.Set('W',true);input.Set('D',true);input.Set('E',true);
                demand=input.Demand();int packed=Wire.Stick(demand[0],demand[1]);
                int x=(((packed>>6)&63)-31)*1000/31,y=((packed&63)-31)*1000/31;
                Check(Math.Abs(x)+Math.Abs(y)+Math.Abs(demand[2])<=speed*10,"wire ceiling");input.Clear();
            }
            Console.WriteLine("PASS: protocol CRC/parser, keyboard axes, speed ceiling and zero input");
        }
        static void Reply(VehicleSession s,Request r,char op,int value,long now){foreach(byte b in Wire.Frame(op,0x12345678,value))s.Feed(b,now);}
        static VehicleSession Handshake(){
            var s=new VehicleSession(0x12345678);s.Beat(0);var h=s.Next(0);Check(h!=null&&h.Op=='H',"hello");Reply(s,h,'L',h.Value,1);
            var capability=s.Next(2);Check(capability.Op=='Q'&&capability.Value==8,"capability");Reply(s,capability,'c',0x132,3);
            var wiring=s.Next(4);Check(wiring.Op=='Q'&&wiring.Value==9,"wiring query");Reply(s,wiring,'q',1,4);
            Check(s.Snapshot().Ready&&s.Snapshot().ServoWiring==1,"H1/H3 wiring confirmed");return s;
        }
        static void StateMachine(){
            var s=Handshake();s.Beat(4);s.Arm();var a=s.Next(5);Check(a.Op=='A',"arm");Reply(s,a,'R',a.Value,6);
            s.Drive(300,0,200);var first=s.Next(7);Check(first.Op=='Z',"rotation initial");Reply(s,first,'z',first.Value,8);
            var second=s.Next(9);Check(second.Op=='V',"translation follows rotation");Reply(s,second,'v',second.Value,10);
            for(int t=100;t<=500;t+=100){s.Beat(t);var r=s.Next(t);Check(r!=null&&r.Op=='V',"analog heartbeat");Reply(s,r,'v',r.Value,t+1);}
            s.Drive(0,0,0);var stopZ=s.Next(510);Check(stopZ.Op=='Z'&&stopZ.Value==1000,"release rotation");Reply(s,stopZ,'z',1000,511);
            var stopV=s.Next(512);Check(stopV.Op=='V'&&stopV.Value==Wire.Stick(0,0),"release vector");Reply(s,stopV,'v',stopV.Value,513);
            s.Aim(1200,1000);var aim=s.Next(560);Check(aim.Op=='Y',"aim");s.Aim(1400,1100);s.Stop();Reply(s,aim,'y',1200,561);
            var halt=s.Next(562);Check(halt.Op=='S',"emergency");Reply(s,halt,'L',halt.Value,563);
            Check(!s.Snapshot().Armed&&!s.Snapshot().StopPending&&s.Snapshot().Yaw==1200&&s.Snapshot().Pitch==900,"late aim stop reconciliation");
            s.Command('F',1);Check(s.Next(564)==null,"locked fire");
            s.Beat(600);s.Arm();var arm=s.Next(600);Reply(s,arm,'R',arm.Value,601);
            s.Command('F',1);var fire=s.Next(606);Check(fire.Op=='F',"fire");var recovery=s.Next(900);
            Check(recovery!=null&&recovery.Op=='H'&&!s.Snapshot().Ended&&!s.Snapshot().Armed,"timeout must lock and recover without retrying fire");
            var stall=Handshake();stall.Beat(0);stall.Arm();var ar=stall.Next(10);Reply(stall,ar,'R',ar.Value,11);
            var panic=stall.Next(240);Check(panic.Op=='S'&&!stall.Snapshot().Armed,"UI heartbeat stall");
            var center=Handshake();center.Command('X',0);var home=center.Next(50);Check(home.Op=='X',"home request");
            center.Aim(960,1020);Reply(center,home,'x',0,51);Check(center.Snapshot().Yaw==960&&center.Snapshot().Pitch==1020,"home ACK erased newer mouse aim");
            var stopHome=Handshake();stopHome.Aim(1200,900);var priorAim=stopHome.Next(50);Reply(stopHome,priorAim,'y',1200,51);
            stopHome.Command('X',0);var hx=stopHome.Next(96);if(hx.Op=='M'){Reply(stopHome,hx,'L',hx.Value,97);hx=stopHome.Next(98);}
            Check(hx.Op=='X',"home with prior target");stopHome.Stop();Reply(stopHome,hx,'x',0,99);
            var sx=stopHome.Next(100);Reply(stopHome,sx,'L',sx.Value,101);
            var after=stopHome.Next(200);Check(after.Op=='M'&&stopHome.Snapshot().Yaw==900,"late home ACK restarted pre-stop target");
            Console.WriteLine("PASS: capability, analog hold/release, stop race, refused locked fire, no retry and stalled UI stop");
        }
        static void Demo(){using(var connection=new Connection(()=>new DemoTransport())){
            Wait(()=>connection.Session.Snapshot().Ready,1500,"demo handshake");connection.Beat();connection.Session.Arm();
            Wait(()=>connection.Session.Snapshot().Armed,1000,"demo arm");connection.Session.Drive(300,0,0);
            for(int i=0;i<15;i++){connection.Beat();Thread.Sleep(30);}Check(!connection.Session.Snapshot().Ended,"demo keepalive");
            connection.Session.Stop();Wait(()=>!connection.Session.Snapshot().StopPending,1000,"demo lock");
        }Console.WriteLine("PASS: actual background connection / demo transport");}
        sealed class PeerTransport : ITransport {
            readonly Process process;readonly ConcurrentQueue<byte> incoming=new ConcurrentQueue<byte>();readonly Thread reader;
            readonly object sync=new object();readonly List<byte[]> requests=new List<byte[]>();volatile bool closed,eof;
            public PeerTransport(string exe,string mode){
                process=new Process{StartInfo=new ProcessStartInfo(exe,mode){UseShellExecute=false,RedirectStandardInput=true,RedirectStandardOutput=true,CreateNoWindow=true}};
                process.Start();reader=new Thread(delegate(){try{int b;while((b=process.StandardOutput.BaseStream.ReadByte())>=0)incoming.Enqueue((byte)b);}catch{}finally{eof=true;}}){IsBackground=true};reader.Start();
            }
            public int Read(byte[] bytes){int n=0;byte b;while(n<bytes.Length&&incoming.TryDequeue(out b))bytes[n++]=b;if(n==0&&eof&&!closed)throw new EndOfStreamException();return n;}
            public void Write(byte[] bytes){lock(sync)requests.Add((byte[])bytes.Clone());process.StandardInput.BaseStream.Write(bytes,0,bytes.Length);process.StandardInput.BaseStream.Flush();}
            public int Count(char op){lock(sync){int n=0;foreach(var f in requests)if(f[3]==op)n++;return n;}}
            public int Last(char op){lock(sync){for(int i=requests.Count-1;i>=0;i--)if(requests[i][3]==op)return Wire.Value(requests[i]);return -1;}}
            public void Dispose(){closed=true;try{process.StandardInput.Close();if(!process.WaitForExit(150))process.Kill();}catch{}process.Dispose();}
        }
        sealed class Fixture : IDisposable {
            public readonly PeerTransport Peer;public readonly Connection Connection;public readonly Timer Heartbeat;
            public Fixture(string exe,string mode){Peer=new PeerTransport(exe,mode);Connection=new Connection(()=>Peer);Heartbeat=new Timer(delegate{Connection.Beat();},null,0,40);}
            public void Dispose(){Heartbeat.Dispose();Connection.Dispose();}
        }
        static void RealC(string exe,string mode){using(var f=new Fixture(exe,mode)){
            var c=f.Connection;var s=c.Session;Wait(()=>s.Snapshot().Ready,2500,"C handshake/capability");
            Wait(()=>f.Peer.Count('M')>=25,5000,"C idle keepalive");s.Arm();Wait(()=>s.Snapshot().Armed,1500,"C unlock");
            s.Drive(300,0,0);Wait(()=>f.Peer.Count('V')>=12,3000,"C analog keepalive");
            int baseCount=f.Peer.Count('M');s.Aim(1200,1100);Wait(()=>f.Peer.Count('Y')>0&&f.Peer.Count('P')>0,2000,"C gimbal");
            s.Drive(0,0,-400);Wait(()=>f.Peer.Last('Z')==600&&f.Peer.Last('V')==Wire.Stick(0,0),1500,"C rotation clears translation");
            s.Drive(0,0,0);Wait(()=>f.Peer.Last('Z')==1000&&f.Peer.Last('V')==Wire.Stick(0,0),1500,"C release");
            Check(f.Peer.Count('M')==baseCount,"M overwrote analog drive");
            s.Command('F',1);Wait(()=>f.Peer.Count('F')==1,1500,"C trigger");
            s.Stop();Wait(()=>!s.Snapshot().StopPending&&!s.Snapshot().Armed,1500,"C emergency confirmation");
            s.Command('F',1);Thread.Sleep(100);Check(f.Peer.Count('F')==1,"C locked trigger");
            s.Arm();Wait(()=>s.Snapshot().Armed,1500,"C rearm");Thread.Sleep(180);Check(f.Peer.Last('V')==Wire.Stick(0,0),"C old demand resumed");
            f.Heartbeat.Dispose();Wait(()=>!s.Snapshot().Armed,1200,"C UI heartbeat stale lock");
            Check(!s.Snapshot().Ended,"C unexpected disconnect: "+s.Snapshot().Status);
        }Console.WriteLine("PASS: real C peer ("+mode+"), keepalive, movement, gimbal, trigger, stop and UI stall");}
        static void FailureC(string exe){
            using(var f=new Fixture(exe,"drop-fire")){
                Wait(()=>f.Connection.Session.Snapshot().Ready,2000,"dropfire capability");f.Connection.Session.Arm();
                Wait(()=>f.Connection.Session.Snapshot().Armed,1500,"dropfire arm");f.Connection.Session.Command('F',1);
                Wait(()=>f.Peer.Count('H')>=2,1500,"dropped fire reply should re-handshake");
                Wait(()=>f.Connection.Session.Snapshot().Ready&&!f.Connection.Session.Snapshot().Armed,1500,"trigger recovery not locked");
                Check(f.Peer.Count('F')==1&&!f.Connection.Session.Snapshot().Ended,"fire retransmitted or link closed");
            }
            using(var f=new Fixture(exe,"base-only")){
                Wait(()=>f.Connection.Session.Snapshot().Ended,2000,"unsupported firmware not rejected");
                Check(!f.Connection.Session.Snapshot().Ready&&f.Peer.Count('A')==0,"old firmware allowed arm");
            }
            Console.WriteLine("PASS: real C dropped trigger ACK is not retried; wrong firmware cannot arm");
        }
        static void RecoveryC(string exe){foreach(string mode in new[]{"drop-idle-once","drop-vector-once","late-vector-once","reset-vector-once"}){
            using(var f=new Fixture(exe,mode)){
                var s=f.Connection.Session;Wait(()=>s.Snapshot().Ready,2000,"initial capability: "+mode);
                if(mode!="drop-idle-once"){s.Arm();Wait(()=>s.Snapshot().Armed,1500,"initial arm");s.Drive(300,0,0);}
                Wait(()=>f.Peer.Count('H')>=2,2500,"transient loss did not re-handshake: "+mode);
                Wait(()=>s.Snapshot().Ready&&!s.Snapshot().Armed,2000,"recovery did not lock");
                int vectors=f.Peer.Count('V');Thread.Sleep(350);
                Check(f.Peer.Count('V')==vectors&&!s.Snapshot().Ended,"motion replay or disconnect");
                s.Arm();Wait(()=>s.Snapshot().Armed,1500,"manual rearm");Thread.Sleep(180);
                Check(f.Peer.Last('V')==Wire.Stick(0,0),"old keyboard demand resumed");
            }
        }Console.WriteLine("PASS: idle/drive ACK loss, late ACK and MCU reset recover locked without motion replay");}
        static void RecoveryLimitsC(string exe){
            foreach(string mode in new[]{"silent-after-drive","drop-all-idle"})using(var f=new Fixture(exe,mode)){
                var s=f.Connection.Session;Wait(()=>s.Snapshot().Ready,2000,"persistent capability");
                if(mode=="silent-after-drive"){s.Arm();Wait(()=>s.Snapshot().Armed,1500,"arm");s.Drive(300,0,0);}
                Wait(()=>s.Snapshot().Ended,5500,"persistent failure must end bounded recovery");
                Check(f.Peer.Count('H')<=4&&f.Peer.Count('V')<=1&&f.Peer.Count('F')==0,"unbounded recovery or movement replay");
            }
            using(var f=new Fixture(exe,"old-wiring")){
                var s=f.Connection.Session;Wait(()=>s.Snapshot().Ready,2000,"legacy optional wiring query");
                Wait(()=>f.Peer.Count('M')>=5,1500,"legacy idle heartbeat");
                Check(s.Snapshot().ServoWiring==0&&!s.Snapshot().Ended&&f.Peer.Count('H')==1,"legacy wiring guessed or reconnect loop");
            }
            Console.WriteLine("PASS: persistent silence/repeated loss are bounded; legacy wiring query falls back without guessing");
        }
        static int Main(string[] args){try{Basic();StateMachine();Demo();if(args.Length>0){RecoveryC(args[0]);RecoveryLimitsC(args[0]);RealC(args[0],"normal");RealC(args[0],"slow");FailureC(args[0]);}Console.WriteLine("All desktop tests passed");return 0;}catch(Exception e){Console.Error.WriteLine(e);return 1;}}
    }
}
