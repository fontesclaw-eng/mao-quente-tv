package android.os;
public class HandlerThread {
    private final Looper fio = new Looper();
    public HandlerThread(String n) {}
    public void start() {}
    public Looper getLooper() { return fio; }
    public boolean quitSafely() { fio.morto = true; return true; }
}
