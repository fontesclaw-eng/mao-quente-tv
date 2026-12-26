package android.hardware.camera2;
import teste.Mundo;
public final class CameraManager {
    public String[] getCameraIdList() throws CameraAccessException { return Mundo.semCameras ? new String[0] : new String[]{ "/dev/video0" }; }
    public CameraCharacteristics getCameraCharacteristics(String id) throws CameraAccessException { return new CameraCharacteristics(); }
    public void openCamera(String id, final CameraDevice.StateCallback cb, android.os.Handler h) throws CameraAccessException {
        Mundo.aberturasNova++;
        final CameraDevice d = new CameraDevice(cb, h);
        if (Mundo.novaNaoAbre) { d.fechada = true; h.postDelayed(() -> cb.onError(d, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE), 100); return; }
        h.postDelayed(() -> { Mundo.novaAberta = d; cb.onOpened(d); }, 300);
    }
}
