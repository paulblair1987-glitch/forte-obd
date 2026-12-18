package android.os;
public final class SystemClock {
  public static volatile Runnable beforeRead;

  public static long elapsedRealtime(){
    Runnable hook = beforeRead;
    if (hook != null) hook.run();
    return System.nanoTime()/1000000L;
  }
}
