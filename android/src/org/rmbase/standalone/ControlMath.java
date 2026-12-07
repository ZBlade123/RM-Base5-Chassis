package org.rmbase.standalone;

/** Screen coordinates to bounded open-loop wheel demand; independent of Android. */
final class ControlMath {
    private ControlMath(){}
    static int[] drive(float x,float y,boolean rotate,int speed){
        if(Float.isNaN(x)||Float.isNaN(y)||Float.isInfinite(x)||Float.isInfinite(y))return new int[]{0,0,0};
        double length=Math.hypot(x,y);
        if(length<=0.08)return new int[]{0,0,0};
        double radius=Math.min(1,length);
        double amplitude=(radius-0.08)/0.92;
        double right=x/length*amplitude, forward=-y/length*amplitude;
        // About 11 degrees around each cardinal: keep finger drift out of wheel mixing.
        if(Math.abs(x)<=Math.abs(y)*0.2f){right=0;forward=Math.copySign(amplitude,-y);}
        else if(Math.abs(y)<=Math.abs(x)*0.2f){forward=0;right=Math.copySign(amplitude,x);}
        double sum=Math.max(1,Math.abs(right)+Math.abs(forward));
        int ceiling=Math.max(0,Math.min(100,speed))*10;
        int vx=(int)(forward/sum*ceiling), horizontal=(int)(-right/sum*ceiling);
        return new int[]{vx,rotate?0:horizontal,rotate?horizontal:0};
    }
    static int aim(int anchor,float fraction,int min,int max){
        if(Float.isNaN(fraction)||Float.isInfinite(fraction))return Math.max(min,Math.min(max,anchor));
        return Math.max(min,Math.min(max,anchor+Math.round(fraction*1800)));
    }
    static int aimYaw(int anchor,float rightFraction){
        // This mount turns left as the servo command increases. Pitch is unchanged.
        return aim(anchor,-rightFraction,0,1800);
    }
}
