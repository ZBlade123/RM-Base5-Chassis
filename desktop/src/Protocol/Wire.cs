using System;

namespace RmControl
{
    /// <summary>18 字节协议的编码、CRC 校验和模拟量打包，与手机版格式一致。</summary>
    public static class Wire
    {
        public const int Size = 18;
        static readonly byte[] Hex = System.Text.Encoding.ASCII.GetBytes("0123456789ABCDEF");
        public static int Digit(byte b)
        {
            return b >= 48 && b <= 57 ? b - 48 : b >= 65 && b <= 70 ? b - 55 : -1;
        }

        static byte Crc(byte[] f)
        {
            byte c = 0;
            for (int i = 0; i < 15; i++)
            {
                c ^= f[i];
                for (int j = 0; j < 8; j++)
                    c = (byte)((c << 1) ^ ((c & 128) != 0 ? 7 : 0));
            }

            return c;
        }

        public static byte[] Frame(char type, uint session, int value)
        {
            if (session == 0 || value < 0 || value > 4095)
                throw new ArgumentOutOfRangeException();
            byte[] f = new byte[Size];
            f[0] = 126;
            f[1] = 66;
            f[2] = 53;
            f[3] = (byte)type;
            for (int i = 0; i < 8; i++)
                f[11 - i] = Hex[(int)((session >> (4 * i)) & 15)];
            f[12] = Hex[value >> 8];
            f[13] = Hex[(value >> 4) & 15];
            f[14] = Hex[value & 15];
            byte crc = Crc(f);
            f[15] = Hex[crc >> 4];
            f[16] = Hex[crc & 15];
            f[17] = 10;
            return f;
        }

        public static bool Valid(byte[] f, uint session)
        {
            if (f == null || f.Length != Size || f[0] != 126 || f[1] != 66 || f[2] != 53 || f[17] != 10)
                return false;
            uint actual = 0;
            for (int i = 4; i <= 16; i++)
            {
                int d = Digit(f[i]);
                if (d < 0)
                    return false;
                if (i < 12)
                    actual = (actual << 4) | (uint)d;
            }

            return actual == session && session != 0 && Crc(f) == (Digit(f[15]) * 16 + Digit(f[16]));
        }

        public static int Value(byte[] f)
        {
            return (Digit(f[12]) << 8) | (Digit(f[13]) << 4) | Digit(f[14]);
        }

        public static int Stick(int x, int y)
        {
            x = Math.Max(-1000, Math.Min(1000, x));
            y = Math.Max(-1000, Math.Min(1000, y));
            return ((31 + x * 31 / 1000) << 6) | (31 + y * 31 / 1000);
        }
    }
}
