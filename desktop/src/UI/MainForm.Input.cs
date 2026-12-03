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
    /// <summary>键盘鼠标、捕获、解锁入口、急停与全屏操作。</summary>
    public sealed partial class MainForm
    {
        [DllImport("user32.dll")]
        static extern short GetAsyncKeyState(int key);
        void EnterControl()
        {
            if (connection == null || !state.Ready || state.Ended || state.StopPending)
                return;
            input.Clear();
            held.Clear();
            SendDrive();
            capturing = true;
            viewport.Focus();
            CenterMouse();
            if (!cursorHidden)
            {
                Cursor.Hide();
                cursorHidden = true;
            }

            note.Text = "键鼠已捕获；TAB 手动解锁，ESC 急停并释放鼠标。";
        }

        void CenterMouse()
        {
            if (!capturing || !viewport.IsHandleCreated)
                return;
            Rectangle area = viewport.RectangleToScreen(viewport.ClientRectangle);
            Cursor.Clip = area;
            Cursor.Position = new Point(area.Left + area.Width / 2, area.Top + area.Height / 2);
        }

        void LeaveControl(bool stopRobot)
        {
            capturing = false;
            leftHeld = rightHeld = false;
            held.Clear();
            input.Clear();
            SendDrive();
            if (cursorHidden)
            {
                Cursor.Clip = Rectangle.Empty;
                Cursor.Show();
                cursorHidden = false;
            }

            if (stopRobot && connection != null)
            {
                connection.Session.Stop();
                arming = false;
                reconcileAfterStop = true;
            }
        }

        void ToggleArm()
        {
            if (connection == null || !state.Ready || state.Ended || state.StopPending)
                return;
            if (state.Armed || arming)
            {
                LeaveControl(true);
                return;
            }

            if (!capturing)
            {
                note.Text = "先按 ENTER 捕获键鼠，再按 TAB 解锁。";
                return;
            }

            if (!input.CanArm(key => (GetAsyncKeyState((int)key) & 0x8000) != 0))
            {
                note.Text = "松开 WASD / QE 后再解锁。";
                return;
            }

            arming = true;
            connection.Session.Arm();
        }

        void Trigger()
        {
            if (connection != null && state.Armed && !state.StopPending)
                connection.Session.Command('F', burst ? 2 : 1);
        }

        void HomeAim()
        {
            if (connection != null && state.Ready && !state.StopPending)
            {
                connection.Session.Command('X', 0);
                yaw = pitch = 900;
            }
        }

        void SendDrive()
        {
            if (connection == null)
                return;
            int[] v = input.Demand();
            connection.Session.Drive(v[0], v[1], v[2]);
        }

        void ChangeSpeed(int delta)
        {
            speed.Value = Math.Max(0, Math.Min(100, speed.Value + delta));
        }

        void ViewportDown(object sender, MouseEventArgs e)
        {
            if (!capturing)
            {
                EnterControl();
                return;
            }

            if (e.Button == MouseButtons.Left && !leftHeld)
            {
                leftHeld = true;
                Trigger();
            }

            if (e.Button == MouseButtons.Right)
                rightHeld = true;
        }

        void FullScreen()
        {
            if (capturing)
                LeaveControl(true);
            if (!fullScreen)
            {
                previousBounds = Bounds;
                previousState = WindowState;
                previousBorder = FormBorderStyle;
                WindowState = FormWindowState.Normal;
                FormBorderStyle = FormBorderStyle.None;
                Bounds = Screen.FromControl(this).Bounds;
            }
            else
            {
                FormBorderStyle = previousBorder;
                Bounds = previousBounds;
                WindowState = previousState;
            }

            fullScreen = !fullScreen;
        }

        bool ActKey(Keys key)
        {
            if (key == Keys.Escape || key == Keys.Space)
            {
                LeaveControl(true);
                return true;
            }

            if (key == Keys.F11)
            {
                if (held.Add(key))
                    FullScreen();
                return true;
            }

            if (key == Keys.Enter)
            {
                if (!capturing && held.Add(key))
                    EnterControl();
                return true;
            }

            if (!capturing)
                return false;
            bool first = held.Add(key);
            if ("WASDQE".IndexOf((char)key) >= 0)
            {
                input.Set((char)key, true);
                SendDrive();
                return true;
            }

            if (!first)
                return true;
            if (key == Keys.Tab)
                ToggleArm();
            else if (key == Keys.F)
            {
                burst = !burst;
                mode.Text = burst ? "F 模式：三连" : "F 模式：单次";
            }
            else if (key == Keys.R)
                HomeAim();
            else if (key == Keys.Oemplus || key == Keys.Add)
                ChangeSpeed(5);
            else if (key == Keys.OemMinus || key == Keys.Subtract)
                ChangeSpeed(-5);
            return true;
        }

        protected override bool ProcessCmdKey(ref Message msg, Keys keyData)
        {
            Keys key = keyData & Keys.KeyCode;
            if (ActKey(key))
                return true;
            return base.ProcessCmdKey(ref msg, keyData);
        }

        protected override void OnKeyUp(KeyEventArgs e)
        {
            held.Remove(e.KeyCode);
            if (input.Set((char)e.KeyCode, false))
                SendDrive();
            e.Handled = capturing;
            base.OnKeyUp(e);
        }
    }
}
