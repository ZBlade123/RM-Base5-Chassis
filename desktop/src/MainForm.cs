using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO.Ports;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace RmControl {
    public sealed class MainForm : Form {
        [DllImport("user32.dll")]static extern short GetAsyncKeyState(int key);
        static readonly Color Background=Color.FromArgb(9,17,29),Card=Color.FromArgb(17,30,47),TextColor=Color.FromArgb(221,236,245),Accent=Color.FromArgb(44,207,193),Muted=Color.FromArgb(143,165,186);
        readonly ComboBox ports=new ComboBox();readonly CheckBox demo=new CheckBox();
        readonly Button connect=new Button(),capture=new Button(),arm=new Button(),fire=new Button(),home=new Button(),mode=new Button(),stop=new Button();
        readonly TrackBar speed=new TrackBar(),sensitivity=new TrackBar();
        readonly Label status=new Label(),counts=new Label(),note=new Label(),speedLabel=new Label(),angles=new Label(),mouseLabel=new Label();
        readonly GameViewport viewport;
        readonly Timer timer=new Timer();readonly Stopwatch clock=Stopwatch.StartNew();
        readonly InputState input=new InputState();readonly HashSet<Keys> held=new HashSet<Keys>();
        Connection connection;SessionSnapshot state=new SessionSnapshot{Status="未连接",Yaw=900,Pitch=900};
        bool capturing,cursorHidden,leftHeld,rightHeld,burst,fullScreen,updating,arming,reconcileAfterStop;
        int yaw=900,pitch=900,queryIndex;long lastQuery;bool wantDemo;
        Rectangle previousBounds;FormBorderStyle previousBorder;FormWindowState previousState;

        public MainForm(bool startDemo){
            Text="RM控制电脑版 8.1";BackColor=Background;ForeColor=TextColor;Font=new Font("Microsoft YaHei UI",10);KeyPreview=true;
            MinimumSize=new Size(920,600);ClientSize=new Size(1180,720);StartPosition=FormStartPosition.CenterScreen;
            viewport=new GameViewport(input);BuildUi();RefreshPorts();demo.Checked=startDemo;wantDemo=startDemo;
            timer.Interval=16;timer.Tick+=Tick;timer.Start();
            Shown+=delegate{if(wantDemo)Connect();};
            Deactivate+=delegate{LeaveControl(true);};Resize+=delegate{if(WindowState==FormWindowState.Minimized)LeaveControl(true);else if(capturing)CenterMouse();};
            FormClosing+=delegate{LeaveControl(true);if(connection!=null)connection.Dispose();timer.Stop();};
        }
        Label LabelOf(string value,int size,Color color){return new Label{Text=value,AutoSize=false,ForeColor=color,Font=new Font("Microsoft YaHei UI",size),TextAlign=ContentAlignment.MiddleLeft};}
        void Style(Button b,string text,Color color){b.Text=text;b.FlatStyle=FlatStyle.Flat;b.FlatAppearance.BorderSize=0;b.BackColor=color;b.ForeColor=TextColor;b.Cursor=Cursors.Hand;b.TabStop=false;b.Height=38;}
        void SideButton(FlowLayoutPanel side,Button b,string text,Color color,EventHandler click){Style(b,text,color);b.Width=228;b.Margin=new Padding(0,5,0,0);b.Click+=click;side.Controls.Add(b);}
        void BuildUi(){
            var root=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=2,RowCount=4,Padding=new Padding(16),BackColor=Background};
            root.ColumnStyles.Add(new ColumnStyle(SizeType.Percent,100));root.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute,256));
            root.RowStyles.Add(new RowStyle(SizeType.Absolute,56));root.RowStyles.Add(new RowStyle(SizeType.Absolute,52));root.RowStyles.Add(new RowStyle(SizeType.Percent,100));root.RowStyles.Add(new RowStyle(SizeType.Absolute,60));Controls.Add(root);
            var bar=new FlowLayoutPanel{Dock=DockStyle.Fill,WrapContents=false,Padding=new Padding(0,7,0,0)};root.Controls.Add(bar,0,0);root.SetColumnSpan(bar,2);
            var title=LabelOf("RM 控制台 · 8.1",16,TextColor);title.Size=new Size(285,40);bar.Controls.Add(title);
            ports.DropDownStyle=ComboBoxStyle.DropDownList;ports.Width=102;ports.Margin=new Padding(8,8,6,0);bar.Controls.Add(ports);
            var refresh=new Button();Style(refresh,"刷新",Color.FromArgb(37,58,78));refresh.Width=60;refresh.Click+=delegate{RefreshPorts();};bar.Controls.Add(refresh);
            demo.Text="本地演示";demo.ForeColor=TextColor;demo.AutoSize=true;demo.Margin=new Padding(12,10,8,0);bar.Controls.Add(demo);
            demo.CheckedChanged+=delegate{if(connection!=null&&demo.Checked!=viewport.Demo)demo.Checked=viewport.Demo;};
            Style(connect,"连接",Color.FromArgb(26,101,119));connect.Width=88;connect.Click+=delegate{if(connection==null)Connect();else Disconnect();};bar.Controls.Add(connect);
            Style(stop,"SPACE / ESC 急停",Color.FromArgb(171,47,58));stop.Width=185;stop.Margin=new Padding(18,0,0,0);stop.Click+=delegate{LeaveControl(true);};bar.Controls.Add(stop);
            var info=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=1,RowCount=2};info.RowStyles.Add(new RowStyle(SizeType.Percent,55));info.RowStyles.Add(new RowStyle(SizeType.Percent,45));root.Controls.Add(info,0,1);root.SetColumnSpan(info,2);
            status.Dock=DockStyle.Fill;status.ForeColor=Accent;status.Text="未连接 · 先配对小车，再选择蓝牙出站 COM";info.Controls.Add(status,0,0);
            counts.Dock=DockStyle.Fill;counts.ForeColor=Muted;counts.Font=new Font(Font.FontFamily,9);info.Controls.Add(counts,0,1);
            viewport.Dock=DockStyle.Fill;viewport.Margin=new Padding(0,5,12,0);root.Controls.Add(viewport,0,2);
            viewport.MouseDown+=ViewportDown;viewport.MouseUp+=delegate(object sender,MouseEventArgs e){if(e.Button==MouseButtons.Left)leftHeld=false;if(e.Button==MouseButtons.Right)rightHeld=false;};
            viewport.MouseWheel+=delegate(object sender,MouseEventArgs e){ChangeSpeed(e.Delta>0?5:-5);};
            var side=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,BackColor=Card,Padding=new Padding(12,5,0,8)};root.Controls.Add(side,1,2);
            side.SizeChanged+=delegate{int width=Math.Max(155,side.ClientSize.Width-side.Padding.Horizontal-SystemInformation.VerticalScrollBarWidth-5);foreach(Control child in side.Controls)child.Width=width;};
            SideButton(side,capture,"ENTER 操控",Color.FromArgb(28,109,116),delegate{if(capturing)LeaveControl(true);else EnterControl();});
            SideButton(side,arm,"TAB 解锁驾驶",Color.FromArgb(62,77,91),delegate{ToggleArm();});
            var keys=LabelOf("W / S  前进 / 后退\nA / D  左移 / 右移\nQ / E  左转 / 右转\n鼠标  云台转向\n右键  精细云台\n左键  点按触发",10,Muted);keys.Size=new Size(228,148);side.Controls.Add(keys);
            speedLabel.Text="输出上限 30%";speedLabel.ForeColor=TextColor;speedLabel.Size=new Size(228,26);side.Controls.Add(speedLabel);
            speed.Minimum=0;speed.Maximum=100;speed.TickFrequency=10;speed.Value=30;speed.Size=new Size(228,42);speed.BackColor=Card;speed.TabStop=false;
            speed.ValueChanged+=delegate{input.Speed=speed.Value;speedLabel.Text="输出上限 "+speed.Value+"%";SendDrive();};side.Controls.Add(speed);
            mouseLabel.Text="鼠标灵敏度 3";mouseLabel.ForeColor=Muted;mouseLabel.Size=new Size(228,24);side.Controls.Add(mouseLabel);
            sensitivity.Minimum=1;sensitivity.Maximum=10;sensitivity.Value=3;sensitivity.Size=new Size(228,40);sensitivity.BackColor=Card;sensitivity.TabStop=false;sensitivity.ValueChanged+=delegate{mouseLabel.Text="鼠标灵敏度 "+sensitivity.Value;};side.Controls.Add(sensitivity);
            SideButton(side,mode,"F 模式：单次",Color.FromArgb(54,66,87),delegate{burst=!burst;mode.Text=burst?"F 模式：三连":"F 模式：单次";});
            SideButton(side,fire,"左键 / 按钮  发射",Color.FromArgb(151,70,43),delegate{Trigger();});
            SideButton(side,home,"R 云台回中",Color.FromArgb(46,72,99),delegate{HomeAim();});
            var fullscreen=new Button();SideButton(side,fullscreen,"F11 切换全屏",Color.FromArgb(43,54,73),delegate{FullScreen();});
            angles.Text="Yaw 90.0°  Pitch 90.0°";angles.ForeColor=Color.FromArgb(246,190,103);angles.Size=new Size(228,30);side.Controls.Add(angles);
            var footer=new TableLayoutPanel{Dock=DockStyle.Fill,ColumnCount=1,RowCount=2,Padding=new Padding(0,8,0,0)};root.Controls.Add(footer,0,3);root.SetColumnSpan(footer,2);
            note.Dock=DockStyle.Fill;note.ForeColor=TextColor;note.Text="选择本地演示可先练操作；演示不会连接小车。";footer.Controls.Add(note,0,0);
            var boundary=LabelOf("滚轮 / +/- 调速 · 松键停车 · 失焦自动锁定 · 本窗口无视频输入，准星仅表示控制位置",9,Muted);boundary.Dock=DockStyle.Fill;footer.Controls.Add(boundary,0,1);
        }
        void RefreshPorts(){string selected=ports.SelectedItem as string;ports.Items.Clear();string[] names=SerialPort.GetPortNames();Array.Sort(names);ports.Items.AddRange(names);if(selected!=null&&ports.Items.Contains(selected))ports.SelectedItem=selected;else if(ports.Items.Count>0)ports.SelectedIndex=0;}
        void Connect(){
            if(connection!=null)return;string selected=ports.SelectedItem as string;
            if(!demo.Checked&&String.IsNullOrEmpty(selected)){note.Text="没有可用 COM：先在 Windows 配对 JDY-31，并建立蓝牙出站串口。";return;}
            bool localDemo=demo.Checked;connection=new Connection(localDemo?(Func<ITransport>)(()=>new DemoTransport()):(()=>new SerialTransport(selected)));
            input.Clear();yaw=pitch=900;arming=false;connect.Text="断开";ports.Enabled=false;
            viewport.Demo=localDemo;status.Text=localDemo?"演示模式 · 正在模拟主控握手":"正在打开小车串口并核验主控";
        }
        void Disconnect(){
            LeaveControl(true);if(connection!=null){connection.Dispose();connection=null;}
            state=new SessionSnapshot{Status="已断开 · 主控状态未确认",Yaw=yaw,Pitch=pitch};status.Text=state.Status;connect.Text="连接";demo.Enabled=true;ports.Enabled=true;arming=false;
        }
        void EnterControl(){
            if(connection==null||!state.Ready||state.Ended||state.StopPending)return;
            input.Clear();held.Clear();SendDrive();capturing=true;viewport.Focus();CenterMouse();
            if(!cursorHidden){Cursor.Hide();cursorHidden=true;}note.Text="键鼠已捕获；TAB 手动解锁，ESC 急停并释放鼠标。";
        }
        void CenterMouse(){
            if(!capturing||!viewport.IsHandleCreated)return;
            Rectangle area=viewport.RectangleToScreen(viewport.ClientRectangle);Cursor.Clip=area;
            Cursor.Position=new Point(area.Left+area.Width/2,area.Top+area.Height/2);
        }
        void LeaveControl(bool stopRobot){
            capturing=false;leftHeld=rightHeld=false;held.Clear();input.Clear();SendDrive();
            if(cursorHidden){Cursor.Clip=Rectangle.Empty;Cursor.Show();cursorHidden=false;}
            if(stopRobot&&connection!=null){connection.Session.Stop();arming=false;reconcileAfterStop=true;}
        }
        void ToggleArm(){
            if(connection==null||!state.Ready||state.Ended||state.StopPending)return;
            if(state.Armed||arming){LeaveControl(true);return;}
            if(!capturing){note.Text="先按 ENTER 捕获键鼠，再按 TAB 解锁。";return;}
            if(!input.CanArm(key=>(GetAsyncKeyState((int)key)&0x8000)!=0)){note.Text="松开 WASD / QE 后再解锁。";return;}
            arming=true;connection.Session.Arm();
        }
        void Trigger(){if(connection!=null&&state.Armed&&!state.StopPending)connection.Session.Command('F',burst?2:1);}
        void HomeAim(){if(connection!=null&&state.Ready&&!state.StopPending){connection.Session.Command('X',0);yaw=pitch=900;}}
        void SendDrive(){if(connection==null)return;int[] v=input.Demand();connection.Session.Drive(v[0],v[1],v[2]);}
        void ChangeSpeed(int delta){speed.Value=Math.Max(0,Math.Min(100,speed.Value+delta));}
        void Tick(object sender,EventArgs e){
            if(updating)return;updating=true;
            try{
                if(connection!=null){
                    connection.Beat();var next=connection.Session.Snapshot();
                    if(!next.Ready&&!next.Ended&&connection.Now>12000){connection.Session.Fail("连接或主控功能核验超时，请检查蓝牙出站串口");next=connection.Session.Snapshot();}
                    if(next.StopPending)reconcileAfterStop=true;
                    bool stopped=reconcileAfterStop&&!next.StopPending&&!next.Ended;
                    if(stopped){yaw=next.Yaw;pitch=next.Pitch;}
                    if(stopped)reconcileAfterStop=false;
                    if(next.Armed)arming=false;
                    if((state.Armed&&!next.Armed)||next.StopPending||next.Ended){input.Clear();held.Clear();}
                    bool justArmed=!state.Armed&&next.Armed;
                    state=next;
                    if(justArmed&&capturing)SendDrive();
                    if(state.Ended&&capturing)LeaveControl(false);
                    status.Text=(viewport.Demo?"[本地演示] ":"")+state.Status;
                    counts.Text="发送 "+state.Sent+" 帧  ·  接收 "+state.Received+" 字节  ·  "+(state.ServoMode==2?"总线舵机":state.ServoMode==1?"PWM 舵机":"等待功能确认");
                    if(!String.IsNullOrEmpty(state.Note))note.Text=state.Note;
                    if(state.Ready&&!state.StopPending&&!state.Ended&&connection.Now-lastQuery>1000){lastQuery=connection.Now;connection.Session.Command('Q',1+(queryIndex++%3));}
                }
                if(capturing&&connection!=null&&state.Ready&&!state.StopPending&&!state.Ended){
                    Rectangle r=viewport.RectangleToScreen(viewport.ClientRectangle);Point center=new Point(r.Left+r.Width/2,r.Top+r.Height/2),p=Cursor.Position;
                    int dx=p.X-center.X,dy=p.Y-center.Y;double scale=sensitivity.Value*(rightHeld?0.30:1);
                    if(dx!=0||dy!=0){yaw=Math.Max(0,Math.Min(1800,yaw+(int)Math.Round(dx*scale)));pitch=Math.Max(200,Math.Min(1600,pitch-(int)Math.Round(dy*scale)));connection.Session.Aim(yaw,pitch);Cursor.Position=center;}
                }
                arm.Text=state.Armed?"TAB 锁定驾驶":arming?"等待解锁确认":"TAB 解锁驾驶";arm.Enabled=connection!=null&&state.Ready&&!state.Ended&&!state.StopPending;
                capture.Text=capturing?"ESC 退出锁定":"ENTER 操控";capture.Enabled=connection!=null&&state.Ready&&!state.StopPending&&!state.Ended;
                fire.Enabled=connection!=null&&state.Armed&&!state.StopPending&&!state.Ended;home.Enabled=connection!=null&&state.Ready&&!state.StopPending&&!state.Ended;
                angles.Text="Yaw "+(yaw/10.0).ToString("0.0")+"°  Pitch "+(pitch/10.0).ToString("0.0")+"°";
                viewport.ActiveControl=capturing;viewport.Armed=state.Armed;viewport.Yaw=yaw;viewport.Pitch=pitch;viewport.Invalidate();
            }finally{updating=false;}
        }
        void ViewportDown(object sender,MouseEventArgs e){
            if(!capturing){EnterControl();return;}
            if(e.Button==MouseButtons.Left&&!leftHeld){leftHeld=true;Trigger();}
            if(e.Button==MouseButtons.Right)rightHeld=true;
        }
        void FullScreen(){
            if(capturing)LeaveControl(true);
            if(!fullScreen){previousBounds=Bounds;previousState=WindowState;previousBorder=FormBorderStyle;WindowState=FormWindowState.Normal;FormBorderStyle=FormBorderStyle.None;Bounds=Screen.FromControl(this).Bounds;}
            else{FormBorderStyle=previousBorder;Bounds=previousBounds;WindowState=previousState;}fullScreen=!fullScreen;
        }
        bool ActKey(Keys key){
            if(key==Keys.Escape||key==Keys.Space){LeaveControl(true);return true;}
            if(key==Keys.F11){if(held.Add(key))FullScreen();return true;}
            if(key==Keys.Enter){if(!capturing&&held.Add(key))EnterControl();return true;}
            if(!capturing)return false;
            bool first=held.Add(key);
            if("WASDQE".IndexOf((char)key)>=0){input.Set((char)key,true);SendDrive();return true;}
            if(!first)return true;
            if(key==Keys.Tab)ToggleArm();else if(key==Keys.F){burst=!burst;mode.Text=burst?"F 模式：三连":"F 模式：单次";}
            else if(key==Keys.R)HomeAim();else if(key==Keys.Oemplus||key==Keys.Add)ChangeSpeed(5);else if(key==Keys.OemMinus||key==Keys.Subtract)ChangeSpeed(-5);
            return true;
        }
        protected override bool ProcessCmdKey(ref Message msg,Keys keyData){Keys key=keyData&Keys.KeyCode;if(ActKey(key))return true;return base.ProcessCmdKey(ref msg,keyData);}
        protected override void OnKeyUp(KeyEventArgs e){held.Remove(e.KeyCode);if(input.Set((char)e.KeyCode,false))SendDrive();e.Handled=capturing;base.OnKeyUp(e);}
        protected override void Dispose(bool disposing){if(disposing){timer.Dispose();LeaveControl(true);if(connection!=null)connection.Dispose();}base.Dispose(disposing);}
    }
    sealed class GameViewport : Panel {
        readonly InputState input;
        public bool ActiveControl,Armed,Demo;public int Yaw=900,Pitch=900;
        public GameViewport(InputState input){this.input=input;DoubleBuffered=true;BackColor=Color.FromArgb(12,23,37);TabStop=true;}
        protected override void OnPaint(PaintEventArgs e){
            base.OnPaint(e);Graphics g=e.Graphics;g.SmoothingMode=SmoothingMode.AntiAlias;float w=ClientSize.Width,h=ClientSize.Height;
            using(var grid=new Pen(Color.FromArgb(26,45,63)))for(int i=0;i<12;i++){float y=h*i/12;g.DrawLine(grid,0,y,w,y);float x=w*i/12;g.DrawLine(grid,x,0,x,h);}
            Color accent=Armed?Color.FromArgb(44,207,193):Color.FromArgb(240,183,83);
            using(var pen=new Pen(accent,2)){
                g.DrawEllipse(pen,w/2-44,h/2-44,88,88);g.DrawLine(pen,w/2-65,h/2,w/2-18,h/2);g.DrawLine(pen,w/2+18,h/2,w/2+65,h/2);g.DrawLine(pen,w/2,h/2-65,w/2,h/2-18);g.DrawLine(pen,w/2,h/2+18,w/2,h/2+65);
                float x=24+(w-48)*Yaw/1800f,y=24+(h-48)*(1600-Pitch)/1400f;g.DrawEllipse(pen,x-5,y-5,10,10);
            }
            using(var font=new Font("Microsoft YaHei UI",12))using(var brush=new SolidBrush(Color.FromArgb(181,204,222))){
                g.DrawString(Demo?"本地演示 · 无设备连接":"键鼠控制视窗 · 无视频输入",font,brush,16,15);
                g.DrawString(ActiveControl?(Armed?"操控已解锁":"键鼠已捕获 · TAB 解锁"):"点击这里或按 ENTER 进入操控",font,brush,16,h-40);
            }
            string[] names={"W","A","S","D","Q","E"};
            using(var font=new Font("Consolas",12,FontStyle.Bold))for(int i=0;i<names.Length;i++){
                Rectangle box=new Rectangle(18+i*39,55,31,31);using(var fill=new SolidBrush(input.Held(names[i][0])?accent:Color.FromArgb(31,48,65)))g.FillRectangle(fill,box);
                TextRenderer.DrawText(g,names[i],font,box,Color.White,TextFormatFlags.HorizontalCenter|TextFormatFlags.VerticalCenter);
            }
        }
    }
}
