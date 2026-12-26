package app.maoquente.tv;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.util.Size;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;

/**
 * Lê a câmera direto pelo Android, para as TVs em que o WebView não a enxerga (em algumas, a câmera
 * aparece para o sistema com um nome como "/dev/video0", e a página não recebe câmera nenhuma).
 *
 * O jogo só precisa de uma imagem pequena em tons de cinza: cada quadro da câmera é reduzido aqui mesmo
 * para a grade que a página pede (por exemplo 128 x 72), já espelhado e recortado no formato da tela.
 * A página busca o quadro mais recente quando quer. Nada é guardado nem sai do aparelho.
 *
 * São dois caminhos: a Camera2, que é a de hoje, e a API antiga de câmera como reserva. Se a Camera2 der
 * erro ou ficar alguns segundos sem entregar imagem, o app passa sozinho para a antiga.
 */
@SuppressWarnings("deprecation")   // a API antiga de câmera é a reserva de propósito
final class CameraNativa {
    static final int AUTOMATICO = 0;       // Camera2 e, se ela falhar, a API antiga
    static final int SO_ANTIGA = 1;        // os três de baixo existem para o teste automático exercitar cada caminho
    static final int SO_NOVA = 2;
    static final int TESTE_DA_TROCA = 3;   // como o automático, mas fingindo que a Camera2 abre e não entrega imagem

    private static final String TAG = "MaoQuente";
    private static final long ESPERA_DA_IMAGEM = 8000;      // sem imagem da Camera2 depois disso, vale a reserva (uma câmera retrátil leva alguns segundos para subir)
    private static final long FOLGA_ENTRE_CAMINHOS = 700;   // tempo para o sistema soltar a câmera antes de reabri-la

    /** Para a tela de diagnóstico e para a página saber como foi. Começa com "erro" quando nenhum caminho deu certo. */
    static volatile String estado = "desligada";

    private final Context contexto;
    private final Object trava = new Object();

    // Tudo daqui até "contadosDesde" só é lido ou mudado com a trava na mão.
    private int geracao;              // muda a cada ligar e desligar: avisos atrasados de uma câmera anterior se reconhecem e saem
    private HandlerThread fio;
    private CameraDevice aparelho;
    private CameraCaptureSession sessao;
    private ImageReader leitor;
    private android.hardware.Camera antiga;
    private SurfaceTexture textura;
    private boolean novaFalhou;
    private boolean novaMuda;         // só no teste da troca: os quadros da Camera2 são jogados fora
    private String descricao = "";    // por exemplo "Camera2, /dev/video0, 640×480"
    private String ressalva = "";     // por que a Camera2 falhou, quando a imagem vem da API antiga
    private String tropeco = "";      // último erro ao ler um quadro
    private int giro;                 // quanto girar a imagem do sensor para ela ficar em pé (0 nas câmeras de TV)
    private boolean espelhar = true;  // como num espelho, a não ser em câmera traseira
    private byte[] grade = new byte[0];   // último quadro reduzido
    private int gradeL;
    private int gradeA;
    private int numero;               // cresce a cada quadro reduzido
    private long instante;            // milissegundos do relógio da câmera
    private int contados;
    private long contadosDesde;
    private int amostras = 3;         // quantas amostras por lado cada ponto da grade tira da imagem
    private int[] parteX;             // tabelas de endereços das amostras (veja prepararTabelas)
    private int[] parteY;
    private long chaveDasTabelas;

    private volatile int pedidaL = 128;   // grade que a página pediu por último
    private volatile int pedidaA = 72;
    private byte[] plano = new byte[0];   // cópia do plano de brilho do quadro; só o fio da câmera mexe nela

    CameraNativa(Context contexto) {
        this.contexto = contexto.getApplicationContext();
    }

    /**
     * Começa a abrir a câmera, sem esperar por ela: a página acompanha pelo "estado" e por "quadro".
     * "tela" é quanto a tela está girada (0 numa TV).
     */
    void ligar(final int caminho, final int tela) {
        desligar();
        final int minha;
        final Handler mao;
        synchronized (trava) {
            minha = ++geracao;
            fio = new HandlerThread("camera-do-app");
            fio.start();
            mao = new Handler(fio.getLooper());
            novaFalhou = false;
            novaMuda = caminho == TESTE_DA_TROCA;
            descricao = "";
            ressalva = "";
            tropeco = "";
            numero = 0;
            gradeL = 0;
            gradeA = 0;
            contados = 0;
            contadosDesde = SystemClock.elapsedRealtime();
        }
        estado = "abrindo";
        mao.post(() -> {
            if (caminho == SO_ANTIGA) abrirAntiga(minha, mao, tela, 0);
            else abrirNova(minha, mao, tela, caminho != SO_NOVA);
        });
    }

