using System;
using System.Collections.Generic;

namespace RmControl
{
    /// <summary>键位状态、物理中立检查与三轴输出限幅，不依赖 WinForms。</summary>
    public sealed class InputState
    {
        readonly HashSet<char> keys = new HashSet<char>();
        int speed = 30;
        public int Speed
        {
            get
            {
                return speed;
            }

            set
            {
                speed = Math.Max(0, Math.Min(100, value));
            }
        }

        public bool Set(char key, bool down)
        {
            key = Char.ToUpperInvariant(key);
            if ("WASDQE".IndexOf(key) < 0)
                return false;
            return down ? keys.Add(key) : keys.Remove(key);
        }

        public bool Neutral
        {
            get
            {
                return keys.Count == 0;
            }
        }

        public bool CanArm(Func<char, bool> physicallyDown)
        {
            if (!Neutral)
                return false;
            foreach (char key in "WASDQE")
                if (physicallyDown(key))
                    return false;
            return true;
        }

        public bool Held(char key)
        {
            return keys.Contains(key);
        }

        public void Clear()
        {
            keys.Clear();
        }

        int Axis(char positive, char negative)
        {
            return (keys.Contains(positive) ? 1 : 0) - (keys.Contains(negative) ? 1 : 0);
        }

        public int[] Demand()
        {
            int x = Axis('W', 'S'), y = Axis('A', 'D'), w = Axis('Q', 'E');
            int sum = Math.Abs(x) + Math.Abs(y) + Math.Abs(w);
            int scale = speed * 10 / Math.Max(1, sum);
            return new int[]
            {
                x * scale,
                y * scale,
                w * scale
            };
        }

        public static int AimYaw(int anchor, int rightDelta)
        {
            // Positive servo angles turn left on this gimbal installation.
            return (int)Math.Max(0L, Math.Min(1800L, (long)anchor - rightDelta));
        }
    }
}
