using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Threading;

namespace RmControl
{
    static class BluetoothTransportTests
    {
        static void Check(bool value, string message)
        {
            if (!value) throw new Exception(message);
        }

        static void Throws<T>(Action action, string message) where T : Exception
        {
            try { action(); }
            catch (T) { return; }
            throw new Exception(message);
        }

        // Exercises Framework's custom EndPoint connect path without opening AF_BTH.
        sealed class LoopbackEndPoint : EndPoint
        {
            readonly IPEndPoint endpoint;
            public LoopbackEndPoint(IPEndPoint endpoint) { this.endpoint = endpoint; }
            public override AddressFamily AddressFamily { get { return AddressFamily.InterNetwork; } }
            public override SocketAddress Serialize() { return endpoint.Serialize(); }
        }

        sealed class Pair : IDisposable
        {
            public readonly Socket Client;
            public readonly Socket Peer;
            public readonly BluetoothTransport Transport;

            public Pair()
            {
                using (var listener = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp))
                {
                    listener.Bind(new IPEndPoint(IPAddress.Loopback, 0));
                    listener.Listen(1);
                    Client = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
                    try
                    {
                        BluetoothTransport.Connect(Client, new LoopbackEndPoint((IPEndPoint)listener.LocalEndPoint), 1000);
                        Peer = listener.Accept();
                        Peer.SendTimeout = Peer.ReceiveTimeout = 2000;
                        Transport = new BluetoothTransport(Client);
                    }
                    catch { Client.Close(0); if (Peer != null) Peer.Close(0); throw; }
                }
            }

            public void Dispose()
            {
                Transport.Dispose();
                Peer.Close(0);
            }
        }

        static void EndpointFixture()
        {
            var endpoint = new BluetoothTransport.RfcommEndPoint(0x112233445566UL);
            var actual = endpoint.Serialize();
            byte[] expected = {
                0x20, 0x00, 0x66, 0x55, 0x44, 0x33, 0x22, 0x11, 0x00, 0x00,
                0x01, 0x11, 0x00, 0x00, 0x00, 0x00, 0x00, 0x10,
                0x80, 0x00, 0x00, 0x80, 0x5f, 0x9b, 0x34, 0xfb,
                0x00, 0x00, 0x00, 0x00
            };
            Check((int)endpoint.AddressFamily == 32 && (int)actual.Family == 32, "RFCOMM address family");
            Check(actual.Size == expected.Length, "SOCKADDR_BTH must be packed to 30 bytes");
            for (int i = 0; i < expected.Length; i++)
                Check(actual[i] == expected[i], "SOCKADDR_BTH fixture byte " + i);
            Throws<ArgumentOutOfRangeException>(() => new BluetoothTransport(0UL), "zero address accepted");
            Throws<ArgumentOutOfRangeException>(() => new BluetoothTransport(0x1000000000000UL), "over-48-bit address accepted");
            new BluetoothTransport.RfcommEndPoint(1UL);
            new BluetoothTransport.RfcommEndPoint(0xffffffffffffUL);
            Console.WriteLine("PASS: packed RFCOMM endpoint fixture and address validation (no Bluetooth socket)");
        }

        static void ReadPollAndFragments()
        {
            using (var pair = new Pair())
            {
                Check(!pair.Client.Blocking, "transport must use nonblocking I/O after connect");
                Throws<ArgumentNullException>(() => pair.Transport.Read(null), "null read buffer accepted");
                Throws<ArgumentException>(() => pair.Transport.Read(new byte[0]), "empty read buffer could masquerade as no data");
                Throws<ArgumentNullException>(() => pair.Transport.Write(null), "null write buffer accepted");
                var buffer = new byte[2];
                var watch = Stopwatch.StartNew();
                Check(pair.Transport.Read(buffer) == 0, "idle read must return zero");
                Check(watch.ElapsedMilliseconds < 100, "idle read exceeded short poll budget");
                pair.Peer.Send(new byte[] { 7, 8, 9 });
                Check(pair.Client.Poll(1000000, SelectMode.SelectRead), "loopback data did not arrive");
                Check(pair.Transport.Read(buffer) == 2 && buffer[0] == 7 && buffer[1] == 8, "read must respect caller buffer");
                Check(pair.Transport.Read(buffer) == 1 && buffer[0] == 9, "short read must preserve next fragment");
                pair.Peer.Send(new byte[] { 10 });
                Check(pair.Client.Poll(1000000, SelectMode.SelectRead), "second fragment did not arrive");
                Check(pair.Transport.Read(buffer) == 1 && buffer[0] == 10, "fragmented stream read");
                pair.Peer.Shutdown(SocketShutdown.Send);
                Check(pair.Client.Poll(1000000, SelectMode.SelectRead), "loopback EOF did not arrive");
                Throws<EndOfStreamException>(() => pair.Transport.Read(buffer), "EOF was reported as no data");
            }
            Console.WriteLine("PASS: custom-endpoint async connect, short read poll, fragments and EOF over loopback TCP");
        }

