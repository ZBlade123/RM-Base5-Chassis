using System;
using System.Collections.Generic;

namespace RmControl
{
    /// <summary>会话状态机：握手、解锁、单请求调度、匹配回包和超时锁定。</summary>
    public sealed class VehicleSession
    {
        readonly object sync = new object ();
        uint session;
        int recoveries, transportReopens;
        readonly Queue<int[]> commands = new Queue<int[]>();
        readonly FrameReader parser = new FrameReader();
        bool hello, ready, armed, armRequested, stopRequested, ended, lastDrive, wiringChecked, initialVerified, transportResetPending;
        int wiring;
        int seq, sent, revision, mode, tries, x, y, w, sentVector = Wire.Stick(0, 0), sentRotation = 1000;
        int yaw = 900, pitch = 900, sentYaw = 900, sentPitch = 900;
        char lastDriveOp, lastAimOp;
        long lastDriveAt = -1000, lastExtraAt = -1000, deadline, lastUiAt;
        Request pending;
        long received, handshakeBytesAtStart;
        string status = "正在核验主控", note = "";
        public VehicleSession(uint session)
        {
            if (session == 0)
                throw new ArgumentException("session");
            this.session = session;
        }

        public SessionSnapshot Snapshot()
        {
            lock (sync)
                return new SessionSnapshot
                {
                    Ready = ready && wiringChecked,
                    InitialCheckPending = !initialVerified,
                    TransportResetPending = transportResetPending,
                    Armed = armed,
                    StopPending = stopRequested,
                    Ended = ended,
                    ServoMode = mode,
                    ServoWiring = wiring,
                    Yaw = yaw,
                    Pitch = pitch,
                    Sent = sent,
                    Received = received,
                    Status = status,
                    Note = note
                };
        }

        public void Beat(long now)
        {
            lock (sync)
                lastUiAt = now;
        }

        public void Drive(int vx, int vy, int wz)
        {
            lock (sync)
            {
                if (!armed || stopRequested)
                {
                    x = y = w = 0;
                    return;
                }

                x = Clamp(vx, -1000, 1000);
                y = Clamp(vy, -1000, 1000);
                w = Clamp(wz, -1000, 1000);
            }
        }

        public void Arm()
        {
            lock (sync)
            {
                if (ready && wiringChecked && !armed && !stopRequested && x == 0 && y == 0 && w == 0)
                    armRequested = true;
            }
        }

        public void Aim(int yaw10, int pitch10)
        {
            lock (sync)
            {
                if (!ready || stopRequested || ended)
                    return;
                yaw = Clamp(yaw10, 0, 1800);
                pitch = Clamp(pitch10, 200, 1600);
            }
        }

        public void Command(char op, int value)
        {
            lock (sync)
            {
                if (!ready || stopRequested || ended || commands.Count >= 8)
                    return;
                if (op == 'F')
                {
                    if (!armed || value < 0 || value > 2)
                        return;
                    foreach (var c in commands)
                        if (c[0] == 'F')
                            return;
                }
                else if (op == 'X')
                {
                    if (value != 0)
                        return;
                    yaw = pitch = 900;
                }
                else if (op != 'Q' || value < 1 || value > 3)
                    return;
                commands.Enqueue(new int[] { op, value });
            }
        }

        public void Stop()
        {
            lock (sync)
            {
                if (ended)
                    return;
                if (!stopRequested)
                    revision++;
                stopRequested = true;
                armRequested = false;
                armed = false;
                x = y = w = 0;
                commands.Clear();
                yaw = sentYaw;
                pitch = sentPitch;
                status = "急停请求中 · 等待主控确认";
            }
        }

        public void Fail(string reason)
        {
            lock (sync)
            {
                if (ended) return;
                ended = true;
                armed = false;
                armRequested = false;
                x = y = w = 0;
                commands.Clear();
                status = reason;
            }
        }

        void ResetSession()
        {
            revision++;
            hello = ready = armed = armRequested = stopRequested = false;
            wiringChecked = false;
            wiring = 0;
            x = y = w = seq = tries = 0;
            commands.Clear();
            pending = null;
            yaw = sentYaw;
            pitch = sentPitch;
            sentVector = Wire.Stick(0, 0);
            sentRotation = 1000;
            lastDriveOp = lastAimOp = '\0';
            session = session == UInt32.MaxValue ? 1 : session + 1;
        }

