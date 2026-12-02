package org.rmbase.standalone;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** One tracked finger; losing that finger always emits a centered demand. */
final class JoystickView extends View {
    interface Listener {void moved(float x,float y);}
    private final Listener listener;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float x,y;
    private int finger=-1;
    JoystickView(Context context,Listener listener){super(context);this.listener=listener;setContentDescription("底盘摇杆，松手回中停车");setFocusable(true);}
    private float dp(float v){return v*getResources().getDisplayMetrics().density;}
    boolean centered(){return finger<0&&x==0&&y==0;}
    void center(){finger=-1;x=y=0;if(listener!=null)listener.moved(0,0);invalidate();}
    private float radius(){return Math.max(1,Math.min(getWidth(),getHeight())*0.42f);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float cx=getWidth()/2f,cy=getHeight()/2f,r=radius();
        paint.setStyle(Paint.Style.FILL);paint.setColor(Color.rgb(21,38,58));c.drawCircle(cx,cy,r,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.3f));paint.setColor(Color.rgb(62,90,118));
        c.drawCircle(cx,cy,r,paint);c.drawCircle(cx,cy,r*.64f,paint);
        paint.setColor(Color.rgb(40,63,86));c.drawLine(cx-r,cy,cx+r,cy,paint);c.drawLine(cx,cy-r,cx,cy+r,paint);
        paint.setStyle(Paint.Style.FILL);paint.setColor(isEnabled()?Color.rgb(38,195,202):Color.rgb(82,102,117));
        float knob=r*.28f;c.drawCircle(cx+x*r*.7f,cy+y*r*.7f,knob,paint);
        paint.setColor(Color.rgb(193,225,234));paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(12));
        c.drawText(isEnabled()?"松手停车":"先连接并解锁",cx,cy+r+dp(17),paint);
    }
    private void update(MotionEvent e,int index){
        float nx=(e.getX(index)-getWidth()/2f)/radius(),ny=(e.getY(index)-getHeight()/2f)/radius();
        float len=(float)Math.hypot(nx,ny);if(len>1){nx/=len;ny/=len;}
        x=nx;y=ny;listener.moved(x,y);invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!isEnabled())return false;
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){finger=e.getPointerId(0);getParent().requestDisallowInterceptTouchEvent(true);update(e,0);return true;}
        if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP ||
           (action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==finger)){
            center();if(action==MotionEvent.ACTION_UP)performClick();return true;
        }
        int index=e.findPointerIndex(finger);
        if(index<0){center();return true;}
        if(action==MotionEvent.ACTION_MOVE)update(e,index);
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public void setEnabled(boolean enabled){boolean was=isEnabled();super.setEnabled(enabled);if(was&&!enabled)center();invalidate();}
    @Override protected void onDetachedFromWindow(){center();super.onDetachedFromWindow();}
}
