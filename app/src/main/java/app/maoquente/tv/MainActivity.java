package app.maoquente.tv;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Mão quente para Android TV.
 *
 * O jogo inteiro é a página assets/index.html, a mesma da versão web. Esta tela só faz seis coisas:
 * 1. entrega os arquivos do pacote à página num endereço https de mentira (a câmera só funciona em página https);
 * 2. pede a permissão de câmera à pessoa e a repassa à página;
 * 3. traduz o botão OK do controle para Enter e entrega o botão Voltar ao jogo;
 * 4. conta à página o que o Android enxerga de câmera (tela de diagnóstico) e reabre o jogo para procurá-la de novo;
 * 5. lê a câmera pelo Android e entrega a imagem reduzida à página, nas TVs em que a página não enxerga a câmera
 *    (veja CameraNativa);
 * 6. não deixa a página buscar nada fora do pacote. O app nem pede permissão de internet.
 */
public class MainActivity extends Activity {
    private static final String TAG = "MaoQuente";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String INICIO = "https://" + HOST + "/index.html";
    private static final int PEDIDO_CAMERA = 1;
    private static final int COR_NOITE = 0xFF0D0F24;
    private static final String EXTRA_LIGAR = "ligar";   // o jogo foi reaberto para procurar a câmera: liga sem esperar o botão
    // Só para o teste automático: usa direto a câmera lida pelo app, por um dos caminhos de CameraNativa (0 a 3).
    private static final String EXTRA_NATIVA = "camera_nativa";

    private static int quedas;          // quantas vezes seguidas o processo da página caiu
    private static long ultimaQueda;
    // O WebView procura as câmeras uma vez e guarda a resposta enquanto o processo do app vive.
    // Depois de uma busca que não achou nenhuma, a tentativa seguinte precisa de um processo novo.
    private static volatile boolean semCamera;

    private WebView web;
    private CameraNativa cameraNativa;          // a câmera lida pelo app, para as TVs em que o WebView não a enxerga
    private volatile int caminhoForcado = -1;
    private PermissionRequest pedidoPendente;   // pedido de vídeo do WebView esperando a resposta da pessoa
    private boolean perguntaDoJogo;             // a página pediu a permissão antes de procurar a câmera
    private volatile boolean ligarAoAbrir;
    private boolean tentouPlanoB;

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ligarAoAbrir = getIntent() != null && getIntent().getBooleanExtra(EXTRA_LIGAR, false);
        caminhoForcado = getIntent() == null ? -1 : getIntent().getIntExtra(EXTRA_NATIVA, -1);
        cameraNativa = new CameraNativa(this);

        try {
            web = new WebView(this);
        } catch (RuntimeException e) {   // algumas TVs vêm sem o componente WebView
            Log.e(TAG, "sem WebView", e);
            avisar(getString(R.string.sem_webview));
            return;
        }
        web.setBackgroundColor(COR_NOITE);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        web.setFocusable(true);
        web.setFocusableInTouchMode(true);

        WebSettings ajustes = web.getSettings();
        ajustes.setJavaScriptEnabled(true);
        ajustes.setDomStorageEnabled(true);                    // o recorde fica guardado na TV
        ajustes.setMediaPlaybackRequiresUserGesture(false);    // o vídeo da câmera e os sons começam sem toque na tela
        ajustes.setAllowFileAccess(false);
        ajustes.setAllowContentAccess(false);
        ajustes.setSupportZoom(false);
        ajustes.setTextZoom(100);

        web.setWebViewClient(new Pagina());
        web.setWebChromeClient(new Navegador());
        web.addJavascriptInterface(new Ponte(), "MaoQuenteApp");   // só a página do pacote carrega aqui dentro
        setContentView(web, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.requestFocus();
        telaCheia();
        web.loadUrl(INICIO);
    }

    private void avisar(String texto) {
        TextView aviso = new TextView(this);
        aviso.setText(texto);
        aviso.setTextColor(0xFFF4EFE6);
        aviso.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        aviso.setGravity(Gravity.CENTER);
        aviso.setBackgroundColor(COR_NOITE);
        int margem = (int) (48 * getResources().getDisplayMetrics().density);
        aviso.setPadding(margem, margem, margem, margem);
        setContentView(aviso);
    }

