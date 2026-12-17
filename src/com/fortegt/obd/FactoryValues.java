package com.fortegt.obd;

final class FactoryValues {
    static Double decode(int i,double v){
        if(Double.isNaN(v)||Double.isInfinite(v))return null;
        switch(i){
            case 0:return v>=0&&v<=400?v:null;
            case 1:if(v!=(int)v||v<Short.MIN_VALUE||v>65535)return null;
                double angle=(short)(int)v/10.0;return Math.abs(angle)<=1080?angle:null;
            case 2:return v>=0&&v<65535?v:null;
            case 3:return v>=0&&v<=254?v:null;
            case 4:return v==(int)v&&v>=0&&v<=7?v:null;
            case 5:return v==0||v==1?v:null;
            case 6:return v>0&&v<=100?v:null;
            default:return null;
        }
    }
}
