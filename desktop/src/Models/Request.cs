using System;
using System.Collections.Generic;

namespace RmControl
{
    /// <summary>已编码的单个在途请求，携带急停修订号以拒绝过期状态恢复。</summary>
    public sealed class Request
    {
        public readonly char Op;
        public readonly int Value;
        public readonly byte[] Bytes;
        internal readonly int Revision;
        internal Request(char op, int value, byte[] bytes, int revision)
        {
            Op = op;
            Value = value;
            Bytes = bytes;
            Revision = revision;
        }
    }
}
