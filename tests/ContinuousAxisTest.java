package org.rmbase.standalone;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Continually changing one axis must never starve another dirty axis. */
public final class ContinuousAxisTest {
    public static void main(String[] args)throws Exception{
        try(VehicleLinkTest.Fixture f=new VehicleLinkTest.Fixture(args[0],"slow")){
            VehicleLinkTest.waitFor(()->f.link.vehicleReady(),3000,"capability");
            f.link.unlock();VehicleLinkTest.waitFor(()->f.armed,2000,"unlock");
            f.link.vector(300,0,0);
            VehicleLinkTest.waitFor(()->AnalogLinkTest.last(f,'V')!=null&&Wire.valueOf(AnalogLinkTest.last(f,'V'))==Wire.stick(300,0),2000,"initial forward");
            ScheduledExecutorService inputs=Executors.newScheduledThreadPool(2);
            AtomicInteger tick=new AtomicInteger();
            try{
                inputs.scheduleAtFixedRate(()->f.link.vector(0,0,100+tick.incrementAndGet()%200),0,5,TimeUnit.MILLISECONDS);
                VehicleLinkTest.waitFor(()->Wire.valueOf(AnalogLinkTest.last(f,'V'))==Wire.stick(0,0),1500,"rotation changes starve zero translation");
                int oldYaw=f.count('Y'),oldPitch=f.count('P');
                inputs.scheduleAtFixedRate(()->f.link.aim(1000+tick.get()%200,1000+tick.get()%150),0,5,TimeUnit.MILLISECONDS);
                VehicleLinkTest.waitFor(()->f.count('Y')>oldYaw&&f.count('P')>oldPitch,2200,"horizontal changes starve pitch");
                VehicleLinkTest.check(f.ended==null,"continuous gesture disconnected");
            }finally{inputs.shutdownNow();}
            f.link.stop();VehicleLinkTest.waitFor(()->!f.link.stopPending(),1500,"stop");
        }
        System.out.println("PASS: fast-changing turn/translation and yaw/pitch axes remain fair on 110 ms link");
    }
}