        public bool RequestTransportReopen()
        {
            lock (sync)
            {
                if (ended || !initialVerified || transportReopens >= 1)
                    return false;
                transportReopens++;
                ResetSession();
                transportResetPending = true;
                status = "蓝牙通道未恢复 · 正在重建连接；保持锁定";
                return true;
            }
        }

        public void TransportOpened()
        {
            lock (sync)
            {
                if (ended) return;
                transportResetPending = false;
                status = "蓝牙通道已打开 · 正在重新核验主控；保持锁定";
            }
        }

        static int Clamp(int value, int lo, int hi)
        {
            return Math.Max(lo, Math.Min(hi, value));
        }

        bool Base(char op)
        {
            return op == 'H' || op == 'A' || op == 'M' || op == 'S';
        }

        char Expected(Request r)
        {
            return r.Op == 'Q' ? (r.Value == 8 ? 'c' : r.Value == 9 ? 'q' : r.Value == 1 ? 'j' : r.Value == 2 ? 'k' : 'l') : Char.ToLowerInvariant(r.Op);
        }

        public Request Next(long now)
        {
            lock (sync)
            {
                if (ended || transportResetPending)
                    return null;
                if (armed && now - lastUiAt > 220)
                    Stop();
                if (pending != null)
                {
                    if (now < deadline)
                        return null;
                    if(pending.Op=='Q' && pending.Value==9)
                    {
                        wiringChecked=true;wiring=0;pending=null;
                        note="旧固件 · 舵机接法未确认";
                    }
                    else
                    {
                    if (pending.Op == 'H' && ++tries < 3)
                    {
                        deadline = now + 1000;
                        sent++;
                        return pending;
                    }

                    if (pending.Op == 'H')
                    {
                        if (RequestTransportReopen()) return null;
                        long bytes = received - handshakeBytesAtStart;
                        Fail((initialVerified ? "恢复握手超时：" : "握手超时：") + (bytes == 0 ? "本轮未收到主控字节" : "本轮收到 " + bytes + " 字节，但未匹配主控握手"));
                        return null;
                    }
                    if ((pending.Op == 'Q' && pending.Value == 8) || ++recoveries > 3)
                    {
                        Fail(pending.Op == 'Q' && pending.Value == 8 ? "车载功能未确认，请使用配套车载 HEX" : "主控连续失去应答，已停发；请检查供电和蓝牙线路");
                        return null;
                    }
                    ResetSession();
                    status="主控应答中断 · 已清除操作，正在重新握手；锁定待确认";
                    }
                }

                char op = '\0';
                int value = 0;
                bool drive = false;
                int packed = Wire.Stick(x, y);
                bool extras = commands.Count > 0 || yaw != sentYaw || pitch != sentPitch;
                bool changed = armed && (packed != sentVector || w + 1000 != sentRotation);
                bool release = armed && x == 0 && y == 0 && w == 0 && changed;
                if (!hello)
                    op = 'H';
                else if (stopRequested)
                    op = 'S';
                else if (!ready)
                {
                    op = 'Q';
                    value = 8;
                }
                else if(!wiringChecked){op='Q';value=9;}
                else if (armRequested)
                {
                    op = 'A';
                    armRequested = false;
                }
                else if ((changed && (release || !lastDrive || !extras)) || (now - lastDriveAt >= 90 && (!lastDrive || !extras)))
                {
                    drive = true;
                    if (armed)
                    {
                        bool dv = packed != sentVector, dw = w + 1000 != sentRotation;
                        op = dw && (!dv || lastDriveOp != 'Z') ? 'Z' : 'V';
                        value = op == 'Z' ? w + 1000 : packed;
                    }
                    else
                    {
                        op = 'M';
                        value = (seq & 255) << 4;
                    }
                }
                else if (now - lastExtraAt >= 45)
                {
                    if (commands.Count > 0)
                    {
                        var c = commands.Dequeue();
                        op = (char)c[0];
                        value = c[1];
                    }
                    else if (yaw != sentYaw && (pitch == sentPitch || lastAimOp != 'Y'))
                    {
                        op = 'Y';
                        value = yaw;
                    }
                    else if (pitch != sentPitch)
                    {
                        op = 'P';
                        value = pitch;
                    }
                }

                if (op == '\0')
                    return null;
                if (Base(op))
                    value = (seq & 255) << 4;
                if (op == 'H' || op == 'A' || op == 'S' || drive)
                {
                    lastDriveAt = now;
                    lastDrive = true;
                    if (op == 'V' || op == 'Z')
                        lastDriveOp = op;
                }
                else
                {
                    lastExtraAt = now;
                    lastDrive = false;
                }

                if (op == 'Y' || op == 'P')
                    lastAimOp = op;
                if (op == 'H') handshakeBytesAtStart = received;
                pending = new Request(op, value, Wire.Frame(op, session, value), revision);
                deadline = now + (op == 'H' ? 1000 : 275);
                sent++;
                return pending;
            }
        }

