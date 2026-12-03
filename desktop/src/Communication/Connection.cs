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
    /// <summary>后台收发循环：连接传输、驱动会话、转发 UI 心跳并处理退出。</summary>
    public sealed class Connection : IDisposable
    {
        readonly Func<ITransport> factory;
        readonly Thread worker;
        readonly Stopwatch time = Stopwatch.StartNew();
        volatile bool cancelled;
        ITransport transport;
        public readonly VehicleSession Session;
        public long Now
        {
            get
            {
                return time.ElapsedMilliseconds;
            }
        }

        public Connection(Func<ITransport> factory)
        {
            this.factory = factory;
            byte[] random = new byte[4];
            using (var rng = RandomNumberGenerator.Create())
                rng.GetBytes(random);
            uint id = BitConverter.ToUInt32(random, 0);
            Session = new VehicleSession(id == 0 ? 1 : id);
            worker = new Thread(Run)
            {
                IsBackground = true,
                Name = "rm-desktop-spp"
            };
            worker.Start();
        }

        void Run()
        {
            try
            {
                ITransport channel = factory();
                Interlocked.Exchange(ref transport, channel);
                if (cancelled)
                {
                    channel.Dispose();
                    return;
                }

                byte[] bytes = new byte[128];
                while (!cancelled && !Session.Snapshot().Ended)
                {
                    Request request = Session.Next(Now);
                    if (request != null)
                        channel.Write(request.Bytes);
                    int count = channel.Read(bytes);
                    for (int i = 0; i < count; i++)
                        Session.Feed(bytes[i], Now);
                    if (count == 0)
                        Thread.Sleep(1);
                }
            }
            catch (Exception e)
            {
                if (!cancelled)
                    Session.Fail("连接已结束：" + e.Message);
            }
            finally
            {
                var old = Interlocked.Exchange(ref transport, null);
                if (old != null)
                    try
                    {
                        old.Dispose();
                    }
                    catch
                    {
                    };
            }
        }

        public void Beat()
        {
            Session.Beat(Now);
        }

        public void Dispose()
        {
            cancelled = true;
            Session.Stop();
            var channel = Interlocked.Exchange(ref transport, null);
            if (channel != null)
                try
                {
                    channel.Dispose();
                }
                catch
                {
                }
        }
    }
}
