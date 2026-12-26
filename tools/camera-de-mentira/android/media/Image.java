package android.media;
import java.nio.ByteBuffer;
public class Image implements AutoCloseable {
    public static class Plane { final ByteBuffer b; final int linha; Plane(ByteBuffer b, int linha) { this.b = b; this.linha = linha; }
        public ByteBuffer getBuffer() { return b; } public int getRowStride() { return linha; } public int getPixelStride() { return 1; } }
    private final int w, h; private final Plane[] planos; private final long quando; public boolean fechada;
    Image(int w, int h, int brilho, long quando) {
        this.w = w; this.h = h; this.quando = quando;
        byte[] y = new byte[w * h]; java.util.Arrays.fill(y, (byte) brilho);
        planos = new Plane[]{ new Plane(ByteBuffer.wrap(y), w) };
    }
    public Plane[] getPlanes() { if (fechada) throw new IllegalStateException("Image is already closed"); return planos; }
    public int getWidth() { return w; } public int getHeight() { return h; } public long getTimestamp() { return quando * 1_000_000L; }
    public void close() { fechada = true; }
}
