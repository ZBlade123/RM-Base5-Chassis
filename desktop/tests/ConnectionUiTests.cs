using System;
using System.Diagnostics;
using System.Reflection;
using System.Threading;

namespace RmControl
{
    static class ConnectionUiTests
    {
        sealed class InterruptedTransport : ITransport
        {
            readonly DemoTransport inner = new DemoTransport();
            public volatile bool DropVector, HoldHello;
            public int Vectors;

            public int Read(byte[] bytes) { return inner.Read(bytes); }
            public void Write(byte[] bytes)
            {
                if (bytes[3] == 'H' && HoldHello) return;
                inner.Write(bytes);
                if (bytes[3] == 'V')
                {
                    Interlocked.Increment(ref Vectors);
                    if (DropVector)
                    {
                        DropVector = false;
                        inner.Read(new byte[128]);
                    }
                }
            }
            public void Dispose() { inner.Dispose(); }
        }

        static void Check(bool value, string message)
        {
            if (!value) throw new Exception(message);
        }

        static void Wait(Func<bool> condition, Action tick, int timeout, string message)
        {
            var watch = Stopwatch.StartNew();
            do
            {
                tick();
                if (condition()) return;
                Thread.Sleep(5);
            } while (watch.ElapsedMilliseconds < timeout);
            throw new Exception(message);
        }

        [STAThread]
        static int Main()
        {
            try
            {
                var transport = new InterruptedTransport();
                using (var form = new MainForm(false))
                using (var connection = new Connection(() => transport))
                {
                    var flags = BindingFlags.Instance | BindingFlags.NonPublic;
                    typeof(MainForm).GetField("connection", flags).SetValue(form, connection);
                    var refresh = typeof(MainForm).GetMethod("Tick", flags);
                    Action tick = () => refresh.Invoke(form, new object[] { null, EventArgs.Empty });
                    var session = connection.Session;
                    Wait(() => session.Snapshot().Ready, tick, 2000, "UI initial handshake");
                    Wait(() => connection.Now >= 12020, tick, 14000, "age established connection past initial deadline");
                    session.Arm();
                    Wait(() => session.Snapshot().Armed, tick, 1500, "UI initial unlock");
                    transport.HoldHello = transport.DropVector = true;
                    session.Drive(300, 0, 0);
                    Wait(() => !session.Snapshot().Ready || session.Snapshot().Ended, tick, 1500, "enter recovery");
                    var recovering = session.Snapshot();
                    Check(!recovering.Ended, "UI incorrectly ended an established connection during recovery: " + recovering.Status);
                    Check(!recovering.Armed, "recovery must lock driving");
                    transport.HoldHello = false;
                    Wait(() => session.Snapshot().Ready || session.Snapshot().Ended, tick, 2000, "recovery handshake");
                    Check(session.Snapshot().Ready && !session.Snapshot().Ended && !session.Snapshot().Armed, "UI recovery must finish locked on the same channel");
                    int vectors = transport.Vectors;
                    var quiet = Stopwatch.StartNew();
                    Wait(() => quiet.ElapsedMilliseconds >= 350, tick, 700, "locked keepalive");
                    Check(transport.Vectors == vectors, "recovery replayed the old drive command");
                }
                Console.WriteLine("PASS: actual UI preserves recovery after 12 seconds, stays locked and does not replay motion");
                return 0;
            }
            catch (Exception e) { Console.Error.WriteLine(e); return 1; }
        }
    }
}
