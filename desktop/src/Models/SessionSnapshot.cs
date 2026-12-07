using System;
using System.Collections.Generic;

namespace RmControl
{
    /// <summary>会话状态的读取副本，供 UI 显示，不直接暴露通信状态机。</summary>
    public sealed class SessionSnapshot
    {
        public bool Ready, Armed, StopPending, Ended, InitialCheckPending, TransportResetPending;
        public int ServoMode, ServoWiring, Yaw, Pitch, Sent;
        public long Received;
        public string Status, Note;
    }
}
