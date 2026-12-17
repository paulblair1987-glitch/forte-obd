package com.fortegt.obd;
import java.io.*;
import java.util.Arrays;
/** 12 bounded measurement/rendering pairs. Viewer imports only after local confirmation. */
final class Tiles {
    static final String[] KINDS={"Meter","Digital","History","Arc"};
    static final int[] DEFAULT={12,0,13,5,15,17,14,256,257,6,7,52};
    static final int[] OPTIONS;
    static {OPTIONS=Arrays.copyOf(Profiles.ALL,Profiles.ALL.length+4);OPTIONS[Profiles.ALL.length]=0;
        for(int i=1;i<=3;i++)OPTIONS[Profiles.ALL.length+i]=255+i;}
    static String label(int p){
        switch(p){
            case 0:return "Boost psi · ECU";case 256:return "Engine hp · est.";case 257:return "Wheel hp · est.";
            case 258:return "Gear · reported";case 17:return "Absolute TPS %";case 68:return "Commanded λ";
            case 52:return "Measured λ";case 11:return "MAP psia";case 51:return "BARO psia";
            default:return Profiles.name(p);
        }
    }
    static int pack(int p,int style){
        for(int i=0;i<OPTIONS.length;i++)if(OPTIONS[i]==p&&style>=0&&style<4)return i*4+style;
        throw new IllegalArgumentException();
    }
    static int[] read(DataInputStream in)throws IOException{
        int n=in.readUnsignedByte();
        if(n==0)return null;
        if(n!=12)throw new IOException("Invalid tile count");
        int[] a=new int[n];
        for(int i=0;i<n;i++){a[i]=in.readUnsignedByte();if(a[i]>=4*OPTIONS.length)throw new IOException("Invalid tile");}
        return a;
    }
    static void write(DataOutputStream out,int[] tiles)throws IOException{
        if(tiles==null){out.writeByte(0);return;}
        if(tiles.length!=12)throw new IOException("Invalid layout");
        out.writeByte(12);
        for(int v:tiles){if(v<0||v>=4*OPTIONS.length)throw new IOException("Invalid tile");out.writeByte(v);}
    }
}