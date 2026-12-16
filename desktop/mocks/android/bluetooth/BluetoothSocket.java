package android.bluetooth;
import java.io.*;
public class BluetoothSocket {
  public boolean fail;
  public InputStream in;
  public ByteArrayOutputStream out = new ByteArrayOutputStream();
  public void connect() throws IOException { if (fail) throw new IOException("mock socket refused"); }
  public void close() throws IOException {in.close();}
  public InputStream getInputStream(){return in;}
  public OutputStream getOutputStream(){return out;}
}
