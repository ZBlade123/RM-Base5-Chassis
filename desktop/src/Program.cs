using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace RmControl
{
    static class Program
    {
        [DllImport("user32.dll")]
        static extern bool SetProcessDPIAware();
        [STAThread]
        static void Main(string[] args)
        {
            SetProcessDPIAware();
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            bool smoke = args.Length == 2 && args[0] == "--smoke-test";
            var form = new MainForm(smoke || Array.IndexOf(args, "--demo") >= 0);
            if (smoke)
            {
                var timer = new Timer
                {
                    Interval = 1400
                };
                timer.Tick += delegate
                {
                    timer.Stop();
                    try
                    {
                        using (var bitmap = new Bitmap(form.Width, form.Height))
                        {
                            form.DrawToBitmap(bitmap, new Rectangle(Point.Empty, form.Size));
                            bitmap.Save(args[1], ImageFormat.Png);
                        }
                    }
                    finally
                    {
                        form.Close();
                        timer.Dispose();
                    }
                };
                form.Shown += delegate
                {
                    timer.Start();
                };
            }

            Application.Run(form);
        }
    }
}
