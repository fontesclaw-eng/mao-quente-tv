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
 * erro ou ficar alguns segundos sem entregar imagem ao ligar, o app passa sozinho para a antiga.
 *
 * Se a câmera vinha entregando imagem e para no meio do jogo (ela avisa um erro, é desconectada, ou a imagem
 * simplesmente deixa de chegar), o app a religa pelo mesmo caminho. Poucas vezes: uma câmera retrátil sobe e
 * desce a cada religada, e não deve ficar nesse vaivém. Tudo isso fica anotado no Historico.
 */
@SuppressWarnings("deprecation")   // a API antiga de câmera é a reserva de propósito
final class CameraNativa {
    static final int AUTOMATICO = 0;       // Camera2 e, se ela falhar, a API antiga
    static final int SO_ANTIGA = 1;        // os três de baixo existem para o teste automático exercitar cada caminho
    static final int SO_NOVA = 2;
    static final int TESTE_DA_TROCA = 3;   // como o automático, mas fingindo que a Camera2 abre e não entrega imagem
    static final int TESTE_DA_QUEDA = 4;   // como o automático, mas com um erro de mentira da câmera depois de alguns quadros
    static final int TESTE_DA_PARADA = 5;  // como o automático, mas a imagem deixa de chegar depois de alguns quadros

    private static final String TAG = "MaoQuente";
    private static final long ESPERA_DA_IMAGEM = 8000;      // sem imagem da Camera2 depois disso, vale a reserva (uma câmera retrátil leva alguns segundos para subir)
    private static final long ESPERA_DA_ANTIGA = 12000;     // a reserva espera mais: é a última chance, e a câmera retrátil pode ter descido na troca
    private static final long FOLGA_ENTRE_CAMINHOS = 700;   // tempo para o sistema soltar a câmera antes de reabri-la
    private static final long PARADA = 3000;                // imagem que vinha chegando e some por mais que isso: a câmera parou
    private static final long VOLTA_DO_VIGIA = 1000;        // de quanto em quanto tempo o vigia confere se a imagem continua chegando
    private static final long FOLGA_DA_RELIGADA = 1200;     // entre fechar a câmera que parou e abri-la de novo
    private static final int MAX_RELIGADAS = 2;             // religadas seguidas dentro da janela abaixo; depois disso o app desiste e avisa
    private static final long JANELA_DAS_RELIGADAS = 120000;
    private static final int MAX_NA_LONGA = 6;              // e dentro de meia hora: uma câmera que cai sem parar não fica no sobe e desce
    private static final long JANELA_LONGA = 30 * 60000;
    private static final int MAX_RODADAS = 2;               // na religada, se a câmera nem aparece para o Android, o app espera e tenta de novo este tanto de vezes
    private static final long ESPERA_DA_RODADA = 4000;
    private static final long RODADA_RAPIDA = 6000;         // só há nova rodada se a anterior falhou depressa (câmera ausente); câmera que abre e fica muda não melhora insistindo
    private static final int QUADROS_DO_TESTE = 40;         // nos testes da queda e da parada, quantos quadros chegam antes do defeito de mentira

    /** Para a tela de diagnóstico e para a página saber como foi. Começa com "erro" quando nenhum caminho deu certo. */
    static volatile String estado = "desligada";

    private final Context contexto;
    private final Object trava = new Object();

