package android.hardware.camera2;
public abstract class CameraCaptureSession implements AutoCloseable {
    public static abstract class StateCallback { public abstract void onConfigured(CameraCaptureSession s); public abstract void onConfigureFailed(CameraCaptureSession s); }
    public static abstract class CaptureCallback {}
    public abstract int setRepeatingRequest(CaptureRequest r, CaptureCallback cb, android.os.Handler h) throws CameraAccessException;
    public abstract void close();
}
