package android.util;
public final class Log {
    public static int i(String t, String m) { teste.Mundo.registro.add(m); return 0; }
    public static int w(String t, String m) { teste.Mundo.registro.add(m); return 0; }
    public static int w(String t, String m, Throwable e) { teste.Mundo.registro.add(m + " " + e); return 0; }
    public static int e(String t, String m, Throwable e) { teste.Mundo.registro.add(m + " " + e); return 0; }
}
