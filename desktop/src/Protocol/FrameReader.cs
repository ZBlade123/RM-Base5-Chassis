using System;

namespace RmControl
{
    /// <summary>字节流分帧与重新同步；完整帧仍须交给 Wire 校验。</summary>
    public sealed class FrameReader
    {
        readonly byte[] data = new byte[18];
        int used;
        public byte[] Push(byte b)
        {
            if (b == 126)
            {
                used = 0;
                data[used++] = b;
                return null;
            }

            if (used == 0)
                return null;
            data[used++] = b;
            if (used < 18 && b != 10)
                return null;
            bool complete = used == 18 && b == 10;
            used = 0;
            return complete ? (byte[])data.Clone() : null;
        }
    }
}
