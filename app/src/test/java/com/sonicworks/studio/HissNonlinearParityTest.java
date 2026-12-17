package com.sonicworks.studio;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class HissNonlinearParityTest {
    private static double db(double p){return 10*Math.log10(Math.max(1e-20,p));}
    private static double ss(double x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
    private static void compare(double dep,double f,float local,float wide,double td,double ad){
        double activity=Math.max(Math.max(db(local)-f,db(wide)-f-1.3),Math.max(td-1.8,ad-4));
        float expected=(float)(dep*(1-ss((activity-1.5)/13)));
        float actual=HissSpectralCore.reductionCell(dep,f,local,wide,td,ad);
        assertEquals(Float.floatToIntBits(expected),Float.floatToIntBits(actual));
    }
    @Test public void exactSaturationMatchesOriginalFormula(){
        Random random=new Random(216);
        for(int i=0;i<100000;i++){
            double f=-200+300*random.nextDouble(),dep=i%11==0?0:13*random.nextDouble();
            float local=(float)Math.pow(10,-20+50*random.nextDouble());
            float wide=(float)Math.pow(10,-20+50*random.nextDouble());
            compare(dep,f,local,wide,-50+100*random.nextDouble(),-50+100*random.nextDouble());
        }
        for(double td:new double[]{Math.nextDown(16.3),16.3,Math.nextUp(16.3),Double.NaN,Double.POSITIVE_INFINITY})
            for(float local:new float[]{0,1,Float.NaN,Float.POSITIVE_INFINITY})
                for(double dep:new double[]{0,13})compare(dep,-30,local,.001f,td,-50);
    }
}
