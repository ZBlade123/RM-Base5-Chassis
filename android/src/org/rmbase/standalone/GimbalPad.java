package org.rmbase.standalone;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Relative swipe: releasing keeps the selected position instead of re-centering. */
final class GimbalPad extends View {
    interface Listener {void aimed(int yaw,int pitch);}
    private final Listener listener;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int yaw=900,pitch=900,anchorYaw,anchorPitch,finger=-1;
    private float downX,downY;
    GimbalPad(Context context,Listener listener){super(context);this.listener=listener;setContentDescription("云台滑动区，左右转向，上下俯仰");}
    void targets(int yaw,int pitch){this.yaw=yaw;this.pitch=pitch;invalidate();}
    void cancelGesture(){finger=-1;invalidate();}
    private float dp(float v){return v*getResources().getDisplayMetrics().density;}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight(),pad=dp(12);
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.rgb(21,38,58));c.drawRoundRect(pad,pad,w-pad,h-pad,dp(16),dp(16),paint);
        paint.setColor(Color.rgb(40,63,86));paint.setStrokeWidth(dp(1));
        for(int i=1;i<=3;i++){float xx=pad+(w-2*pad)*i/4;float yy=pad+(h-2*pad)*i/4;c.drawLine(xx,pad,xx,h-pad,paint);c.drawLine(pad,yy,w-pad,yy,paint);}
        float xx=pad+(w-2*pad)*(1800-yaw)/1800f,yy=pad+(h-2*pad)*(1600-pitch)/1400f;
        paint.setColor(isEnabled()?Color.rgb(255,190,85):Color.rgb(101,112,122));
        c.drawCircle(xx,yy,dp(7),paint);c.drawLine(xx-dp(14),yy,xx+dp(14),yy,paint);c.drawLine(xx,yy-dp(14),xx,yy+dp(14),paint);
        paint.setColor(Color.rgb(193,225,234));paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(12));
        c.drawText(isEnabled()?"左右滑动转向 · 上下滑动俯仰":"云台滑动已关闭",w/2,h-dp(19),paint);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!isEnabled())return false;
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){finger=e.getPointerId(0);downX=e.getX();downY=e.getY();anchorYaw=yaw;anchorPitch=pitch;getParent().requestDisallowInterceptTouchEvent(true);return true;}
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP||
            (action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==finger)){
            cancelGesture();if(action==MotionEvent.ACTION_UP)performClick();return true;
        }
        int index=e.findPointerIndex(finger);if(index<0){cancelGesture();return true;}
        if(action==MotionEvent.ACTION_MOVE){
            yaw=ControlMath.aimYaw(anchorYaw,(e.getX(index)-downX)/Math.max(1,getWidth()));
            pitch=ControlMath.aim(anchorPitch,(downY-e.getY(index))/Math.max(1,getHeight()),200,1600);
            listener.aimed(yaw,pitch);invalidate();
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public void setEnabled(boolean enabled){super.setEnabled(enabled);if(!enabled)cancelGesture();invalidate();}
    @Override protected void onDetachedFromWindow(){cancelGesture();super.onDetachedFromWindow();}
}