    // Tudo daqui até "contadosDesde" só é lido ou mudado com a trava na mão.
    private int geracao;              // muda a cada ligar e desligar: avisos atrasados de uma câmera anterior se reconhecem e saem
    private int abertura;             // muda a cada tentativa de abrir a câmera, e quando a tentativa acaba: avisos dela que chegarem depois saem
    private int numeroNaAbertura;     // quanto valia "numero" quando a tentativa atual começou: se cresceu, ela já entregou imagem
    private boolean encerrada;        // a câmera não ligou, ou parou e não voltou: nada mais acontece até um novo "ligar"
    private boolean religando;        // a câmera parou no meio do jogo e está sendo reaberta
    private boolean suspeita;         // o vigia viu a imagem parada na volta anterior
    private long ligadaEm;            // relógio do aparelho no "ligar"
    private long ultimoQuadro;        // no último quadro reduzido
    private long parouEm;             // quando a câmera parou no meio do jogo
    private int religadas;            // quantas vezes foi religada desde "religadasDesde"
    private long religadasDesde;
    private int religadasNaLonga;     // e desde "longaDesde"
    private long longaDesde;
    private int rodadas;              // rodadas a mais já gastas na religada em curso
    private long rodadaDesde;         // quando começou a rodada em curso
    private boolean rodadaPelaAntiga; // por qual caminho a religada em curso reabre a câmera
    private boolean rodadaComReserva;
    private int teste;                // TESTE_DA_QUEDA ou TESTE_DA_PARADA enquanto o defeito de mentira ainda não aconteceu
    private float brilhoHabitual = -1;   // média lenta do brilho da imagem, para notar quando ela escurece de repente
    private int forasDoHabitual;
    private boolean escureceu;
    private HandlerThread fio;
    private CameraDevice aparelho;
    private CameraCaptureSession sessao;
    private ImageReader leitor;
    private android.hardware.Camera antiga;
    private SurfaceTexture textura;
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
        desligar("para ligar de novo");
        final int minha;
        final Handler mao;
        final boolean comReserva = caminho != SO_NOVA;
        synchronized (trava) {
            minha = ++geracao;
            fio = new HandlerThread("camera-do-app");
            fio.start();
            mao = new Handler(fio.getLooper());
            novaMuda = caminho == TESTE_DA_TROCA;
            teste = caminho == TESTE_DA_QUEDA || caminho == TESTE_DA_PARADA ? caminho : 0;
            descricao = "";
            ressalva = "";
            tropeco = "";
            numero = 0;
            numeroNaAbertura = 0;
            gradeL = 0;
            gradeA = 0;
            contados = 0;
            ligadaEm = SystemClock.elapsedRealtime();
            contadosDesde = ligadaEm;
            ultimoQuadro = 0;
            encerrada = false;
            religando = false;
            suspeita = false;
            religadas = 0;
            religadasDesde = ligadaEm;
            religadasNaLonga = 0;
            longaDesde = ligadaEm;
            rodadas = 0;
            rodadaDesde = ligadaEm;
            brilhoHabitual = -1;
            forasDoHabitual = 0;
            escureceu = false;
        }
        estado = "abrindo";
        Historico.anotar("câmera: ligando");
        mao.post(() -> {
            if (caminho == SO_ANTIGA) abrirAntiga(minha, mao, tela, 0);
            else abrirNova(minha, mao, tela, comReserva);
        });
        vigiar(minha, mao, tela, comReserva);
    }

    /** Há uma câmera ligada, abrindo ou sendo religada. */
    boolean ligada() {
        synchronized (trava) {
            return fio != null;
        }
    }

    /** "religando: " enquanto a câmera que parou está sendo reaberta: é por esse começo que a página sabe que deve esperar. */
    private String volta() {
        synchronized (trava) {
            return religando ? "religando: " : "";
        }
    }

    /* ---------- quando a câmera para no meio do jogo ---------- */

    /** Uma vez por segundo: a imagem que vinha chegando parou? Parada em duas voltas seguidas, a câmera é religada. */
    private void vigiar(final int minha, final Handler mao, final int tela, final boolean comReserva) {
        mao.postDelayed(() -> {
            final boolean parou;
            final boolean pelaAntiga;
            final int esta;
            synchronized (trava) {
                if (geracao != minha || encerrada) return;
                boolean parada = !religando && numero > numeroNaAbertura && SystemClock.elapsedRealtime() - ultimoQuadro > PARADA;
                parou = parada && suspeita;   // a segunda volta dá tempo de um quadro atrasado na fila ser lido antes de qualquer decisão
                suspeita = parada;
                pelaAntiga = antiga != null;
                esta = abertura;
            }
            if (parou) {
                if (pelaAntiga) falhaDaAntiga(minha, esta, mao, tela, "a imagem parou de chegar");
                else falhaDaNova(minha, esta, mao, tela, comReserva, "a imagem parou de chegar");
            }
            vigiar(minha, mao, tela, comReserva);
        }, VOLTA_DO_VIGIA);
    }

    /** A câmera vinha entregando imagem e parou: reabre pelo mesmo caminho, a não ser que já tenha sido religada demais há pouco. */
    private void religar(final int minha, final Handler mao, final int tela, final boolean comReserva, final boolean pelaAntiga, String motivo) {
        final boolean demais;
        final int antes;
        synchronized (trava) {
            if (geracao != minha || encerrada) return;
            long agora = SystemClock.elapsedRealtime();
            if (agora - religadasDesde > JANELA_DAS_RELIGADAS) {
                religadas = 0;
                religadasDesde = agora;
            }
            if (agora - longaDesde > JANELA_LONGA) {
                religadasNaLonga = 0;
                longaDesde = agora;
            }
            antes = Math.max(religadas, religadasNaLonga);
            religadas++;
            religadasNaLonga++;
            demais = religadas > MAX_RELIGADAS || religadasNaLonga > MAX_NA_LONGA;
            if (!religando) parouEm = agora;
            religando = !demais;
            encerrada = demais;
            suspeita = false;
            teste = 0;
            rodadas = 0;
            rodadaPelaAntiga = pelaAntiga;
            rodadaComReserva = comReserva;
        }
        if (demais) {
            estado = "erro: a câmera parou (" + motivo + ") depois de religada " + antes + " vezes";
            Log.w(TAG, "câmera pelo app: " + estado);
            Historico.anotar("câmera: parou de novo (" + motivo + "); já tinha sido religada " + antes + " vezes há pouco e ficou desligada");
            return;
        }
        estado = "religando: " + motivo;
        Log.w(TAG, "câmera pelo app: " + estado);
        Historico.anotar("câmera: parou no meio do jogo (" + motivo + "); religando");
        mao.postDelayed(() -> rodada(minha, mao, tela), FOLGA_DA_RELIGADA);
    }

    /** Uma rodada da religada: reabre a câmera pelo caminho em que ela vinha funcionando. */
    private void rodada(int minha, Handler mao, int tela) {
        final boolean pelaAntiga;
        final boolean comReserva;
        synchronized (trava) {
            if (geracao != minha || encerrada || !religando) return;
            rodadaDesde = SystemClock.elapsedRealtime();
            pelaAntiga = rodadaPelaAntiga;
            comReserva = rodadaComReserva;
        }
        if (pelaAntiga) abrirAntiga(minha, mao, tela, 0);
        else abrirNova(minha, mao, tela, comReserva);
    }

    /**
     * Nenhum caminho serviu: a câmera fica desligada, com o motivo à mostra, até a pessoa pedir de novo.
     * A exceção é a religada em que a câmera nem apareceu para o Android (ela some por alguns segundos quando a ligação
     * interna da TV com a câmera cai e volta): aí o app espera um pouco e faz outra rodada, poucas vezes.
     */
    private void desistir(final int minha, final Handler mao, final int tela, String texto) {
        final boolean outraRodada;
        final boolean eraReligada;
        synchronized (trava) {
            if (geracao != minha || encerrada) return;
            eraReligada = religando;
            outraRodada = religando && rodadas < MAX_RODADAS && SystemClock.elapsedRealtime() - rodadaDesde < RODADA_RAPIDA;
            if (outraRodada) {
                rodadas++;
            } else {
                encerrada = true;
                religando = false;
            }
        }
        if (outraRodada) {
            estado = "religando: a câmera ainda não voltou (" + texto + "); nova tentativa em " + ESPERA_DA_RODADA / 1000 + " s";
            Log.w(TAG, "câmera pelo app: " + estado);
            Historico.anotar("câmera: ainda não voltou (" + texto + "); nova tentativa em " + ESPERA_DA_RODADA / 1000 + " s");
            mao.postDelayed(() -> rodada(minha, mao, tela), ESPERA_DA_RODADA);
            return;
        }
        estado = "erro: " + texto;
        Log.w(TAG, "câmera pelo app: " + estado);
        Historico.anotar((eraReligada ? "câmera: não voltou (" : "câmera: não ligou (") + texto + ")");
    }

    /* ---------- Camera2 ---------- */

    private void abrirNova(final int minha, final Handler mao, final int tela, final boolean comReserva) {
        final int esta;
        synchronized (trava) {
            if (geracao != minha || encerrada) return;
            esta = ++abertura;
            numeroNaAbertura = numero;
            suspeita = false;
            ressalva = "";   // o motivo de uma falha anterior da Camera2 não vale para esta tentativa
        }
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
                if (geracao != minha || abertura != esta) {
                    novo.close();
                    return;
                }
                leitor = novo;
                giro = emPe(orientacao == null ? 0 : orientacao, lado, tela);
                espelhar = lado == null || lado != CameraMetadata.LENS_FACING_BACK;
                descricao = qual;
            }
            novo.setOnImageAvailableListener(origem -> quadroDaNova(origem, minha, esta, mao, tela, comReserva), mao);
            estado = volta() + "abrindo (" + qual + ")";
            Log.i(TAG, "câmera pelo app: " + estado);
            gerente.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice aberta) {
                    configurar(aberta, novo, qual, minha, esta, mao, tela, comReserva);
                }

                @Override
                public void onDisconnected(CameraDevice aberta) {
                    fechar(aberta);
                    falhaDaNova(minha, esta, mao, tela, comReserva, "a câmera foi desconectada");
                }

                @Override
                public void onError(CameraDevice aberta, int codigo) {
                    fechar(aberta);
                    falhaDaNova(minha, esta, mao, tela, comReserva, "a câmera avisou o erro " + codigo + nomeDoErro(codigo));
                }
            }, mao);
            mao.postDelayed(() -> {
                String ultimo;
                synchronized (trava) {
                    if (geracao != minha || abertura != esta || numero > numeroNaAbertura) return;
                    ultimo = tropeco;
                }
                falhaDaNova(minha, esta, mao, tela, comReserva, "sem imagem em " + ESPERA_DA_IMAGEM / 1000 + " s" + (ultimo.isEmpty() ? "" : ", " + ultimo));
            }, ESPERA_DA_IMAGEM);
        } catch (Throwable e) {
            falhaDaNova(minha, esta, mao, tela, comReserva, curto(e));
        }
    }

    /** Os códigos de erro da Camera2, por extenso, para o histórico. */
    private static String nomeDoErro(int codigo) {
        switch (codigo) {
            case CameraDevice.StateCallback.ERROR_CAMERA_IN_USE:
                return " (em uso por outro programa)";
            case CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE:
                return " (câmeras demais em uso)";
            case CameraDevice.StateCallback.ERROR_CAMERA_DISABLED:
                return " (câmera desativada pela TV)";
            case CameraDevice.StateCallback.ERROR_CAMERA_DEVICE:
                return " (falha do aparelho de câmera)";
            case CameraDevice.StateCallback.ERROR_CAMERA_SERVICE:
                return " (falha do serviço de câmera do Android)";
            default:
                return "";
        }
    }

    private void configurar(final CameraDevice aberta, final ImageReader destino, final String qual,
                            final int minha, final int esta, final Handler mao, final int tela, final boolean comReserva) {
        boolean atrasada;
        synchronized (trava) {
            atrasada = geracao != minha || abertura != esta || leitor != destino;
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
                            if (geracao != minha || abertura != esta || aparelho != aberta) return;
                            sessao = pronta;
                        }
                        CaptureRequest.Builder pedido = aberta.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        pedido.addTarget(destino.getSurface());
                        pronta.setRepeatingRequest(pedido.build(), null, mao);
                        estado = volta() + "ligada (" + qual + "), esperando a primeira imagem";
                        Log.i(TAG, "câmera pelo app: " + estado);
                    } catch (Throwable e) {
                        falhaDaNova(minha, esta, mao, tela, comReserva, "pedido de imagens: " + curto(e));
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession recusada) {
                    falhaDaNova(minha, esta, mao, tela, comReserva, "a câmera recusou a configuração");
                }
            }, mao);
        } catch (Throwable e) {
            falhaDaNova(minha, esta, mao, tela, comReserva, "configuração: " + curto(e));
        }
    }

    /**
     * A tentativa "esta" pela Camera2 não serviu, ou vinha servindo e parou. Fecha o que ela abriu e decide o que vem depois:
     * se já tinha entregado imagem, a câmera é religada pelo mesmo caminho; se nem chegou a entregar, vale a API antiga.
     */
    private void falhaDaNova(final int minha, final int esta, final Handler mao, final int tela, final boolean comReserva, String motivo) {
        final CameraCaptureSession s;
        final CameraDevice a;
        final ImageReader l;
        final boolean noMeio;
        synchronized (trava) {
            if (geracao != minha || abertura != esta || encerrada) return;   // aviso atrasado de uma tentativa que já acabou
            abertura++;                                                      // esta acabou aqui: nenhum outro aviso dela vale
            noMeio = numero > numeroNaAbertura;
            if (!noMeio) ressalva = motivo;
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
        if (noMeio) {
            religar(minha, mao, tela, comReserva, false, motivo);
            return;
        }
        Log.w(TAG, "câmera pelo app: a Camera2 falhou: " + motivo);
        if (!comReserva) {
            desistir(minha, mao, tela, "Camera2: " + motivo);
            return;
        }
        estado = volta() + "a Camera2 falhou (" + motivo + "); tentando a API antiga";
        Historico.anotar("câmera: a Camera2 não entregou imagem (" + motivo + "); tentando a API antiga");
        mao.postDelayed(() -> abrirAntiga(minha, mao, tela, 0), FOLGA_ENTRE_CAMINHOS);
    }

    private void quadroDaNova(ImageReader origem, final int minha, final int esta, Handler mao, int tela, boolean comReserva) {
        Image imagem = null;
        boolean queda = false;
        try {
            imagem = origem.acquireLatestImage();
            if (imagem == null) return;
            synchronized (trava) {
                if (novaMuda) return;
                // teste da parada: depois de alguns quadros desta tentativa, os seguintes são jogados fora, como se a imagem tivesse parado
                if (teste == TESTE_DA_PARADA && geracao == minha && abertura == esta && numero - numeroNaAbertura >= QUADROS_DO_TESTE) return;
            }
            Image.Plane brilho = imagem.getPlanes()[0];
            ByteBuffer dados = brilho.getBuffer();
            int total = dados.remaining();
            if (plano.length < total) plano = new byte[total];
            dados.get(plano, 0, total);
            reduzir(plano, total, brilho.getRowStride(), brilho.getPixelStride(), imagem.getWidth(), imagem.getHeight(),
                    imagem.getTimestamp() / 1_000_000L, minha, esta);
            synchronized (trava) {
                if (teste == TESTE_DA_QUEDA && geracao == minha && abertura == esta && numero - numeroNaAbertura >= QUADROS_DO_TESTE) {
                    teste = 0;
                    queda = true;
                }
            }
        } catch (Throwable e) {   // a câmera fechou no meio da leitura, ou um quadro veio estranho: o próximo resolve
            String erro = curto(e);
            synchronized (trava) {
                if (geracao == minha) tropeco = erro;
            }
        } finally {
            fechar(imagem);
        }
        if (queda) falhaDaNova(minha, esta, mao, tela, comReserva, "erro de mentira, do teste automático");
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
        final int esta;
        synchronized (trava) {
            if (geracao != minha || encerrada) return;
            esta = ++abertura;
            numeroNaAbertura = numero;
            suspeita = false;
        }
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
                reduzir(dados, dados.length, passo, 1, largura, altura, SystemClock.elapsedRealtime(), minha, esta);
                try {
                    origem.addCallbackBuffer(dados);
                } catch (RuntimeException e) {
                    // a câmera já foi solta
                }
            });
            camera.setErrorCallback((erro, origem) -> falhaDaAntiga(minha, esta, mao, tela, "a câmera avisou o erro " + erro + nomeDoErroAntigo(erro)));
            final String qual = "API antiga, câmera " + indice + ", " + largura + "×" + altura;
            final String porque;
            synchronized (trava) {
                if (geracao != minha || abertura != esta) throw new IllegalStateException("desligada no meio do caminho");
                antiga = camera;
                textura = destino;
                giro = emPe(info.orientation, info.facing == android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK
                        ? CameraMetadata.LENS_FACING_BACK : CameraMetadata.LENS_FACING_FRONT, tela);
                espelhar = info.facing != android.hardware.Camera.CameraInfo.CAMERA_FACING_BACK;
                descricao = qual;
                porque = ressalva;
            }
            camera.startPreview();
            estado = volta() + "ligada (" + qual + "), esperando a primeira imagem" + (porque.isEmpty() ? "" : "; a Camera2 falhou: " + porque);
            Log.i(TAG, "câmera pelo app: " + estado);
            mao.postDelayed(() -> {
                synchronized (trava) {
                    if (geracao != minha || abertura != esta || numero > numeroNaAbertura) return;
                }
                falhaDaAntiga(minha, esta, mao, tela, "sem imagem em " + ESPERA_DA_ANTIGA / 1000 + " s");
            }, ESPERA_DA_ANTIGA);
        } catch (Throwable e) {
            final String porque;
            final boolean minhaVez;
            synchronized (trava) {
                if (antiga == camera) antiga = null;
                if (textura == destino) textura = null;
                porque = ressalva;
                minhaVez = geracao == minha && abertura == esta;
            }
            soltarAntiga(camera, destino);
            if (!minhaVez) return;
            if (tentativa == 0) {   // o sistema às vezes ainda está soltando a câmera: uma segunda chance, um pouco depois
                mao.postDelayed(() -> abrirAntiga(minha, mao, tela, 1), 1200);
                return;
            }
            desistir(minha, mao, tela, (porque.isEmpty() ? "" : "Camera2: " + porque + "; ") + "API antiga: " + curto(e));
        }
    }

    /** Os códigos de erro da API antiga, por extenso, para o histórico. */
    private static String nomeDoErroAntigo(int codigo) {
        switch (codigo) {
            case 2:     // CAMERA_ERROR_EVICTED
                return " (outro programa tomou a câmera)";
            case 100:   // CAMERA_ERROR_SERVER_DIED
                return " (o serviço de câmera do Android caiu)";
            default:
                return "";
        }
    }

    /** A tentativa "esta" pela API antiga parou de servir: religa se vinha entregando imagem; se nem chegou a entregar, acabou. */
    private void falhaDaAntiga(final int minha, final int esta, final Handler mao, final int tela, String motivo) {
        final android.hardware.Camera c;
        final SurfaceTexture t;
        final boolean noMeio;
        final String porque;
        synchronized (trava) {
            if (geracao != minha || abertura != esta || encerrada) return;
            abertura++;
            noMeio = numero > numeroNaAbertura;
            porque = ressalva;
            c = antiga;
            t = textura;
            antiga = null;
            textura = null;
        }
        soltarAntiga(c, t);
        if (noMeio) religar(minha, mao, tela, false, true, motivo);
        else desistir(minha, mao, tela, (porque.isEmpty() ? "" : "Camera2: " + porque + "; ") + "API antiga: " + motivo);
    }

    private static void soltarAntiga(android.hardware.Camera camera, SurfaceTexture destino) {
        if (camera != null) {
            try {
                camera.setErrorCallback(null);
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
    private void reduzir(byte[] dados, int total, int passoLinha, int passoPonto, int largura, int altura, long quando, int minha, int esta) {
        final int gl = pedidaL;
        final int ga = pedidaA;
        String nota = null;     // o que este quadro tem para o histórico, anotado depois de soltar a trava
        String claro = null;
        synchronized (trava) {
            if (geracao != minha || abertura != esta) return;   // quadro atrasado de uma câmera que já foi desligada ou religada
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
            ultimoQuadro = agora;
            suspeita = false;
            int media = (int) (claridade / (gl * ga));
            boolean primeira = numero == 1;
            boolean voltou = religando;
            if (voltou) {   // a câmera que tinha parado voltou a entregar imagem
                religando = false;
                nota = "câmera: imagem de volta " + decimos(agora - parouEm) + " s depois de parar (" + descricao + ")";
            } else if (primeira) {
                nota = "câmera: primeira imagem em " + decimos(agora - ligadaEm) + " s (" + descricao + ")";
            }
            if (primeira || voltou || agora - contadosDesde >= 2000) {
                String ritmo = primeira ? "primeira imagem" : voltou ? "imagem de volta" : Math.round(contados * 1000f / (agora - contadosDesde)) + " quadros/s";
                // O brilho médio denuncia uma câmera que abriu mas está tapada ou ainda recolhida: a imagem vem toda escura.
                estado = "ligada (" + descricao + "), " + ritmo + ", brilho " + media + " de 255"
                        + (ressalva.isEmpty() ? "" : "; a Camera2 falhou: " + ressalva);
                if (primeira || voltou) Log.i(TAG, "câmera pelo app: " + estado);
                contados = 0;
                contadosDesde = agora;
            }
            // Uma imagem que escurece de repente e fica escura, com a câmera ainda ligada, é pista de câmera retrátil que desceu
            // (ou de lente tapada). Só fica anotado: quem apaga a luz da sala causa o mesmo, e isso não é defeito.
            if (brilhoHabitual < 0) brilhoHabitual = media;
            if (!escureceu) {
                if (brilhoHabitual >= 24 && media * 3 < brilhoHabitual) {
                    if (++forasDoHabitual >= 30) {
                        escureceu = true;
                        forasDoHabitual = 0;
                        claro = "câmera: a imagem escureceu de repente, com a câmera ligada (brilho de " + Math.round(brilhoHabitual) + " para " + media + " de 255)";
                    }
                } else {
                    forasDoHabitual = 0;
                    brilhoHabitual += (media - brilhoHabitual) * 0.02f;
                }
            } else if (media * 2 > brilhoHabitual) {
                if (++forasDoHabitual >= 30) {
                    escureceu = false;
                    forasDoHabitual = 0;
                    claro = "câmera: a imagem clareou de novo (brilho " + media + " de 255)";
                }
            } else {
                forasDoHabitual = 0;
            }
        }
        if (nota != null) Historico.anotar(nota);
        if (claro != null) Historico.anotar(claro);
    }

    /** Milissegundos em segundos com uma casa, com vírgula. */
    private static String decimos(long ms) {
        long d = Math.round(ms / 100.0);
        return d / 10 + "," + d % 10;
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

    void desligar(String motivo) {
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
            religando = false;
            encerrada = false;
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
        Historico.anotar("câmera: desligada (" + motivo + ")");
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
