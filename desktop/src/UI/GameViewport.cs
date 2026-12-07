using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO.Ports;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace RmControl
{
    /// <summary>控制网格、准星和按键高亮绘制，不负责发送控制指令。</summary>
    sealed class GameViewport : Panel
    {
        readonly InputState input;
        public bool ActiveControl, Armed, Demo;
        public int Yaw = 900, Pitch = 900;
        public GameViewport(InputState input)
        {
            this.input = input;
            DoubleBuffered = true;
            BackColor = Color.FromArgb(12, 23, 37);
            TabStop = true;
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float w = ClientSize.Width, h = ClientSize.Height;
            using (var grid = new Pen(Color.FromArgb(26, 45, 63)))
                for (int i = 0; i < 12; i++)
                {
                    float y = h * i / 12;
                    g.DrawLine(grid, 0, y, w, y);
                    float x = w * i / 12;
                    g.DrawLine(grid, x, 0, x, h);
                }

            Color accent = Armed ? Color.FromArgb(44, 207, 193) : Color.FromArgb(240, 183, 83);
            using (var pen = new Pen(accent, 2))
            {
                g.DrawEllipse(pen, w / 2 - 44, h / 2 - 44, 88, 88);
                g.DrawLine(pen, w / 2 - 65, h / 2, w / 2 - 18, h / 2);
                g.DrawLine(pen, w / 2 + 18, h / 2, w / 2 + 65, h / 2);
                g.DrawLine(pen, w / 2, h / 2 - 65, w / 2, h / 2 - 18);
                g.DrawLine(pen, w / 2, h / 2 + 18, w / 2, h / 2 + 65);
                float x = 24 + (w - 48) * (1800 - Yaw) / 1800f, y = 24 + (h - 48) * (1600 - Pitch) / 1400f;
                g.DrawEllipse(pen, x - 5, y - 5, 10, 10);
            }

            using (var font = new Font("Microsoft YaHei UI", 12))
            using (var brush = new SolidBrush(Color.FromArgb(181, 204, 222)))
            {
                g.DrawString(Demo ? "本地演示 · 无设备连接" : "键鼠控制视窗 · 无视频输入", font, brush, 16, 15);
                g.DrawString(ActiveControl ? (Armed ? "操控已解锁" : "键鼠已捕获 · TAB 解锁") : "点击这里或按 ENTER 进入操控", font, brush, 16, h - 40);
            }

            string[] names =
            {
                "W",
                "A",
                "S",
                "D",
                "Q",
                "E"
            };
            using (var font = new Font("Consolas", 12, FontStyle.Bold))
                for (int i = 0; i < names.Length; i++)
                {
                    Rectangle box = new Rectangle(18 + i * 39, 55, 31, 31);
                    using (var fill = new SolidBrush(input.Held(names[i][0]) ? accent : Color.FromArgb(31, 48, 65)))
                        g.FillRectangle(fill, box);
                    TextRenderer.DrawText(g, names[i], font, box, Color.White, TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
                }
        }
    }
}
