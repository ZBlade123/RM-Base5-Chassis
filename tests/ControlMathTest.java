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
        check(ControlMath.aim(900,0.5f,0,1800)==1800,"yaw right full travel");
        check(ControlMath.aim(900,-1,200,1600)==200,"pitch clamp");
        System.out.println("PASS: joystick axes, dead zone, rotation, PWM ceiling, zero speed and servo swipe limits");
    }
}
