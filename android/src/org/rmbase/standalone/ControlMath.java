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
        double sum=Math.max(1,Math.abs(right)+Math.abs(forward));
        int ceiling=Math.max(0,Math.min(100,speed))*10;
        int vx=(int)(forward/sum*ceiling), horizontal=(int)(-right/sum*ceiling);
        return new int[]{vx,rotate?0:horizontal,rotate?horizontal:0};
    }
    static int aim(int anchor,float fraction,int min,int max){
        if(Float.isNaN(fraction)||Float.isInfinite(fraction))return Math.max(min,Math.min(max,anchor));
        return Math.max(min,Math.min(max,anchor+Math.round(fraction*1800)));
    }
}
