package com.fortegt.obd;
import java.io.*;
import java.util.*;
public class ReviewCheck {
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0]);
        try(BufferedWriter out=new BufferedWriter(new FileWriter(new File(dir,"Telemetry.csv")))){
            DriveMetrics metrics=DriveMetrics.analyze(DriveLog.parts(dir),out);
            System.out.println(metrics.summary());
        }
        try(OutputStream os=new FileOutputStream(new File(dir,"Review.zip"))){DriveLog.zip(dir,os);}
    }
}