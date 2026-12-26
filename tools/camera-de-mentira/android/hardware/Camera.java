package android.hardware;
import java.util.ArrayDeque; import java.util.ArrayList; import java.util.List;
import teste.Mundo;
/** A API antiga de câmera, de mentira. */
public class Camera {
    public static class CameraInfo { public static final int CAMERA_FACING_BACK = 0, CAMERA_FACING_FRONT = 1; public int facing; public int orientation; }
    public interface PreviewCallback { void onPreviewFrame(byte[] data, Camera camera); }
    public interface ErrorCallback { void onError(int error, Camera camera); }
    public class Size { public int width, height; public Size(int w, int h) { width = w; height = h; } }
    public class Parameters {
        Size tamanho = new Size(640, 480); int formato = android.graphics.ImageFormat.NV21;
        public void setPreviewSize(int w, int h) { tamanho = new Size(w, h); } public Size getPreviewSize() { return tamanho; }
        public List<Size> getSupportedPreviewSizes() { List<Size> l = new ArrayList<>(); l.add(new Size(1280, 720)); l.add(new Size(640, 480)); return l; }
        public void setPreviewFormat(int f) { formato = f; } public int getPreviewFormat() { return formato; }
    }
    public static int getNumberOfCameras() { return Mundo.semCameras ? 0 : 1; }
    public static void getCameraInfo(int id, CameraInfo info) { info.facing = CameraInfo.CAMERA_FACING_FRONT; info.orientation = 0; }
    public static Camera open(int id) {
        Mundo.aberturasAntiga++;
        if (Mundo.antigaNaoAbre) throw new RuntimeException("Fail to connect to camera service");
        Camera c = new Camera(); c.fio = (android.os.Looper) Mundo.fioAtual; Mundo.antigaAberta = c; return c;
    }
    private android.os.Looper fio; private Parameters ajustes = new Parameters(); private PreviewCallback quadros; private ErrorCallback erros;
    private final ArrayDeque<byte[]> livres = new ArrayDeque<>(); public boolean solta, parada; private final boolean muda = Mundo.antigaMuda;
    public final void release() { if (solta) return; solta = true; Mundo.fechamentos++; if (Mundo.antigaAberta == this) Mundo.antigaAberta = null; }
    public final void setPreviewTexture(android.graphics.SurfaceTexture t) throws java.io.IOException {}
    public final void startPreview() {
        if (solta) throw new RuntimeException("Camera is being used after Camera.release() was called");
        final Camera eu = this;
        Mundo.agendar(Mundo.demoraDaPrimeira, fio, new Runnable() { public void run() {
            if (eu.solta) return;
            byte[] b = livres.poll();
            if (b != null && quadros != null && !parada && !muda) { java.util.Arrays.fill(b, 0, 640 * 480, (byte) Mundo.brilho); Mundo.quadros++; quadros.onPreviewFrame(b, eu); }
            else if (b != null) livres.add(b);
            Mundo.agendar(Mundo.intervalo, fio, this);
        } });
    }
    public final void stopPreview() {}
    public final void setPreviewCallbackWithBuffer(PreviewCallback cb) { quadros = cb; }
    public final void setErrorCallback(ErrorCallback cb) { erros = cb; }
    public final void addCallbackBuffer(byte[] b) { if (solta) throw new RuntimeException("solta"); livres.add(b); }
    public void setParameters(Parameters p) { ajustes = p; }
    public Parameters getParameters() { return ajustes; }
    // o que o teste pode provocar
    public void erro(final int codigo) { final ErrorCallback e = erros; if (e != null) Mundo.agendar(0, fio, () -> e.onError(codigo, this)); }
}
