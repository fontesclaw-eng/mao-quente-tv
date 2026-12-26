package android.os;
public class Handler {
    private final Looper fio;
    public Handler(Looper l) { fio = l; }
    public final boolean post(Runnable r) { teste.Mundo.agendar(0, fio, r); return true; }
    public final boolean postDelayed(Runnable r, long ms) { teste.Mundo.agendar(ms, fio, r); return true; }
    public Looper getLooper() { return fio; }
}
