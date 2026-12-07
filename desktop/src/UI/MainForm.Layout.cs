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
    /// <summary>窗口布局及控件创建；查按钮位置、颜色和事件绑定从这里看。</summary>
    public sealed partial class MainForm
    {
        Label LabelOf(string value, int size, Color color)
        {
            return new Label
            {
                Text = value,
                AutoSize = false,
                ForeColor = color,
                Font = new Font("Microsoft YaHei UI", size),
                TextAlign = ContentAlignment.MiddleLeft
            };
        }

        void Style(Button b, string text, Color color)
        {
            b.Text = text;
            b.FlatStyle = FlatStyle.Flat;
            b.FlatAppearance.BorderSize = 0;
            b.BackColor = color;
            b.ForeColor = TextColor;
            b.Cursor = Cursors.Hand;
            b.TabStop = false;
            b.Height = 38;
        }

        void SideButton(FlowLayoutPanel side, Button b, string text, Color color, EventHandler click)
        {
            Style(b, text, color);
            b.Width = 228;
            b.Margin = new Padding(0, 5, 0, 0);
            b.Click += click;
            side.Controls.Add(b);
        }

        void BuildUi()
        {
            var root = new TableLayoutPanel
            {
                Dock = DockStyle.Fill,
                ColumnCount = 2,
                RowCount = 4,
                Padding = new Padding(16),
                BackColor = Background
            };
            root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
            root.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 256));
            root.RowStyles.Add(new RowStyle(SizeType.Absolute, 56));
            root.RowStyles.Add(new RowStyle(SizeType.Absolute, 52));
            root.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
            root.RowStyles.Add(new RowStyle(SizeType.Absolute, 60));
            Controls.Add(root);
            var bar = new FlowLayoutPanel
            {
                Dock = DockStyle.Fill,
                WrapContents = false,
                Padding = new Padding(0, 7, 0, 0)
            };
            root.Controls.Add(bar, 0, 0);
            root.SetColumnSpan(bar, 2);
            var title = LabelOf("RM · 8.1.0.5", 16, TextColor);
            title.Size = new Size(285, 40);
            bar.Controls.Add(title);
            ports.DropDownStyle = ComboBoxStyle.DropDownList;
            ports.Width = 102;
            ports.Margin = new Padding(8, 8, 6, 0);
            bar.Controls.Add(ports);
            var refresh = new Button();
            Style(refresh, "刷新", Color.FromArgb(37, 58, 78));
            refresh.Width = 60;
            refresh.Click += delegate
            {
                RefreshPorts();
            };
            bar.Controls.Add(refresh);
            demo.Text = "本地演示";
            demo.ForeColor = TextColor;
            demo.AutoSize = true;
            demo.Margin = new Padding(12, 10, 8, 0);
            bar.Controls.Add(demo);
            demo.CheckedChanged += delegate
            {
                if (connection != null && demo.Checked != viewport.Demo)
                    demo.Checked = viewport.Demo;
            };
            Style(connect, "连接", Color.FromArgb(26, 101, 119));
            connect.Width = 88;
            connect.Click += delegate
            {
                if (connection == null)
                    Connect();
                else
                    Disconnect();
            };
            bar.Controls.Add(connect);
            Style(stop, "SPACE / ESC 急停", Color.FromArgb(171, 47, 58));
            stop.Width = 185;
            stop.Margin = new Padding(18, 0, 0, 0);
            stop.Click += delegate
            {
                LeaveControl(true);
            };
            bar.Controls.Add(stop);
            var info = new TableLayoutPanel
            {
                Dock = DockStyle.Fill,
                ColumnCount = 1,
                RowCount = 2
            };
            info.RowStyles.Add(new RowStyle(SizeType.Percent, 55));
            info.RowStyles.Add(new RowStyle(SizeType.Percent, 45));
            root.Controls.Add(info, 0, 1);
            root.SetColumnSpan(info, 2);
            status.Dock = DockStyle.Fill;
            status.ForeColor = Accent;
            status.Text = "未连接 · 先配对小车，再选择蓝牙出站 COM";
            info.Controls.Add(status, 0, 0);
            counts.Dock = DockStyle.Fill;
            counts.ForeColor = Muted;
            counts.Font = new Font(Font.FontFamily, 9);
            info.Controls.Add(counts, 0, 1);
            viewport.Dock = DockStyle.Fill;
            viewport.Margin = new Padding(0, 5, 12, 0);
            root.Controls.Add(viewport, 0, 2);
            viewport.MouseDown += ViewportDown;
            viewport.MouseUp += delegate (object sender, MouseEventArgs e)
            {
                if (e.Button == MouseButtons.Left)
                    leftHeld = false;
                if (e.Button == MouseButtons.Right)
                    rightHeld = false;
            };
            viewport.MouseWheel += delegate (object sender, MouseEventArgs e)
            {
                ChangeSpeed(e.Delta > 0 ? 5 : -5);
            };
            var side = new FlowLayoutPanel
            {
                Dock = DockStyle.Fill,
                FlowDirection = FlowDirection.TopDown,
                WrapContents = false,
                AutoScroll = true,
                BackColor = Card,
                Padding = new Padding(12, 5, 0, 8)
            };
            root.Controls.Add(side, 1, 2);
            side.SizeChanged += delegate
            {
                int width = Math.Max(155, side.ClientSize.Width - side.Padding.Horizontal - SystemInformation.VerticalScrollBarWidth - 5);
                foreach (Control child in side.Controls)
                    child.Width = width;
            };
            SideButton(side, capture, "ENTER 操控", Color.FromArgb(28, 109, 116), delegate
            {
                if (capturing)
                    LeaveControl(true);
                else
                    EnterControl();
            });
            SideButton(side, arm, "TAB 解锁驾驶", Color.FromArgb(62, 77, 91), delegate
            {
                ToggleArm();
            });
            var keys = LabelOf("W / S  前进 / 后退\nA / D  左移 / 右移\nQ / E  左转 / 右转\n鼠标  云台转向\n右键  精细云台\n左键  点按触发", 10, Muted);
            keys.Size = new Size(228, 148);
            side.Controls.Add(keys);
            speedLabel.Text = "输出上限 30%";
            speedLabel.ForeColor = TextColor;
            speedLabel.Size = new Size(228, 26);
            side.Controls.Add(speedLabel);
            speed.Minimum = 0;
            speed.Maximum = 100;
            speed.TickFrequency = 10;
            speed.Value = 30;
            speed.Size = new Size(228, 42);
            speed.BackColor = Card;
            speed.TabStop = false;
            speed.ValueChanged += delegate
            {
                input.Speed = speed.Value;
                speedLabel.Text = "输出上限 " + speed.Value + "%";
                SendDrive();
            };
            side.Controls.Add(speed);
            mouseLabel.Text = "鼠标灵敏度 3";
            mouseLabel.ForeColor = Muted;
            mouseLabel.Size = new Size(228, 24);
            side.Controls.Add(mouseLabel);
            sensitivity.Minimum = 1;
            sensitivity.Maximum = 10;
            sensitivity.Value = 3;
            sensitivity.Size = new Size(228, 40);
            sensitivity.BackColor = Card;
            sensitivity.TabStop = false;
            sensitivity.ValueChanged += delegate
            {
                mouseLabel.Text = "鼠标灵敏度 " + sensitivity.Value;
            };
            side.Controls.Add(sensitivity);
            SideButton(side, mode, "F 模式：单次", Color.FromArgb(54, 66, 87), delegate
            {
                burst = !burst;
                mode.Text = burst ? "F 模式：三连" : "F 模式：单次";
            });
            SideButton(side, fire, "左键 / 按钮  发射", Color.FromArgb(151, 70, 43), delegate
            {
                Trigger();
            });
            SideButton(side, home, "R 云台回中", Color.FromArgb(46, 72, 99), delegate
            {
                HomeAim();
            });
            var fullscreen = new Button();
            SideButton(side, fullscreen, "F11 切换全屏", Color.FromArgb(43, 54, 73), delegate
            {
                FullScreen();
            });
            angles.Text = "Yaw 90.0°  Pitch 90.0°";
            angles.ForeColor = Color.FromArgb(246, 190, 103);
            angles.Size = new Size(228, 30);
            side.Controls.Add(angles);
            var footer = new TableLayoutPanel
            {
                Dock = DockStyle.Fill,
                ColumnCount = 1,
                RowCount = 2,
                Padding = new Padding(0, 8, 0, 0)
            };
            root.Controls.Add(footer, 0, 3);
            root.SetColumnSpan(footer, 2);
            note.Dock = DockStyle.Fill;
            note.ForeColor = TextColor;
            note.Text = "选择本地演示可先练操作；演示不会连接小车。";
            footer.Controls.Add(note, 0, 0);
            var boundary = LabelOf("滚轮 / +/- 调速 · 松键停车 · 失焦自动锁定 · 本窗口无视频输入，准星仅表示控制位置", 9, Muted);
            boundary.Dock = DockStyle.Fill;
            footer.Controls.Add(boundary, 0, 1);
        }
    }
}
