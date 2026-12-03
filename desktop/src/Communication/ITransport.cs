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
    /// <summary>字节传输契约：协议层只处理读写，不依赖真实串口。</summary>
    public interface ITransport : IDisposable
    {
        int Read(byte[] bytes);
        void Write(byte[] bytes);
    }
}
