package org.rmbase.standalone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Landscape game pad for the Base5 car.
 *
 * Left stick = drive (analog V/Z), right stick = gimbal (rate control on Y/P),
 * fire and safety switches under the right thumb. Nothing scrolls: the whole
 * layout is placed for two thumbs on a 16:9 phone.
 */
public class Desk extends Activity implements Link.Sink {
    private static final int REQ_BT = 41;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, hud;
    private Button connectBtn, armBtn, stopBtn, fireBtn, burstBtn, homeBtn, followBtn, gearBtn;
    private Stick drive, gimbal;
    private Link link;
    private boolean verified, armed, followOn;
    private int gear = 1, yaw10 = 900, pitch10 = 900, echoYaw = 900, echoPitch = 900, echoShot = 0;
    private long lastTick;
    private final float[] speedMul = { 0.30f, 0.60f, 1.00f };
    private final String[] speedName = { "慢 30%", "中 60%", "快 100%" };

    private int dp(float v) { return Math.round(getResources().getDisplayMetrics().density * v); }

    private final Runnable tick = new Runnable() {
        public void run() {
            long now = SystemClock.elapsedRealtime();
            float dt = lastTick == 0 ? 0.04f : Math.min(0.08f, (now - lastTick) / 1000f);
            lastTick = now;
            if (link != null) {
                link.beat();
                float mul = speedMul[gear] * 1000f;
                link.vector(Math.round(-drive.ny() * mul), Math.round(-drive.nx() * mul));
                float gx = gimbal.nx(), gy = gimbal.ny();
                if (gx != 0f || gy != 0f) {
                    yaw10 = clamp10(yaw10 + Math.round(-gx * 2500f * dt));
                    pitch10 = clamp10(pitch10 + Math.round(-gy * 1800f * dt));
                    link.aim(yaw10, pitch10);
                }
                char letter = link.letter();
                int value = link.value();
                if (letter == 'y' || letter == 'j') echoYaw = value;
                if (letter == 'p' || letter == 'k') echoPitch = value;
                if (letter == 'f' || letter == 'l') echoShot = value;
            }
            paintHud();
            ui.postDelayed(this, 40);
        }
    };