        static void CompleteWrite()
        {
            using (var pair = new Pair())
            {
                pair.Client.SendBufferSize = 1024;
                byte[] expected = new byte[256 * 1024];
                for (int i = 0; i < expected.Length; i++) expected[i] = (byte)(i * 31 + 7);
                byte[] actual = new byte[expected.Length];
                Exception failure = null;
                var reader = new Thread(delegate()
                {
                    try
                    {
                        int offset = 0;
                        while (offset < actual.Length)
                        {
                            int count = pair.Peer.Receive(actual, offset, actual.Length - offset, SocketFlags.None);
                            if (count == 0) throw new EndOfStreamException("write truncated");
                            offset += count;
                        }
                    }
                    catch (Exception e) { failure = e; }
                }) { IsBackground = true };
                reader.Start();
                try { pair.Transport.Write(expected); }
                finally
                {
                    if (!reader.Join(2500))
                    {
                        pair.Peer.Close(0);
                        reader.Join(1000);
                        throw new Exception("full-write reader did not finish");
                    }
                }
                if (failure != null) throw failure;
                for (int i = 0; i < expected.Length; i++)
                    Check(actual[i] == expected[i], "partial sends lost or reordered byte " + i);
            }
            Console.WriteLine("PASS: full payload delivered with small send buffer");
        }

        static void WriteDeadline()
        {
            using (var pair = new Pair())
            {
                pair.Client.SendBufferSize = 1024;
                pair.Peer.ReceiveBufferSize = 1024;
                // Winsock may accept one large send despite a small SO_SNDBUF.
                // Fill with small sends first so the peer really applies backpressure.
                byte[] payload = new byte[65536];
                int queued = 0;
                while (queued < 64 * 1024 * 1024)
                {
                    try { queued += pair.Client.Send(payload); }
                    catch (SocketException e)
                    {
                        if (e.SocketErrorCode != SocketError.WouldBlock) throw;
                        break;
                    }
                }
                Check(queued < 64 * 1024 * 1024, "could not fill loopback send queue");
                var watch = Stopwatch.StartNew();
                Throws<TimeoutException>(() => pair.Transport.Write(payload), "blocked peer did not time out");
                Check(watch.ElapsedMilliseconds >= 100 && watch.ElapsedMilliseconds < 500,
                    "write must share one 150 ms deadline across partial sends: " + watch.ElapsedMilliseconds);
            }
            Console.WriteLine("PASS: backpressure enforces a total write deadline");
        }

        static void FailedConnectClosesSocket()
        {
            var socket = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
            try
            {
                bool failed = false;
                try { BluetoothTransport.Connect(socket, new IPEndPoint(IPAddress.IPv6Loopback, 1), 1000); }
                catch (SocketException) { failed = true; }
                catch (NotSupportedException) { failed = true; }
                Check(failed, "incompatible connect must fail");
                Throws<ObjectDisposedException>(() => socket.Poll(0, SelectMode.SelectRead), "failed connect leaked socket");
            }
            finally { socket.Close(0); }
            Console.WriteLine("PASS: failed connect closes its owned socket");
        }

        static void ConnectDeadlineClosesSocket()
        {
            using (var listener = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp))
            {
                listener.Bind(new IPEndPoint(IPAddress.Loopback, 0));
                listener.Listen(1);
                var queued = new List<Socket>();
                bool timedOut = false;
                try
                {
                    // An unaccepted loopback listen queue eventually leaves a real connect pending.
                    for (int i = 0; i < 16 && !timedOut; i++)
                    {
                        var client = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
                        queued.Add(client);
                        var watch = Stopwatch.StartNew();
                        try { BluetoothTransport.Connect(client, new LoopbackEndPoint((IPEndPoint)listener.LocalEndPoint), 100); }
                        catch (TimeoutException)
                        {
                            timedOut = true;
                            Check(watch.ElapsedMilliseconds >= 75 && watch.ElapsedMilliseconds < 500, "connect cancellation exceeded deadline");
                            Throws<ObjectDisposedException>(() => client.Poll(0, SelectMode.SelectRead), "timed-out connect leaked socket");
                        }
                    }
                    Check(timedOut, "listen queue never applied connect backpressure");
                }
                finally { foreach (var client in queued) client.Close(0); }
            }
            Console.WriteLine("PASS: pending loopback connect times out and closes its socket");
        }

        static void DisposeClosesSocket()
        {
            using (var pair = new Pair())
            {
                pair.Transport.Dispose();
                pair.Transport.Dispose();
                Throws<ObjectDisposedException>(() => pair.Transport.Read(new byte[1]), "disposed read accepted");
                Throws<ObjectDisposedException>(() => pair.Transport.Write(new byte[] { 1 }), "disposed write accepted");
                try { Check(pair.Peer.Receive(new byte[1]) == 0, "dispose did not close the connection"); }
                catch (SocketException e)
                {
                    Check(e.SocketErrorCode == SocketError.ConnectionReset, "unexpected dispose error: " + e.SocketErrorCode);
                }
            }
            Console.WriteLine("PASS: idempotent dispose closes socket and rejects subsequent I/O");
        }

        static int Main()
        {
            try
            {
                EndpointFixture();
                ReadPollAndFragments();
                CompleteWrite();
                WriteDeadline();
                FailedConnectClosesSocket();
                ConnectDeadlineClosesSocket();
                DisposeClosesSocket();
                return 0;
            }
            catch (Exception e) { Console.Error.WriteLine(e); return 1; }
        }
    }
}
