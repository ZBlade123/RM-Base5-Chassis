package org.rmbase.standalone;

public final class ControlMathTest {
    static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
    public static void main(String[] args){
        int[] center=ControlMath.drive(.03f,-.03f,false,100);
        check(center[0]==0&&center[1]==0&&center[2]==0,"dead zone");
        int[] forward=ControlMath.drive(0,-1,false,30);
        check(forward[0]==300&&forward[1]==0&&forward[2]==0,"default speed, screen up is forward");
        int[] right=ControlMath.drive(1,0,false,100);
        check(right[0]==0&&right[1]==-1000&&right[2]==0,"right strafe");
        int[] turn=ControlMath.drive(1,0,true,40);
        check(turn[0]==0&&turn[1]==0&&turn[2]==-400,"clockwise rotation mode");
        int[] reverse=ControlMath.drive(0,1,false,55);
        check(reverse[0]==-550&&reverse[1]==0&&reverse[2]==0,"pure reverse must not include strafe or yaw");
        for(boolean rotate:new boolean[]{false,true})for(int sign:new int[]{-1,1}){
            int[] nearVertical=ControlMath.drive(.1f,sign,rotate,55);
            check(nearVertical[0]==-sign*550&&nearVertical[1]==0&&nearVertical[2]==0,"near vertical must not mix strafe or turn");
            int[] nearHorizontal=ControlMath.drive(sign,.1f,rotate,55);
            check(nearHorizontal[0]==0&&nearHorizontal[rotate?2:1]==-sign*550&&nearHorizontal[rotate?1:2]==0,"near horizontal stays on its selected axis");
            int[] inside=ControlMath.drive(.199f,sign,rotate,55);
            int[] boundary=ControlMath.drive(.2f,sign,rotate,55);
            int[] outside=ControlMath.drive(.201f,sign,rotate,55);
            check(inside[rotate?2:1]==0&&boundary[rotate?2:1]==0&&outside[rotate?2:1]!=0,"cardinal cone preserves deliberate mixed input outside boundary");
            int[] diagonal=ControlMath.drive(sign,sign,rotate,100);
            check(diagonal[0]==-sign*500&&diagonal[rotate?2:1]==-sign*500,"explicit diagonal unchanged");
        }
        int[] partial=ControlMath.drive(.05f,-.5f,false,55);
        int partialExpected=(int)((Math.hypot(.05f,-.5f)-.08)/.92*550);
        check(partial[0]==partialExpected&&partial[1]==0&&partial[2]==0,"snap keeps original radius and proportional output");
        int[] release=ControlMath.drive(0,0,false,55);
        check(release[0]==0&&release[1]==0&&release[2]==0,"release remains stopped");
        for(int speed=0;speed<=100;speed+=5)for(int x=-10;x<=10;x++)for(int y=-10;y<=10;y++){
            int[] v=ControlMath.drive(x/10f,y/10f,x%2==0,speed);
            check(Math.abs(v[0])+Math.abs(v[1])+Math.abs(v[2])<=speed*10,"combined wheel output exceeds speed limit");
            int packed=Wire.stick(v[0],v[1]);
            int decodedX=(((packed>>6)&63)-31)*1000/31;
            int decodedY=((packed&63)-31)*1000/31;
            check(Math.abs(decodedX)+Math.abs(decodedY)+Math.abs(v[2])<=speed*10,"wire rounding exceeds requested speed ceiling");
        }
        int[] zero=ControlMath.drive(1,-1,false,0);check(zero[0]==0&&zero[1]==0&&zero[2]==0,"speed zero");
        int[] invalid=ControlMath.drive(Float.NaN,Float.POSITIVE_INFINITY,false,100);
        check(invalid[0]==0&&invalid[1]==0&&invalid[2]==0,"invalid coordinates");
        check(ControlMath.aim(900,0.5f,0,1800)==1800,"generic positive aim travel");
        check(ControlMath.aim(900,-1,200,1600)==200,"pitch clamp");
        check(ControlMath.aimYaw(900,0.5f)==0,"right swipe reverses physical yaw");
        check(ControlMath.aimYaw(900,-0.5f)==1800,"left swipe reverses physical yaw");
        check(ControlMath.aimYaw(50,1)==0&&ControlMath.aimYaw(1750,-1)==1800,"reversed touch yaw remains clamped");
        System.out.println("PASS: joystick cardinal snap/boundaries, radial amplitude, diagonals, rotation, PWM ceiling, release and servo swipe limits");
    }
}
