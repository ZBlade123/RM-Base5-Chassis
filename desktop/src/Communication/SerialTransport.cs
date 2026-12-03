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
    /// <summary>真实 COM 串口适配，负责 9600 8N1 配置与释放。</summary>
    public sealed class SerialTransport : ITransport
    {
        readonly SerialPort port;
        public SerialTransport(string name)
        {
            if (!Regex.IsMatch(name ?? "", "^COM[0-9]+$", RegexOptions.IgnoreCase))
                throw new ArgumentException("请选择有效串口");
            port = new SerialPort(name, 9600, Parity.None, 8, StopBits.One)
            {
                ReadTimeout = 5,
                WriteTimeout = 150,
                DtrEnable = false,
                RtsEnable = false,
                Handshake = Handshake.None
            };
            try
            {
                port.Open();
            }
            catch
            {
                port.Dispose();
                throw;
            }
        }

        public int Read(byte[] bytes)
        {
            try
            {
                return port.Read(bytes, 0, bytes.Length);
            }
            catch (TimeoutException)
            {
                return 0;
            }
        }

        public void Write(byte[] bytes)
        {
            port.Write(bytes, 0, bytes.Length);
        }

        public void Dispose()
        {
            port.Dispose();
        }
    }
}
