package android.content;
import java.util.HashMap; import java.util.Map;
public class Context {
    public static final String CAMERA_SERVICE = "camera"; public static final int MODE_PRIVATE = 0;
    private static final Map<String, String> guardado = new HashMap<>();
    private final android.hardware.camera2.CameraManager gerente = new android.hardware.camera2.CameraManager();
    public Context getApplicationContext() { return this; }
    public Object getSystemService(String nome) { return CAMERA_SERVICE.equals(nome) ? gerente : null; }
    public SharedPreferences getSharedPreferences(String nome, int modo) {
        return new SharedPreferences() {
            // Como no Android de verdade, que guarda as preferências em XML alinhado: um texto que termina em quebra de
            // linha volta da leitura com espaços de alinhamento depois dela.
            public String getString(String k, String d) { String v = guardado.get(nome + "/" + k); return v == null ? d : v.endsWith("\n") ? v + "    " : v; }
            public Editor edit() { return new Editor() { public Editor putString(String k, String v) { guardado.put(nome + "/" + k, v); return this; } public void apply() {} }; }
        };
    }
}