    private static int clamp10(int v) { return v < 0 ? 0 : (v > 1800 ? 1800 : v); }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            buildUi();
        } catch (Throwable t) {
            /* Never die silently: show what happened so a field report says something useful. */
            TextView crash = new TextView(this);
            crash.setText("启动失败：\n" + android.util.Log.getStackTraceString(t));
            crash.setTextColor(Color.WHITE);
            crash.setTextSize(12);
            crash.setBackgroundColor(Color.rgb(60, 0, 0));
            crash.setPadding(dp(12), dp(12), dp(12), dp(12));
            setContentView(crash);
        }
    }

    private void buildUi() {
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(10, 18, 26));
        setContentView(root);

        /* --- top bar: state + safety, all inside thumb reach of nothing else --- */
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(12), dp(4));
        status = label("未连接", 14, Color.rgb(180, 214, 226));
        status.setSingleLine(false);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1f));
        stopBtn = key("急停", Color.rgb(220, 62, 62), 96, 46);
        armBtn = key("解锁", Color.rgb(238, 200, 70), 88, 46);
        connectBtn = key("连接", Color.rgb(88, 166, 230), 88, 46);
        top.addView(connectBtn); top.addView(armBtn); top.addView(stopBtn);
        root.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        hud = label("左摇杆行驶　右摇杆云台　发射在右下", 13, Color.rgb(120, 168, 186));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        hp.setMargins(dp(14), dp(48), dp(14), 0);
        root.addView(hud, hp);

        /* --- left stick: drive --- */
        drive = new Stick(this, Color.rgb(64, 200, 170), "行驶");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(236), dp(236), Gravity.BOTTOM | Gravity.LEFT);
        lp.setMargins(dp(18), 0, 0, dp(14));
        root.addView(drive, lp);

        /* --- right stick: gimbal --- */
        gimbal = new Stick(this, Color.rgb(242, 178, 74), "云台");
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(206), dp(206), Gravity.BOTTOM | Gravity.RIGHT);
        rp.setMargins(0, 0, dp(18), dp(14));
        root.addView(gimbal, rp);

        /* --- above the right stick: launcher, where the right thumb already is --- */
        LinearLayout fireCol = new LinearLayout(this);
        fireCol.setOrientation(LinearLayout.HORIZONTAL);
        fireBtn = key("单发", Color.rgb(226, 92, 92), 82, 54);
        burstBtn = key("三连", Color.rgb(226, 92, 92), 82, 54);
        fireCol.addView(fireBtn); fireCol.addView(burstBtn);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        fp.setMargins(0, 0, dp(20), dp(232));
        root.addView(fireCol, fp);

        /* --- above the left stick: gear --- */
        LinearLayout gearCol = new LinearLayout(this);
        gearCol.setOrientation(LinearLayout.HORIZONTAL);
        gearBtn = key("中 60%", Color.rgb(140, 200, 140), 118, 50);
        gearCol.addView(gearBtn);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        gp.setMargins(dp(20), 0, 0, dp(262));
        root.addView(gearCol, gp);

        /* --- bottom middle: gimbal helpers --- */
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        homeBtn = key("回中", Color.rgb(120, 160, 220), 92, 50);
        followBtn = key("跟谁", Color.rgb(120, 160, 220), 92, 50);
        mid.addView(homeBtn); mid.addView(followBtn);
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mp.setMargins(0, 0, 0, dp(18));
        root.addView(mid, mp);

        connectBtn.setOnClickListener(v -> { if (link == null) choose(); else disconnect("已断开"); });
        armBtn.setOnClickListener(v -> { if (link != null && verified && !armed) link.unlock(); });
        stopBtn.setOnClickListener(v -> stopDriving());
        fireBtn.setOnClickListener(v -> fire(1));
        burstBtn.setOnClickListener(v -> fire(2));
        homeBtn.setOnClickListener(v -> { yaw10 = 900; pitch10 = 900; if (link != null) link.aim(900, 900); send('X', 0); });
        followBtn.setOnClickListener(v -> {
            followOn = !followOn;
            followBtn.setText(followOn ? "跟谁 开" : "跟谁");
            send('G', followOn ? 1 : 0);
        });
        gearBtn.setOnClickListener(v -> {
            gear = (gear + 1) % 3;
            gearBtn.setText(speedName[gear]);
        });
        render();
        askPermissions();
    }

    private void fire(int rounds) {
        if (link == null || !armed) { note("先解锁再发射"); return; }
        send('F', rounds);
    }
    private void note(String s) { if (hud != null) hud.setText(s); }
    private void send(char op, int value) { if (link != null && verified) link.command(op, value); }
    private void stopDriving() {
        if (link != null) link.stop();
        armed = false;
        yaw10 = clamp10(yaw10);
        if (drive != null) drive.reset();
        if (gimbal != null) gimbal.reset();
        render();
    }

    private TextView label(String s, int size, int colour) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(colour);
        return t;
    }
    private Button key(String s, int colour, int w, int h) {
        Button b = new Button(this);
        b.setText(s); b.setTextSize(15); b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colour));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(w), dp(h));
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(p);
        return b;
    }
    private void paintHud() {
        if (hud == null) return;
        hud.setText("云台 " + (yaw10 / 10.0f) + "° / " + (pitch10 / 10.0f)
                + "°（回读 " + (echoYaw / 10.0f) + "° / " + (echoPitch / 10.0f) + "°）"
                + "　发射 " + echoShot + " 发");
    }
    private void render() {
        connectBtn.setText(link == null ? "连接" : "断开");
        armBtn.setEnabled(verified && !armed);
        stopBtn.setEnabled(link != null);
        fireBtn.setEnabled(armed);
        burstBtn.setEnabled(armed);
        homeBtn.setEnabled(verified);
        followBtn.setEnabled(verified);
        armBtn.setText(armed ? "已解锁" : "解锁");
    }

    /* ---------------- bluetooth ---------------- */

    private void askPermissions() {
        if (Build.VERSION.SDK_INT < 23) return;
        List<String> want = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                want.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                want.add(Manifest.permission.BLUETOOTH_SCAN);
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!want.isEmpty()) requestPermissions(want.toArray(new String[0]), REQ_BT);
    }

    private void choose() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) { note("这台手机没有经典蓝牙（BLE-only 机型不支持）"); return; }
        if (!adapter.isEnabled()) { note("请先打开手机蓝牙，并在系统设置里配对 JDY-31 / HC-05（PIN 1234）"); return; }
        Set<BluetoothDevice> paired = adapter.getBondedDevices();
        if (paired == null || paired.isEmpty()) { note("没有已配对设备：先去系统蓝牙里配对 JDY-31 / HC-05（PIN 1234）"); return; }
        final List<BluetoothDevice> list = new ArrayList<>(paired);
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).getName() + "\n" + list.get(i).getAddress();
        new AlertDialog.Builder(this).setTitle("选择蓝牙串口模块").setItems(names, (d, which) -> connect(list.get(which))).show();
    }

    private void connect(BluetoothDevice device) {
        disconnect(null);
        link = new Link(device, this);
        link.beat();
        render();
        new Thread(link, "base-spp").start();
        ui.post(tick);
        status.setText("正在连接 " + device.getName());
    }
    private void disconnect(String why) {
        ui.removeCallbacks(tick);
        Link old = link;
        link = null;
        if (old != null) old.close();
        verified = false; armed = false; lastTick = 0;
        render();
        if (why != null) status.setText(why);
    }

    /* ---------------- Link.Sink ---------------- */

    @Override public void state(Link source, String text, boolean ok, boolean unlocked) {
        ui.post(() -> {
            verified = ok; armed = unlocked;
            status.setText(text);
            render();
        });
    }
    @Override public void ended(Link source, String reason) {
        ui.post(() -> {
            link = null; verified = false; armed = false;
            ui.removeCallbacks(tick);
            status.setText("连接结束：" + reason);
            render();
        });
    }
    @Override public void note(Link source, String text) {
        ui.post(() -> hud.setText(text));
    }

    @Override protected void onPause() {
        super.onPause();
        if (link != null) link.stop();
        armed = false;
        ui.removeCallbacks(tick);
        render();
    }
    @Override protected void onResume() {
        super.onResume();
        if (link != null) ui.post(tick);
    }

    /** Round joystick: -1..1 on each axis, remembers its own finger, 6% dead zone. */
    static final class Stick extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String caption;
        private float nx, ny;
        private int pointer = -1;

        Stick(android.content.Context cx, int colour, String caption) {
            super(cx);
            this.caption = caption;
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(5f);
            ring.setColor(colour);
            face.setColor(Color.argb(52, Color.red(colour), Color.green(colour), Color.blue(colour)));
            knob.setColor(colour);
            captionPaint.setColor(colour);
            captionPaint.setTextSize(30f);
            captionPaint.setFakeBoldText(true);
        }
        float nx() { return nx; }
        float ny() { return ny; }
        void reset() { nx = 0; ny = 0; pointer = -1; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f - 6f;
            c.drawCircle(cx, cy, r, face);
            c.drawCircle(cx, cy, r, ring);
            c.drawLine(cx - r * 0.45f, cy, cx + r * 0.45f, cy, ring);
            c.drawLine(cx, cy - r * 0.45f, cx, cy + r * 0.45f, ring);
            c.drawCircle(cx + nx * r * 0.58f, cy + ny * r * 0.58f, r * 0.30f, knob);
            c.drawText(caption, cx - captionPaint.measureText(caption) / 2f, cy + r * 0.16f + 10f, captionPaint);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f - 6f;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN: {
                    int idx = e.getActionIndex();
                    if (pointer != -1) break;
                    float dx = e.getX(idx) - cx, dy = e.getY(idx) - cy;
                    if (Math.hypot(dx, dy) > r) break;
                    pointer = e.getPointerId(idx);
                    track(dx, dy, r);
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    int idx = e.findPointerIndex(pointer);
                    if (idx < 0) break;
                    track(e.getX(idx) - cx, e.getY(idx) - cy, r);
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_UP: {
                    int idx = e.getActionIndex();
                    if (e.getPointerId(idx) != pointer) break;
                    reset();
                    break;
                }
            }
            return true;
        }
        private void track(float dx, float dy, float r) {
            float len = (float) Math.hypot(dx, dy);
            float k = len > r ? r / len : 1f;
            float ux = dx * k / r, uy = dy * k / r;
            /* small dead zone so a resting thumb does not creep */
            nx = Math.abs(ux) < 0.06f ? 0f : ux;
            ny = Math.abs(uy) < 0.06f ? 0f : uy;
            invalidate();
        }
    }
}