        public void Feed(byte value, long now)
        {
            lock (sync)
            {
                if (ended)
                    return;
                received++;
                if (transportResetPending) return;
                byte[] f = parser.Push(value);
                if (f == null || !Wire.Valid(f, session) || pending == null)
                    return;
                var r = pending;
                int got = Wire.Value(f);
                char letter = (char)f[3];
                bool basic = Base(r.Op);
                if (basic)
                {
                    if (letter != (r.Op == 'A' ? 'R' : 'L') || got != r.Value)
                        return;
                }
                else if (letter != Expected(r) || ((r.Op == 'Y' || r.Op == 'P' || r.Op == 'V' || r.Op == 'Z') && got != r.Value))
                    return;
                pending = null;
                if (basic)
                {
                    seq = (seq + 1) & 255;
                    if (r.Op == 'H')
                        hello = true;
                    if (r.Op == 'A')
                        armed = !stopRequested;
                    if (r.Op == 'S')
                    {
                        stopRequested = false;
                        armed = false;
                        sentVector = Wire.Stick(0, 0);
                        sentRotation = 1000;
                    }
                }
                else
                {
                    if (r.Op == 'Q' && r.Value == 8)
                    {
                        if (got != 0x131 && got != 0x132)
                        {
                            Fail("车载固件版本不匹配");
                            return;
                        }

                        ready = true;
                        // The initial deadline must stay disabled while a verified link recovers.
                        initialVerified = true;
                        mode = got & 15;
                    }
                    if(r.Op=='Q' && r.Value==9)
                    {
                        wiring=got>=1&&got<=3?got:0;wiringChecked=true;
                        note=wiring==1?"H1左右 / H3上下 · 总线":wiring==2?"H4总线 · H3不输出":wiring==3?"PWM · PA8左右 / H1上下 · H3不输出":"舵机接法未确认";
                    }

                    if (r.Op == 'V')
                        sentVector = got;
                    if (r.Op == 'Z')
                        sentRotation = got;
                    if (r.Op == 'Y')
                    {
                        sentYaw = got;
                        if (r.Revision != revision)
                            yaw = got;
                    }

                    if (r.Op == 'P')
                    {
                        sentPitch = got;
                        if (r.Revision != revision)
                            pitch = got;
                    }

                    if (r.Op == 'X')
                    {
                        sentYaw = sentPitch = 900;
                        if (r.Revision != revision)
                            yaw = pitch = 900;
                        note = "云台回中目标已接受";
                    }

                    if (r.Op == 'F')
                        note = got == 0 ? "未接受触发：锁定、忙或冷却" : "已接受 " + got + " 次定时触发";
                    if (r.Op == 'Q' && r.Value >=1 && r.Value<=3)
                        note = r.Value == 1 ? "Yaw 指令角 " + (got / 10.0).ToString("0.0") + "°" : r.Value == 2 ? "Pitch 指令角 " + (got / 10.0).ToString("0.0") + "°" : "机构 " + ((got & 256) != 0 ? "忙" : "空闲") + " · 计数 " + (got & 255);
                }

                status = stopRequested ? "急停请求中 · 等待主控确认" : !ready ? "主控已确认 · 正在核验车载功能" : armed ? "主控已确认 · 驾驶已解锁" : "主控已确认 · 停车锁定";
            }
        }
    }
}