    private boolean vale(int minha) {
        synchronized (trava) {
            return geracao == minha;
        }
    }

    /* ---------- Camera2 ---------- */

    private void abrirNova(final int minha, final Handler mao, final int tela, final boolean comReserva) {
        try {
            CameraManager gerente = (CameraManager) contexto.getSystemService(Context.CAMERA_SERVICE);
            if (gerente == null) throw new IllegalStateException("serviço de câmera ausente");
            String[] ids = gerente.getCameraIdList();
            if (ids.length == 0) throw new IllegalStateException("o Android não lista nenhuma câmera");
            final String id = escolher(gerente, ids);
            CameraCharacteristics dados = gerente.getCameraCharacteristics(id);
            StreamConfigurationMap mapa = dados.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] tamanhos = mapa == null ? null : mapa.getOutputSizes(ImageFormat.YUV_420_888);
            if (tamanhos == null || tamanhos.length == 0) throw new IllegalStateException("a câmera " + id + " não oferece imagem em YUV");
            final Size tamanho = escolherTamanho(tamanhos);
            Integer orientacao = dados.get(CameraCharacteristics.SENSOR_ORIENTATION);
            Integer lado = dados.get(CameraCharacteristics.LENS_FACING);
            final String qual = "Camera2, " + id + ", " + tamanho.getWidth() + "×" + tamanho.getHeight();
            final ImageReader novo = ImageReader.newInstance(tamanho.getWidth(), tamanho.getHeight(), ImageFormat.YUV_420_888, 2);
            synchronized (trava) {
                if (geracao != minha) {
                    novo.close();
                    return;
                }
                leitor = novo;
                giro = emPe(orientacao == null ? 0 : orientacao, lado, tela);
                espelhar = lado == null || lado != CameraMetadata.LENS_FACING_BACK;
                descricao = qual;
            }
            novo.setOnImageAvailableListener(origem -> quadroDaNova(origem, minha), mao);
            estado = "abrindo (" + qual + ")";
            Log.i(TAG, "câmera pelo app: " + estado);
            gerente.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice aberta) {
                    configurar(aberta, novo, qual, minha, mao, tela, comReserva);
                }

                @Override
                public void onDisconnected(CameraDevice aberta) {
                    fechar(aberta);
                    falhaDaNova(minha, mao, tela, comReserva, "a câmera foi desconectada");
                }

