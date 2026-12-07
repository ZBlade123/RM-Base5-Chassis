using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;

namespace RmControl
{
    public sealed class BluetoothTransport : ITransport
    {
        readonly Socket socket;

        public BluetoothTransport(ulong address) : this(Open(address)) { }

        internal BluetoothTransport(Socket connectedSocket)
        {
            if (connectedSocket == null) throw new ArgumentNullException("connectedSocket");
            socket = connectedSocket;
            try { socket.Blocking = false; }
            catch { socket.Close(0); throw; }
        }

        static Socket Open(ulong address)
        {
            var endpoint = new RfcommEndPoint(address);
            return Connect(new Socket(endpoint.AddressFamily, SocketType.Stream, (ProtocolType)3), endpoint, 10000);
        }

        internal static Socket Connect(Socket socket, EndPoint endpoint, int timeoutMilliseconds)
        {
            var watch = Stopwatch.StartNew();
            try
            {
                IAsyncResult pending = socket.BeginConnect(endpoint, null, null);
                using (var completion = pending.AsyncWaitHandle)
                {
                    int remaining = Math.Max(0, timeoutMilliseconds - (int)watch.ElapsedMilliseconds);
                    if (!completion.WaitOne(remaining) || watch.ElapsedMilliseconds >= timeoutMilliseconds)
                    {
                        socket.Close(0);
                        try { socket.EndConnect(pending); }
                        catch (ObjectDisposedException) { }
                        catch (SocketException) { }
                        throw new TimeoutException("蓝牙连接超时，请检查设备是否在线");
                    }
                    socket.EndConnect(pending);
                }
                if (watch.ElapsedMilliseconds >= timeoutMilliseconds)
                    throw new TimeoutException("蓝牙连接超时，请检查设备是否在线");
                return socket;
            }
            catch { socket.Close(0); throw; }
        }

        public int Read(byte[] bytes)
        {
            if (bytes == null) throw new ArgumentNullException("bytes");
            if (bytes.Length == 0) throw new ArgumentException("Read buffer must not be empty.", "bytes");
            if (!socket.Poll(5000, SelectMode.SelectRead)) return 0;
            int count;
            try { count = socket.Receive(bytes, 0, bytes.Length, SocketFlags.None); }
            catch (SocketException e)
            {
                if (e.SocketErrorCode == SocketError.WouldBlock) return 0;
                throw;
            }
            if (count == 0) throw new EndOfStreamException("蓝牙连接已关闭");
            return count;
        }

        public void Write(byte[] bytes)
        {
            if (bytes == null) throw new ArgumentNullException("bytes");
            var watch = Stopwatch.StartNew();
            int offset = 0;
            while (offset < bytes.Length)
            {
                double remaining = 150 - watch.Elapsed.TotalMilliseconds;
                if (remaining <= 0 || !socket.Poll((int)(remaining * 1000), SelectMode.SelectWrite))
                    throw new TimeoutException("蓝牙写入超时");
                try
                {
                    int count = socket.Send(bytes, offset, bytes.Length - offset, SocketFlags.None);
                    if (count == 0) throw new EndOfStreamException("蓝牙连接已关闭");
                    offset += count;
                }
                catch (SocketException e)
                {
                    if (e.SocketErrorCode != SocketError.WouldBlock) throw;
                }
            }
        }

        public void Dispose() { socket.Close(0); }

        internal sealed class RfcommEndPoint : EndPoint
        {
            readonly ulong address;

            internal RfcommEndPoint(ulong address)
            {
                if (address == 0 || address > 0xffffffffffffUL)
                    throw new ArgumentOutOfRangeException("address", "Bluetooth address must be a nonzero 48-bit value.");
                this.address = address;
            }

            public override AddressFamily AddressFamily { get { return (AddressFamily)32; } }

            public override SocketAddress Serialize()
            {
                // Windows SDK ws2bth.h packs SOCKADDR_BTH to one-byte alignment.
                var result = new SocketAddress(AddressFamily, 30);
                for (int i = 0; i < 8; i++) result[2 + i] = (byte)(address >> (8 * i));
                byte[] service = new Guid("00001101-0000-1000-8000-00805F9B34FB").ToByteArray();
                for (int i = 0; i < service.Length; i++) result[10 + i] = service[i];
                // Port zero asks Windows SDP to resolve the SPP RFCOMM channel.
                return result;
            }
        }
    }
}
