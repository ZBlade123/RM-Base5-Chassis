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
    /// <summary>主窗口字段、构造和生命周期；布局、输入与连接分别在同名 partial 文件。</summary>
    public sealed partial class MainForm : Form
    {
        static readonly Color Background = Color.FromArgb(9, 17, 29), Card = Color.FromArgb(17, 30, 47), TextColor = Color.FromArgb(221, 236, 245), Accent = Color.FromArgb(44, 207, 193), Muted = Color.FromArgb(143, 165, 186);
        readonly ComboBox ports = new ComboBox();
        readonly CheckBox demo = new CheckBox();
        readonly Button connect = new Button(), capture = new Button(), arm = new Button(), fire = new Button(), home = new Button(), mode = new Button(), stop = new Button();
        readonly TrackBar speed = new TrackBar(), sensitivity = new TrackBar();
        readonly Label status = new Label(), counts = new Label(), note = new Label(), speedLabel = new Label(), angles = new Label(), mouseLabel = new Label();
        readonly GameViewport viewport;
        readonly Timer timer = new Timer();
        readonly Stopwatch clock = Stopwatch.StartNew();
        readonly InputState input = new InputState();
        readonly HashSet<Keys> held = new HashSet<Keys>();
        Connection connection;
        SessionSnapshot state = new SessionSnapshot
        {
            Status = "未连接",
            Yaw = 900,
            Pitch = 900
        };
        bool capturing, cursorHidden, leftHeld, rightHeld, burst, fullScreen, updating, arming, reconcileAfterStop;
        int yaw = 900, pitch = 900, queryIndex;
        long lastQuery;
        bool wantDemo;
        Rectangle previousBounds;
        FormBorderStyle previousBorder;
        FormWindowState previousState;
        public MainForm(bool startDemo)
        {
            Text = "RM控制电脑版 8.1.0.5";
            BackColor = Background;
            ForeColor = TextColor;
            Font = new Font("Microsoft YaHei UI", 10);
            KeyPreview = true;
            MinimumSize = new Size(920, 600);
            ClientSize = new Size(1180, 720);
            StartPosition = FormStartPosition.CenterScreen;
            viewport = new GameViewport(input);
            BuildUi();
            RefreshPorts();
            demo.Checked = startDemo;
            wantDemo = startDemo;
            timer.Interval = 16;
            timer.Tick += Tick;
            timer.Start();
            Shown += delegate
            {
                if (wantDemo)
                    Connect();
            };
            Deactivate += delegate
            {
                LeaveControl(true);
            };
            Resize += delegate
            {
                if (WindowState == FormWindowState.Minimized)
                    LeaveControl(true);
                else if (capturing)
                    CenterMouse();
            };
            FormClosing += delegate
            {
                LeaveControl(true);
                if (connection != null)
                    connection.Dispose();
                timer.Stop();
            };
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing)
            {
                timer.Dispose();
                LeaveControl(true);
                if (connection != null)
                    connection.Dispose();
            }

            base.Dispose(disposing);
        }
    }
}
