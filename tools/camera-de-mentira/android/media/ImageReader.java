package android.media;
public class ImageReader implements AutoCloseable {
    public interface OnImageAvailableListener { void onImageAvailable(ImageReader reader); }
    private final int w, h; private OnImageAvailableListener ouvinte; private android.os.Handler mao; private boolean temQuadro; public boolean fechado; private final android.view.Surface saida = new android.view.Surface(this);
    private ImageReader(int w, int h) { this.w = w; this.h = h; }
    public static ImageReader newInstance(int w, int h, int formato, int max) { return new ImageReader(w, h); }
    public void setOnImageAvailableListener(OnImageAvailableListener l, android.os.Handler h) { ouvinte = l; mao = h; }
    public android.view.Surface getSurface() { return saida; }
    public Image acquireLatestImage() { if (fechado) throw new IllegalStateException("ImageReader closed"); if (!temQuadro) return null; temQuadro = false; return new Image(w, h, teste.Mundo.brilho, teste.Mundo.agora); }
    public void close() { fechado = true; }
    /** A câmera de mentira entrega um quadro: o aviso entra na fila do fio, como no Android. */
    public void entregar() { if (fechado || ouvinte == null) return; temQuadro = true; teste.Mundo.quadros++; final OnImageAvailableListener l = ouvinte; mao.post(() -> { if (!fechado) l.onImageAvailable(this); }); }
}
