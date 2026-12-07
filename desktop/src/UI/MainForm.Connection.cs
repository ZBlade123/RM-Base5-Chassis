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
    /// <summary>串口连接入口及 UI 定时刷新，把会话快照转为界面状态。</summary>
    public sealed partial class MainForm
    {
        void RefreshPorts()
        {
            string selected = ports.SelectedItem as string;
            ports.Items.Clear();
            string[] names = SerialPort.GetPortNames();
            Array.Sort(names);
            ports.Items.AddRange(names);
            if (selected != null && ports.Items.Contains(selected))
                ports.SelectedItem = selected;
            else if (ports.Items.Count > 0)
                ports.SelectedIndex = 0;
        }

        void Connect()
        {
            if (connection != null)
                return;
            string selected = ports.SelectedItem as string;
            if (!demo.Checked && String.IsNullOrEmpty(selected))
            {
                note.Text = "没有可用 COM：先在 Windows 配对 JDY-31，并建立蓝牙出站串口。";
                return;
            }

            bool localDemo = demo.Checked;
            Func<ITransport> open;
            try
            {
                ulong address;
                if (localDemo) open = () => new DemoTransport();
                else if (VehicleTransport.TryGetBluetoothAddress(selected, out address))
                    open = () => new BluetoothTransport(address);
                else open = () => new SerialTransport(selected);
            }
            catch (Exception e)
            {
                note.Text = "无法读取所选设备连接信息：" + e.Message;
                return;
            }
            connection = new Connection(open);
            input.Clear();
            yaw = pitch = 900;
            arming = false;
            connect.Text = "断开";
            ports.Enabled = false;
            viewport.Demo = localDemo;
            status.Text = localDemo ? "演示模式 · 正在模拟主控握手" : "正在连接小车并核验主控";
        }

        void Disconnect()
        {
            LeaveControl(true);
            if (connection != null)
            {
                connection.Dispose();
                connection = null;
            }

            state = new SessionSnapshot
            {
                Status = "已断开 · 主控状态未确认",
                Yaw = yaw,
                Pitch = pitch
            };
            status.Text = state.Status;
            connect.Text = "连接";
            demo.Enabled = true;
            ports.Enabled = true;
            arming = false;
        }

        void Tick(object sender, EventArgs e)
        {
            if (updating)
                return;
            updating = true;
            try
            {
                if (connection != null)
                {
                    connection.Beat();
                    var next = connection.Session.Snapshot();
                    if (next.InitialCheckPending && !next.Ended && connection.Now > 12000)
                    {
                        connection.Session.Fail("连接或主控功能核验超时，请检查蓝牙出站串口");
                        next = connection.Session.Snapshot();
                    }

                    if (next.StopPending)
                        reconcileAfterStop = true;
                    bool stopped = reconcileAfterStop && !next.StopPending && !next.Ended;
                    if (stopped)
                    {
                        yaw = next.Yaw;
                        pitch = next.Pitch;
                    }

                    if (stopped)
                        reconcileAfterStop = false;
                    if (next.Armed)
                        arming = false;
                    if(!next.Ready){arming=false;yaw=next.Yaw;pitch=next.Pitch;}
                    if(state.Ready&&!next.Ready)LeaveControl(false);
                    if ((state.Armed && !next.Armed) || next.StopPending || next.Ended)
                    {
                        input.Clear();
                        held.Clear();
                    }

                    bool justArmed = !state.Armed && next.Armed;
                    state = next;
                    if (justArmed && capturing)
                        SendDrive();
                    if (state.Ended && capturing)
                        LeaveControl(false);
                    status.Text = (viewport.Demo ? "[本地演示] " : "") + state.Status;
                    counts.Text = "发送 " + state.Sent + " 帧  ·  接收 " + state.Received + " 字节  ·  " + (state.ServoWiring==1?"H1左右 / H3上下 总线":state.ServoWiring==2?"H4总线":state.ServoWiring==3?"PWM：PA8左右 / H1上下":"舵机接法未确认");
                    if (!String.IsNullOrEmpty(state.Note))
                        note.Text = state.Note;
                    if (state.Ready && !state.StopPending && !state.Ended && connection.Now - lastQuery > 1000)
                    {
                        lastQuery = connection.Now;
                        connection.Session.Command('Q', 1 + (queryIndex++ % 3));
                    }
                }

                if (capturing && connection != null && state.Ready && !state.StopPending && !state.Ended)
                {
                    Rectangle r = viewport.RectangleToScreen(viewport.ClientRectangle);
                    Point center = new Point(r.Left + r.Width / 2, r.Top + r.Height / 2), p = Cursor.Position;
                    int dx = p.X - center.X, dy = p.Y - center.Y;
                    double scale = sensitivity.Value * (rightHeld ? 0.30 : 1);
                    if (dx != 0 || dy != 0)
                    {
                        yaw = InputState.AimYaw(yaw, (int)Math.Round(dx * scale));
                        pitch = Math.Max(200, Math.Min(1600, pitch - (int)Math.Round(dy * scale)));
                        connection.Session.Aim(yaw, pitch);
                        Cursor.Position = center;
                    }
                }

                arm.Text = state.Armed ? "TAB 锁定驾驶" : arming ? "等待解锁确认" : "TAB 解锁驾驶";
                arm.Enabled = connection != null && state.Ready && !state.Ended && !state.StopPending;
                capture.Text = capturing ? "ESC 退出锁定" : "ENTER 操控";
                capture.Enabled = connection != null && state.Ready && !state.StopPending && !state.Ended;
                fire.Enabled = connection != null && state.Armed && !state.StopPending && !state.Ended;
                home.Enabled = connection != null && state.Ready && !state.StopPending && !state.Ended;
                angles.Text = "Yaw " + (yaw / 10.0).ToString("0.0") + "°  Pitch " + (pitch / 10.0).ToString("0.0") + "°";
                viewport.ActiveControl = capturing;
                viewport.Armed = state.Armed;
                viewport.Yaw = yaw;
                viewport.Pitch = pitch;
                viewport.Invalidate();
            }
            finally
            {
                updating = false;
            }
        }
    }
}