    @SuppressWarnings("deprecation")
    private void telaCheia() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) telaCheia();
    }

    /* ---------- arquivos do pacote ---------- */

    private static final Map<String, String> TIPOS = new HashMap<>();
    static {
        TIPOS.put("html", "text/html");
        TIPOS.put("css", "text/css");
        TIPOS.put("js", "text/javascript");
        TIPOS.put("json", "application/json");
        TIPOS.put("svg", "image/svg+xml");
        TIPOS.put("png", "image/png");
        TIPOS.put("jpg", "image/jpeg");
        TIPOS.put("webp", "image/webp");
        TIPOS.put("woff2", "font/woff2");
        TIPOS.put("woff", "font/woff");
        TIPOS.put("ttf", "font/ttf");
    }

    private static Map<String, String> cabecalhos() {
        Map<String, String> c = new HashMap<>();
        c.put("Cache-Control", "no-store");   // depois de atualizar o app, a página nova vale na hora
        return c;
    }

    private static WebResourceResponse resposta(String tipo, int codigo, String frase, InputStream dados) {
        boolean texto = tipo.startsWith("text/") || tipo.endsWith("json") || tipo.endsWith("xml");
        return new WebResourceResponse(tipo, texto ? "utf-8" : null, codigo, frase, cabecalhos(), dados);
    }

    private static InputStream nada() {
        return new ByteArrayInputStream(new byte[0]);
    }

    private final class Pagina extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String esquema = uri.getScheme();
            if (!"https".equals(esquema) && !"http".equals(esquema)) return null;   // data:, blob: e afins seguem o caminho normal
            if (!HOST.equals(uri.getHost())) {
                // Qualquer outro endereço (as fontes do Google que a versão web usa) recebe uma resposta vazia.
                Map<String, String> pedido = request.getRequestHeaders();
                String aceita = pedido == null ? null : pedido.get("Accept");
                return resposta(aceita != null && aceita.startsWith("text/css") ? "text/css" : "text/plain", 200, "OK", nada());
            }
            String caminho = uri.getPath();
            if (caminho == null || caminho.length() < 2) caminho = "/index.html";
            caminho = caminho.substring(1);
            if (caminho.contains("..")) return resposta("text/plain", 404, "Not Found", nada());
            int ponto = caminho.lastIndexOf('.');
            String tipo = ponto < 0 ? null : TIPOS.get(caminho.substring(ponto + 1).toLowerCase(Locale.ROOT));
            try {
                return resposta(tipo == null ? "application/octet-stream" : tipo, 200, "OK", getAssets().open(caminho));
            } catch (IOException e) {
                return resposta("text/plain", 404, "Not Found", nada());
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !HOST.equals(request.getUrl().getHost());   // o jogo não navega para lugar nenhum
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (!request.isForMainFrame()) return;
            Log.w(TAG, "a página não abriu: " + error.getErrorCode() + " " + error.getDescription());
            if (tentouPlanoB) return;
            tentouPlanoB = true;
            // Plano B para WebViews que recusam o endereço de mentira: entrega o texto da página direto.
            try {
                view.loadDataWithBaseURL(INICIO, lerPagina(), "text/html", "utf-8", null);
            } catch (IOException e) {
                Log.e(TAG, "sem index.html no pacote", e);
            }
        }

        @TargetApi(Build.VERSION_CODES.O)
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            long agora = System.currentTimeMillis();
            quedas = agora - ultimaQueda < 60000 ? quedas + 1 : 1;
            ultimaQueda = agora;
            Log.w(TAG, "o processo da página caiu (" + quedas + "x)");
            if (quedas < 3) recreate();   // reabre o jogo do zero
            else finish();                // caindo em seguida, melhor fechar do que insistir
            return true;
        }
    }

    private String lerPagina() throws IOException {
        try (InputStream in = getAssets().open("index.html")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] bloco = new byte[16384];
            for (int n; (n = in.read(bloco)) > 0; ) out.write(bloco, 0, n);
            return out.toString("UTF-8");
        }
    }

    /* ---------- câmera ---------- */

    private final class Navegador extends WebChromeClient {
        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            runOnUiThread(() -> pedirCamera(request));
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (request == pedidoPendente) pedidoPendente = null;
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage mensagem) {
            Log.i(TAG, mensagem.message() + " (linha " + mensagem.lineNumber() + ")");   // aparece em: adb logcat -s MaoQuente
            return true;
        }
    }

    private void pedirCamera(PermissionRequest request) {
        boolean querVideo = false;
        for (String recurso : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(recurso)) querVideo = true;
        }
        Uri origem = request.getOrigin();
        if (!querVideo || origem == null || !HOST.equals(origem.getHost())) {
            request.deny();
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            liberarVideo(request);
            return;
        }
        if (pedidoPendente != null) pedidoPendente.deny();
        pedidoPendente = request;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, PEDIDO_CAMERA);   // a TV pergunta à pessoa
    }

    private static void liberarVideo(PermissionRequest request) {
        request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});   // só vídeo: o jogo não usa microfone
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PEDIDO_CAMERA) return;
        boolean concedida = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (pedidoPendente != null) {
            PermissionRequest request = pedidoPendente;
            pedidoPendente = null;
            if (concedida) liberarVideo(request);
            else request.deny();
        }
        if (perguntaDoJogo) {
            perguntaDoJogo = false;
            avisarPagina(concedida);
        }
    }

    /* ---------- o que a página pode pedir ao app ---------- */

    private final class Ponte {
        /** Texto da tela de diagnóstico: o que o Android enxerga de câmera, de USB e de WebView. */
        @JavascriptInterface
        public String diagnostico() {
            return Diagnostico.texto(MainActivity.this);
        }

        /** A TV pergunta pela câmera antes de a página procurá-la; a resposta volta em window.maoQuentePermissao. */
        @JavascriptInterface
        public void pedirCamera() {
            runOnUiThread(MainActivity.this::perguntarPelaCamera);
        }

        /** Quantas câmeras o Android lista agora. Se a página não achou nenhuma e aqui há, o app lê a câmera para ela. */
        @JavascriptInterface
        public int camerasDoAndroid() {
            return Diagnostico.camerasDoAndroid(MainActivity.this);
        }

        @JavascriptInterface
        public boolean preferirCameraNativa() {
            return caminhoForcado >= 0;
        }

        /** Começa a abrir a câmera pelo Android. Daí em diante a página acompanha por cameraNativaEstado e por quadro. */
        @JavascriptInterface
        public boolean cameraNativaLigar() {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false;
            int caminho = caminhoForcado >= CameraNativa.SO_ANTIGA && caminhoForcado <= CameraNativa.TESTE_DA_TROCA ? caminhoForcado : CameraNativa.AUTOMATICO;
            cameraNativa.ligar(caminho, giroDaTela());
            return true;
        }

        @JavascriptInterface
        public void cameraNativaDesligar() {
            cameraNativa.desligar();
        }

        @JavascriptInterface
        public String cameraNativaEstado() {
            return CameraNativa.estado;
        }

        /** O quadro mais recente da câmera lida pelo app, já reduzido para a grade do jogo (veja CameraNativa.quadro). */
        @JavascriptInterface
        public String quadro(int depoisDe, int largura, int altura) {
            return cameraNativa.quadro(depoisDe, largura, altura);
        }

        @JavascriptInterface
        public void anotarSemCamera() {
            semCamera = true;
        }

        @JavascriptInterface
        public boolean precisaReabrir() {
            return semCamera;
        }

        @JavascriptInterface
        public boolean ligarAoAbrir() {
            boolean sim = ligarAoAbrir;
            ligarAoAbrir = false;
            return sim;
        }

        @JavascriptInterface
        public void reiniciar(final boolean ligar) {
            runOnUiThread(() -> reabrir(ligar));
        }
    }

    private void perguntarPelaCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            avisarPagina(true);
            return;
        }
        perguntaDoJogo = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, PEDIDO_CAMERA);
    }

    private void avisarPagina(boolean concedida) {
        if (web != null) web.evaluateJavascript("window.maoQuentePermissao&&window.maoQuentePermissao(" + concedida + ")", null);
    }

    /** Quanto a tela está girada em relação à posição natural do aparelho. Numa TV, zero. */
    @SuppressWarnings("deprecation")
    private int giroDaTela() {
        try {
            switch (getWindowManager().getDefaultDisplay().getRotation()) {
                case Surface.ROTATION_90:
                    return 90;
                case Surface.ROTATION_180:
                    return 180;
                case Surface.ROTATION_270:
                    return 270;
                default:
                    return 0;
            }
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Fecha o processo e abre o jogo de novo, para o WebView procurar as câmeras do zero. */
    private void reabrir(boolean ligar) {
        Intent novo = Intent.makeRestartActivityTask(new ComponentName(this, MainActivity.class));
        novo.putExtra(EXTRA_LIGAR, ligar);
        startActivity(novo);
        System.exit(0);   // logo em seguida, antes de o Android entregar a tela nova a este processo
    }

    /* ---------- controle remoto ---------- */

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (web == null) return super.dispatchKeyEvent(event);
        int tecla = event.getKeyCode();
        if (tecla == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) voltar();
            return true;
        }
        if (tecla == KeyEvent.KEYCODE_DPAD_CENTER || tecla == KeyEvent.KEYCODE_NUMPAD_ENTER || tecla == KeyEvent.KEYCODE_BUTTON_A) {
            // O OK do controle chega à página como Enter de teclado, igual em qualquer versão do WebView.
            return super.dispatchKeyEvent(new KeyEvent(event.getDownTime(), event.getEventTime(), event.getAction(),
                    KeyEvent.KEYCODE_ENTER, event.getRepeatCount(), event.getMetaState(), KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    event.getFlags(), event.getSource()));
        }
        return super.dispatchKeyEvent(event);
    }

    /** Voltar: o jogo decide (fecha um painel, pausa, volta ao início). Na tela inicial, sai do app. */
    private void voltar() {
        web.evaluateJavascript(
                "(function(){try{return !!(window.maoQuenteBack&&window.maoQuenteBack())}catch(e){return false}})()",
                valor -> { if (!"true".equals(valor)) finish(); });
    }

    /* ---------- ciclo de vida ---------- */

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        telaCheia();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();   // a página percebe que saiu da frente e desliga a câmera
        if (cameraNativa != null) cameraNativa.desligar();   // a câmera lida pelo app não fica ligada com o jogo fora da frente
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (pedidoPendente != null) {
            pedidoPendente.deny();
            pedidoPendente = null;
        }
        if (web != null) {
            ViewGroup pai = (ViewGroup) web.getParent();
            if (pai != null) pai.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
