package android.hardware.camera2;
public final class CameraCharacteristics extends CameraMetadata {
    public static final class Key<T> { final String nome; Key(String n) { nome = n; } }
    public static final Key<Integer> LENS_FACING = new Key<>("lado"), SENSOR_ORIENTATION = new Key<>("giro");
    public static final Key<android.hardware.camera2.params.StreamConfigurationMap> SCALER_STREAM_CONFIGURATION_MAP = new Key<>("mapa");
    @SuppressWarnings("unchecked")
    public <T> T get(Key<T> k) {
        if (k == (Object) LENS_FACING) return (T) Integer.valueOf(LENS_FACING_EXTERNAL);
        if (k == (Object) SENSOR_ORIENTATION) return (T) Integer.valueOf(0);
        return (T) new android.hardware.camera2.params.StreamConfigurationMap();
    }
}
