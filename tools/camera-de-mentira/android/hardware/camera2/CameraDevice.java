package android.hardware.camera2;
import teste.Mundo;
/** Câmera de mentira: abre, configura e entrega um quadro a cada "intervalo" enquanto não for fechada nem parada pelo teste. */
public class CameraDevice implements AutoCloseable {
    public static final int TEMPLATE_PREVIEW = 1;
    public static abstract class StateCallback {
        public static final int ERROR_CAMERA_IN_USE = 1, ERROR_MAX_CAMERAS_IN_USE = 2, ERROR_CAMERA_DISABLED = 3, ERROR_CAMERA_DEVICE = 4, ERROR_CAMERA_SERVICE = 5;
        public abstract void onOpened(CameraDevice d); public abstract void onDisconnected(CameraDevice d); public abstract void onError(CameraDevice d, int e);
    }
    public final StateCallback aviso; public final android.os.Handler mao; public boolean fechada, parada, muda; public int fechadas;
    CameraDevice(StateCallback aviso, android.os.Handler mao) { this.aviso = aviso; this.mao = mao; this.muda = Mundo.novaMuda; }
    public void close() { fechadas++; if (fechada) return; fechada = true; Mundo.fechamentos++; if (Mundo.novaAberta == this) Mundo.novaAberta = null; }
    public void createCaptureSession(java.util.List<android.view.Surface> saidas, final CameraCaptureSession.StateCallback cb, android.os.Handler h) throws CameraAccessException {
        if (fechada) throw new IllegalStateException("CameraDevice was already closed");
        final android.media.ImageReader leitor = saidas.get(0).dono; final CameraDevice eu = this;
        final CameraCaptureSession s = new CameraCaptureSession() {
            public int setRepeatingRequest(CaptureRequest r, CaptureCallback c, android.os.Handler hh) throws CameraAccessException {
                if (fechada) throw new IllegalStateException("Session has been closed");
                Mundo.agendar(Mundo.demoraDaPrimeira, mao.getLooper(), new Runnable() { public void run() {
                    if (eu.fechada) return;
                    if (!eu.parada && !eu.muda) leitor.entregar();
                    Mundo.agendar(Mundo.intervalo, mao.getLooper(), this);
                } });
                return 1;
            }
            public void close() {}
        };
        h.postDelayed(() -> { if (!fechada) cb.onConfigured(s); }, 60);
    }
    public CaptureRequest.Builder createCaptureRequest(int modelo) throws CameraAccessException { return new CaptureRequest.Builder(); }
    // o que o teste pode provocar
    public void erro(final int codigo) { mao.post(() -> aviso.onError(this, codigo)); }
    public void desconectar() { mao.post(() -> aviso.onDisconnected(this)); }
}
