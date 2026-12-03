using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Ports;
using System.Security.Cryptography;
using System.Text.RegularExpressions;
using System.Threading;

namespace RmControl
{
    /// <summary>纯内存演示设备，不打开串口，不操作实物。</summary>

    /// <summary>In-memory demonstration only. No sockets, serial, telemetry or persistent settings.</summary>
    public sealed class DemoTransport : ITransport
    {
        readonly Queue<byte> bytes = new Queue<byte>();
        uint session;
        int sequence, yaw = 900, pitch = 900, count;
        bool armed, disposed;
        long coolingUntil;
        readonly Stopwatch clock = Stopwatch.StartNew();
        public int Read(byte[] output)
        {
            lock (bytes)
            {
                if (disposed)
                    throw new ObjectDisposedException("demo");
                int n = 0;
                while (bytes.Count > 0 && n < output.Length)
                    output[n++] = bytes.Dequeue();
                return n;
            }
        }

        public void Write(byte[] f)
        {
            lock (bytes)
            {
                if (disposed)
                    throw new ObjectDisposedException("demo");
                if (f.Length != 18)
                    return;
                uint id = 0;
                for (int i = 4; i < 12; i++)
                {
                    int d = Wire.Digit(f[i]);
                    if (d < 0)
                        return;
                    id = (id << 4) | (uint)d;
                }

                if (!Wire.Valid(f, id))
                    return;
                char op = (char)f[3], reply = '\0';
                int v = Wire.Value(f), result = v;
                if (op == 'H' && (v & 15) == 0)
                {
                    session = id;
                    sequence = v >> 4;
                    armed = false;
                    reply = 'L';
                }
                else if (id != session || session == 0)
                    return;
                else if (op == 'A' || op == 'M' || op == 'S')
                {
                    if ((v >> 4) != ((sequence + 1) & 255))
                        return;
                    if (op == 'A')
                    {
                        if ((v & 15) != 0 || armed)
                            return;
                        armed = true;
                    }

                    if (op == 'S')
                    {
                        if ((v & 15) != 0)
                            return;
                        armed = false;
                    }

                    if (op == 'M' && ((v & 15) > 6 || ((v & 15) != 0 && !armed)))
                        return;
                    sequence = v >> 4;
                    reply = armed ? 'R' : 'L';
                }
                else if (op == 'Q')
                {
                    if (v == 8)
                    {
                        reply = 'c';
                        result = 0x132;
                    }
                    if(v==9){reply='q';result=1;}

                    if (v == 1)
                    {
                        reply = 'j';
                        result = yaw;
                    }

                    if (v == 2)
                    {
                        reply = 'k';
                        result = pitch;
                    }

                    if (v == 3)
                    {
                        reply = 'l';
                        result = (clock.ElapsedMilliseconds < coolingUntil ? 256 : 0) | (count & 255);
                    }
                }
                else if (op == 'V' || op == 'Z')
                {
                    reply = armed ? Char.ToLowerInvariant(op) : 'l';
                    result = armed ? v : 0;
                }
                else if (op == 'Y')
                {
                    yaw = Math.Max(0, Math.Min(1800, v));
                    reply = 'y';
                    result = yaw;
                }
                else if (op == 'P')
                {
                    pitch = Math.Max(200, Math.Min(1600, v));
                    reply = 'p';
                    result = pitch;
                }
                else if (op == 'X' && v == 0)
                {
                    yaw = pitch = 900;
                    reply = 'x';
                    result = 0;
                }
                else if (op == 'F' && v >= 0 && v <= 2)
                {
                    reply = 'f';
                    result = armed && clock.ElapsedMilliseconds >= coolingUntil ? (v == 2 ? 3 : v) : 0;
                    if (result > 0)
                    {
                        count += result;
                        coolingUntil = clock.ElapsedMilliseconds + 500;
                    }
                }

                if (reply == '\0')
                    return;
                foreach (byte b in Wire.Frame(reply, session, result))
                    bytes.Enqueue(b);
            }
        }

        public void Dispose()
        {
            lock (bytes)
                disposed = true;
        }
    }
}