                @Override
                public void onError(CameraDevice aberta, int codigo) {
                    fechar(aberta);
                    falhaDaNova(minha, mao, tela, comReserva, "a câmera avisou o erro " + codigo);
                }
            }, mao);
            mao.postDelayed(() -> {
                String ultimo;
                synchronized (trava) {
                    if (geracao != minha || novaFalhou || numero > 0) return;
                    ultimo = tropeco;
                }
                falhaDaNova(minha, mao, tela, comReserva, "sem imagem em " + ESPERA_DA_IMAGEM / 1000 + " s" + (ultimo.isEmpty() ? "" : ", " + ultimo));
            }, ESPERA_DA_IMAGEM);
        } catch (Throwable e) {
            falhaDaNova(minha, mao, tela, comReserva, curto(e));
        }
    }

    private void configurar(final CameraDevice aberta, final ImageReader destino, final String qual,
                            final int minha, final Handler mao, final int tela, final boolean comReserva) {
        boolean atrasada;
        synchronized (trava) {
            atrasada = geracao != minha || leitor != destino;
            if (!atrasada) aparelho = aberta;
        }
        if (atrasada) {   // desligaram, ou a reserva já assumiu, enquanto a câmera abria
            fechar(aberta);
            return;
        }
        try {
            aberta.createCaptureSession(Collections.singletonList(destino.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession pronta) {
                    try {
                        synchronized (trava) {
                            if (geracao != minha || aparelho != aberta) return;
                            sessao = pronta;
                        }
                        CaptureRequest.Builder pedido = aberta.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        pedido.addTarget(destino.getSurface());
                        pronta.setRepeatingRequest(pedido.build(), null, mao);
                        estado = "ligada (" + qual + "), esperando a primeira imagem";
                        Log.i(TAG, "câmera pelo app: " + estado);
                    } catch (Throwable e) {
                        falhaDaNova(minha, mao, tela, comReserva, "pedido de imagens: " + curto(e));
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession recusada) {
                    falhaDaNova(minha, mao, tela, comReserva, "a câmera recusou a configuração");
                }
            }, mao);
        } catch (Throwable e) {
            falhaDaNova(minha, mao, tela, comReserva, "configuração: " + curto(e));
        }
    }

    /** A Camera2 não serviu: fecha o que ela abriu e, se houver reserva, passa para a API antiga. */
    private void falhaDaNova(final int minha, final Handler mao, final int tela, boolean comReserva, String motivo) {
        final CameraCaptureSession s;
        final CameraDevice a;
        final ImageReader l;
        synchronized (trava) {
            if (geracao != minha || novaFalhou) return;
            novaFalhou = true;
            ressalva = motivo;
            s = sessao;
            a = aparelho;
            l = leitor;
            sessao = null;
            aparelho = null;
            leitor = null;
        }
        fechar(s);
        fechar(a);
        fechar(l);
        Log.w(TAG, "câmera pelo app: a Camera2 falhou: " + motivo);
        if (!comReserva) {
            estado = "erro: Camera2: " + motivo;
            return;
        }
        estado = "a Camera2 falhou (" + motivo + "); tentando a API antiga";
        mao.postDelayed(() -> abrirAntiga(minha, mao, tela, 0), FOLGA_ENTRE_CAMINHOS);
    }

    private void quadroDaNova(ImageReader origem, int minha) {
        Image imagem = null;
        try {
            imagem = origem.acquireLatestImage();
            if (imagem == null) return;
            synchronized (trava) {
                if (novaMuda) return;
            }
            Image.Plane brilho = imagem.getPlanes()[0];
            ByteBuffer dados = brilho.getBuffer();
            int total = dados.remaining();
            if (plano.length < total) plano = new byte[total];
            dados.get(plano, 0, total);
            reduzir(plano, total, brilho.getRowStride(), brilho.getPixelStride(), imagem.getWidth(), imagem.getHeight(),
                    imagem.getTimestamp() / 1_000_000L, minha);
        } catch (Throwable e) {   // a câmera fechou no meio da leitura, ou um quadro veio estranho: o próximo resolve
            String erro = curto(e);
            synchronized (trava) {
                if (geracao == minha) tropeco = erro;
            }
        } finally {
            fechar(imagem);
        }
    }

    /** Prefere a câmera que olha para a pessoa: frontal, depois externa (a das TVs), depois a que houver. */
    private static String escolher(CameraManager gerente, String[] ids) {
        String externa = null;
        for (String id : ids) {
            try {
                Integer lado = gerente.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (lado != null && lado == CameraMetadata.LENS_FACING_FRONT) return id;
                if (lado != null && lado == CameraMetadata.LENS_FACING_EXTERNAL && externa == null) externa = id;
            } catch (Throwable e) {
                // segue para a próxima
            }
        }
        return externa != null ? externa : ids[0];
    }

    private static Size escolherTamanho(Size[] tamanhos) {
        Size melhor = tamanhos[0];
        long menor = Long.MAX_VALUE;
        for (Size t : tamanhos) {
            long d = distancia(t.getWidth(), t.getHeight());
            if (d < menor) {
                menor = d;
                melhor = t;
            }
        }
        return melhor;
    }

    /** O jogo usa uma imagem pequena: o tamanho mais perto de 640 x 400 dá folga sem pesar. */
    private static long distancia(int largura, int altura) {
        return Math.abs((long) largura * altura - 640L * 400L) + (largura < 320 ? 10_000_000L : 0L);
    }

    /** Quanto girar a imagem do sensor, no sentido do relógio, para ela ficar em pé na tela. */
    private static int emPe(int sensor, Integer lado, int tela) {
        int base = ((sensor % 360) + 360) % 360;
        if (base % 90 != 0) return 0;
        if (lado == null || lado == CameraMetadata.LENS_FACING_EXTERNAL) return base;   // câmera avulsa não gira junto com a tela
        if (lado == CameraMetadata.LENS_FACING_FRONT) return (base + tela) % 360;
        return (base - tela + 360) % 360;
    }

    /* ---------- API antiga ---------- */

    private void abrirAntiga(final int minha, final Handler mao, final int tela, final int tentativa) {
        if (!vale(minha)) return;
        android.hardware.Camera camera = null;
        SurfaceTexture destino = null;
        try {
            int quantas = android.hardware.Camera.getNumberOfCameras();
            if (quantas == 0) throw new IllegalStateException("nenhuma câmera listada");
            int indice = 0;
            android.hardware.Camera.CameraInfo info = new android.hardware.Camera.CameraInfo();
            for (int i = 0; i < quantas; i++) {
                android.hardware.Camera.getCameraInfo(i, info);
                if (info.facing == android.hardware.Camera.CameraInfo.CAMERA_FACING_FRONT) {
                    indice = i;
                    break;
                }
            }
            android.hardware.Camera.getCameraInfo(indice, info);
            camera = android.hardware.Camera.open(indice);   // aberta neste fio: é nele que os quadros chegam
            if (camera == null) throw new IllegalStateException("a câmera " + indice + " não abriu");
            android.hardware.Camera.Parameters ajustes = camera.getParameters();
            android.hardware.Camera.Size melhor = null;
            long menor = Long.MAX_VALUE;
            List<android.hardware.Camera.Size> oferta = ajustes.getSupportedPreviewSizes();
            if (oferta != null) {
                for (android.hardware.Camera.Size t : oferta) {
                    long d = distancia(t.width, t.height);
                    if (d < menor) {
                        menor = d;
                        melhor = t;
                    }
                }
            }
            if (melhor != null) {
                try {
                    ajustes.setPreviewSize(melhor.width, melhor.height);
                    ajustes.setPreviewFormat(ImageFormat.NV21);
                    camera.setParameters(ajustes);
                } catch (RuntimeException e) {
                    // fica com o tamanho que a câmera já tinha
                }
            }
            ajustes = camera.getParameters();
            final int largura = ajustes.getPreviewSize().width;
            final int altura = ajustes.getPreviewSize().height;
            // O quadro começa pelo plano de brilho, uma linha depois da outra; no formato YV12 as linhas são arredondadas para 16.
            final int passo = ajustes.getPreviewFormat() == ImageFormat.YV12 ? (largura + 15) / 16 * 16 : largura;
            destino = new SurfaceTexture(10);   // a API antiga exige um destino para a imagem; este não aparece na tela
            camera.setPreviewTexture(destino);
            int bytes = passo * altura * 2;
            camera.addCallbackBuffer(new byte[bytes]);
            camera.addCallbackBuffer(new byte[bytes]);
            camera.setPreviewCallbackWithBuffer((dados, origem) -> {
                if (dados == null) return;
                reduzir(dados, dados.length, passo, 1, largura, altura, SystemClock.elapsedRealtime(), minha);
                try {
                    origem.addCallbackBuffer(dados);
                } catch (RuntimeException e) {
                    // a câmera já foi solta
                }
            });
            final String qual = "API antiga, câmera " + indice + ", " + largura + "×" + altura;
            final String porque;
            synchronized (trava) {
                if (geracao != minha) throw new IllegalStateException("desligada no meio do caminho");
                antiga = camera;
                textura = destino;
                giro = emPe(info.orientation, info.facing == android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK
                        ? CameraMetadata.LENS_FACING_BACK : CameraMetadata.LENS_FACING_FRONT, tela);
                espelhar = info.facing != android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK;
                descricao = qual;
                porque = ressalva;
            }
            camera.startPreview();
            estado = "ligada (" + qual + "), esperando a primeira imagem" + (porque.isEmpty() ? "" : "; a Camera2 falhou: " + porque);
            Log.i(TAG, "câmera pelo app: " + estado);
        } catch (Throwable e) {
            final String porque;
            synchronized (trava) {
                if (antiga == camera) antiga = null;
                if (textura == destino) textura = null;
                porque = ressalva;
            }
            soltarAntiga(camera, destino);
            if (!vale(minha)) return;
            if (tentativa == 0) {   // o sistema às vezes ainda está soltando a câmera: uma segunda chance, um pouco depois
                mao.postDelayed(() -> abrirAntiga(minha, mao, tela, 1), 1200);
                return;
            }
            estado = "erro: " + (porque.isEmpty() ? "" : "Camera2: " + porque + "; ") + "API antiga: " + curto(e);
            Log.w(TAG, "câmera pelo app: " + estado);
        }
    }

    private static void soltarAntiga(android.hardware.Camera camera, SurfaceTexture destino) {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
            } catch (Throwable e) {
                // já estava solta
            }
            try {
                camera.stopPreview();
            } catch (Throwable e) {
                // idem
            }
            try {
                camera.release();
            } catch (Throwable e) {
                // idem
            }
        }
        if (destino != null) {
            try {
                destino.release();
            } catch (Throwable e) {
                // idem
            }
        }
    }

    /* ---------- do quadro da câmera para a grade do jogo ---------- */

    /**
     * Reduz o plano de brilho para a grade pedida: gira se o sensor estiver deitado, recorta no formato da grade e espelha.
     * "dados" traz uma linha da imagem a cada "passoLinha" bytes e um ponto a cada "passoPonto".
     *
     * Cada ponto da grade é a média de todos os pontos da imagem que caem nele (até 6 x 6): com pouca luz a imagem
     * da câmera é ruidosa, e essa média é o que deixa o jogo enxergar uma mão de pouco contraste.
     */
    private void reduzir(byte[] dados, int total, int passoLinha, int passoPonto, int largura, int altura, long quando, int minha) {
        final int gl = pedidaL;
        final int ga = pedidaA;
        synchronized (trava) {
            if (geracao != minha) return;   // quadro atrasado de uma câmera que já foi desligada
            if (grade.length < gl * ga) grade = new byte[gl * ga];
            prepararTabelas(passoLinha, passoPonto, largura, altura, gl, ga);
            final int a = amostras;
            final int[] px = parteX;
            final int[] py = parteY;
            final int divisor = a * a;
            long claridade = 0;
            for (int gy = 0; gy < ga; gy++) {
                final int by = gy * a;
                for (int gx = 0; gx < gl; gx++) {
                    final int bx = gx * a;
                    int soma = 0;
                    for (int j = 0; j < a; j++) {
                        final int linha = py[by + j];
                        for (int i = 0; i < a; i++) {
                            final int indice = linha + px[bx + i];
                            if (indice < total) soma += dados[indice] & 0xFF;
                        }
                    }
                    int ponto = soma / divisor;
                    grade[gy * gl + gx] = (byte) ponto;
                    claridade += ponto;
                }
            }
            gradeL = gl;
            gradeA = ga;
            instante = quando;
            numero++;
            contados++;
            long agora = SystemClock.elapsedRealtime();
            boolean primeira = numero == 1;
            if (primeira || agora - contadosDesde >= 2000) {
                String ritmo = primeira ? "primeira imagem" : Math.round(contados * 1000f / (agora - contadosDesde)) + " quadros/s";
                // O brilho médio denuncia uma câmera que abriu mas está tapada ou ainda recolhida: a imagem vem toda escura.
                estado = "ligada (" + descricao + "), " + ritmo + ", brilho " + claridade / (gl * ga) + " de 255"
                        + (ressalva.isEmpty() ? "" : "; a Camera2 falhou: " + ressalva);
                if (primeira) Log.i(TAG, "câmera pelo app: " + estado);
                contados = 0;
                contadosDesde = agora;
            }
        }
    }

    /**
     * De que byte do quadro sai cada amostra de cada ponto da grade. O endereço de uma amostra é a soma de duas parcelas,
     * uma que só depende da coluna da grade e outra que só depende da linha (isso vale também com a imagem girada),
     * então duas tabelas pequenas bastam. Elas só são refeitas quando muda o tamanho da imagem, a grade ou o giro.
     */
    private void prepararTabelas(int passoLinha, int passoPonto, int largura, int altura, int gl, int ga) {
        final long chave = ((long) largura << 48) ^ ((long) altura << 36) ^ ((long) passoLinha << 20) ^ ((long) passoPonto << 16)
                ^ ((long) gl << 8) ^ ga ^ ((long) giro << 56) ^ (espelhar ? 1L << 63 : 0L);
        if (chave == chaveDasTabelas && parteX != null) return;
        boolean deitado = giro == 90 || giro == 270;
        float emPeL = deitado ? altura : largura;      // tamanho da imagem depois de posta em pé
        float emPeA = deitado ? largura : altura;
        float formato = (float) gl / ga;
        float recorteL;
        float recorteA;
        if (emPeL / emPeA > formato) {
            recorteA = emPeA;
            recorteL = emPeA * formato;
        } else {
            recorteL = emPeL;
            recorteA = emPeL / formato;
        }
        float x0 = (emPeL - recorteL) / 2f;
        float y0 = (emPeA - recorteA) / 2f;
        float celulaL = recorteL / gl;
        float celulaA = recorteA / ga;
        int a = (int) Math.ceil(Math.min(celulaL, celulaA));
        a = a < 3 ? 3 : (a > 6 ? 6 : a);
        int[] px = new int[gl * a];
        int[] py = new int[ga * a];
        for (int gx = 0; gx < gl; gx++) {
            int coluna = espelhar ? gl - 1 - gx : gx;
            for (int i = 0; i < a; i++) {
                int x = (int) (x0 + (coluna + (i + 0.5f) / a) * celulaL);   // coluna na imagem em pé
                int v;
                if (giro == 90) v = limite(altura - 1 - x, altura) * passoLinha;
                else if (giro == 180) v = limite(largura - 1 - x, largura) * passoPonto;
                else if (giro == 270) v = limite(x, altura) * passoLinha;
                else v = limite(x, largura) * passoPonto;
                px[gx * a + i] = v;
            }
        }
        for (int gy = 0; gy < ga; gy++) {
            for (int j = 0; j < a; j++) {
                int y = (int) (y0 + (gy + (j + 0.5f) / a) * celulaA);        // linha na imagem em pé
                int v;
                if (giro == 90) v = limite(y, largura) * passoPonto;
                else if (giro == 180) v = limite(altura - 1 - y, altura) * passoLinha;
                else if (giro == 270) v = limite(largura - 1 - y, largura) * passoPonto;
                else v = limite(y, altura) * passoLinha;
                py[gy * a + j] = v;
            }
        }
        amostras = a;
        parteX = px;
        parteY = py;
        chaveDasTabelas = chave;
    }

    private static int limite(int v, int tamanho) {
        return v < 0 ? 0 : (v >= tamanho ? tamanho - 1 : v);
    }

    /**
     * O quadro mais recente, se for mais novo que o de número "depoisDe" e tiver o tamanho pedido:
     * "número,largura,altura,milissegundos,pontos em base64". Senão, texto vazio.
     */
    String quadro(int depoisDe, int largura, int altura) {
        if (largura >= 16 && altura >= 16 && largura <= 512 && altura <= 512) {
            pedidaL = largura;
            pedidaA = altura;
        }
        synchronized (trava) {
            if (numero == 0 || numero == depoisDe || gradeL != largura || gradeA != altura) return "";
            return numero + "," + gradeL + "," + gradeA + "," + instante + "," + Base64.encodeToString(grade, 0, gradeL * gradeA, Base64.NO_WRAP);
        }
    }

    void desligar() {
        final CameraCaptureSession s;
        final CameraDevice a;
        final ImageReader l;
        final android.hardware.Camera c;
        final SurfaceTexture t;
        final HandlerThread f;
        synchronized (trava) {
            geracao++;
            s = sessao;
            a = aparelho;
            l = leitor;
            c = antiga;
            t = textura;
            f = fio;
            sessao = null;
            aparelho = null;
            leitor = null;
            antiga = null;
            textura = null;
            fio = null;
            numero = 0;
        }
        if (f == null) return;   // não havia câmera ligada nem abrindo
        fechar(s);
        fechar(a);
        fechar(l);
        soltarAntiga(c, t);
        f.quitSafely();
        String antes = estado;
        if (!antes.startsWith("desligada")) estado = "desligada (antes: " + antes + ")";   // o diagnóstico ainda mostra como foi a última vez
        Log.i(TAG, "câmera pelo app: desligada");
    }

    private static void fechar(AutoCloseable coisa) {
        try {
            if (coisa != null) coisa.close();
        } catch (Throwable e) {
            // já estava fechada
        }
    }

    private static String curto(Throwable e) {
        String m = e.getMessage();
        if (m != null && m.length() > 70) m = m.substring(0, 70);
        return e.getClass().getSimpleName() + (m == null ? "" : " (" + m + ")");
    }
}
