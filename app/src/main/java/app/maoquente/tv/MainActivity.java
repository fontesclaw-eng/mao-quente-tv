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
 * 6. não deixa a página buscar nada fora do pacote. O app nem pede permissão de internet;
 * 7. anota o que acontece com a câmera e com a tela (veja Historico), para a tela de diagnóstico mostrar.
 *
 * A câmera só é desligada quando o jogo sai da tela de vez (onStop). Uma janela que passa por cima dele por um
 * instante (um aviso da TV, o assistente de voz) não desliga a câmera nem interrompe a partida: numa TV de câmera
 * retrátil, cada desligada faz a câmera descer.
 */
public class MainActivity extends Activity {
    private static final String TAG = "MaoQuente";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String INICIO = "https://" + HOST + "/index.html";
    private static final int PEDIDO_CAMERA = 1;
    private static final int COR_NOITE = 0xFF0D0F24;
    private static final String EXTRA_LIGAR = "ligar";   // o jogo foi reaberto para procurar a câmera: liga sem esperar o botão
    // Só para o teste automático: usa direto a câmera lida pelo app, por um dos caminhos de CameraNativa (0 a 5).
    private static final String EXTRA_NATIVA = "camera_nativa";
    // Também só para o teste automático: derruba de propósito o processo da página, tantos segundos depois de abrir.
    private static final String EXTRA_DERRUBAR = "derrubar_pagina";

    private static int quedas;          // quantas vezes seguidas o processo da página caiu
    private static long ultimaQueda;
    // O WebView procura as câmeras uma vez e guarda a resposta enquanto o processo do app vive.
    // Depois de uma busca que não achou nenhuma, a tentativa seguinte precisa de um processo novo.
    private static volatile boolean semCamera;
    // O processo da página caiu com a câmera do app ligada: o jogo recomeça já ligando a câmera, sem esperar o botão.
    private static boolean voltarComCamera;
    private static boolean jaDerrubou;   // a queda de propósito do teste acontece uma vez só

    private WebView web;
    private CameraNativa cameraNativa;          // a câmera lida pelo app, para as TVs em que o WebView não a enxerga
    private volatile int caminhoForcado = -1;
    private PermissionRequest pedidoPendente;   // pedido de vídeo do WebView esperando a resposta da pessoa
    private boolean perguntaDoJogo;             // a página pediu a permissão antes de procurar a câmera
    private volatile boolean ligarAoAbrir;
    private boolean tentouPlanoB;
    private boolean cobriram;                   // outra janela passou por cima do jogo (onPause) e ele ainda não voltou
    private boolean recomecando;                // a página caiu e esta tela está sendo desfeita para o jogo recomeçar

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boolean depoisDaQueda = voltarComCamera;
        voltarComCamera = false;
        ligarAoAbrir = depoisDaQueda || (getIntent() != null && getIntent().getBooleanExtra(EXTRA_LIGAR, false));
        caminhoForcado = getIntent() == null ? -1 : getIntent().getIntExtra(EXTRA_NATIVA, -1);
        Historico.abrir(this);
        Historico.anotar("app aberto, versão " + Diagnostico.versaoDoApp(this)
                + (depoisDaQueda ? " (recomeçando com a câmera, depois da queda da página)" : ligarAoAbrir ? " (reaberto para procurar a câmera)" : ""));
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

        int derrubar = getIntent() == null ? 0 : getIntent().getIntExtra(EXTRA_DERRUBAR, 0);
        if (derrubar > 0 && !jaDerrubou) {
            jaDerrubou = true;
            web.postDelayed(() -> {
                if (web != null) web.loadUrl("chrome://crash");   // endereço de teste do próprio WebView: encerra o processo da página
            }, derrubar * 1000L);
        }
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
        // Com a câmera ligada, fica anotado quando alguma coisa da TV aparece por cima do jogo e quando some
        if (cameraNativa != null && cameraNativa.ligada()) Historico.anotar(hasFocus ? "o jogo voltou a ter o foco da TV" : "alguma coisa da TV apareceu por cima do jogo (ele perdeu o foco)");
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL) {
            Historico.anotar("a TV avisou que está com pouca memória" + (level == TRIM_MEMORY_RUNNING_CRITICAL ? " (crítico)" : ""));
        }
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
            Historico.anotar("o processo da página do jogo caiu (" + (detail != null && detail.didCrash() ? "travou" : "a TV o encerrou, em geral por falta de memória")
                    + "); o jogo " + (quedas < 3 ? "recomeça" : "fecha"));
            boolean comCamera = cameraNativa != null && cameraNativa.ligada();
            recomecando = true;
            soltarPagina();               // a página que caiu não serve para mais nada: sai da tela e é desfeita aqui mesmo
            if (quedas < 3) {
                voltarComCamera = comCamera;
                recreate();               // reabre o jogo do zero
            } else {
                finish();                 // caindo em seguida, melhor fechar do que insistir
            }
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
            int caminho = caminhoForcado >= CameraNativa.SO_ANTIGA && caminhoForcado <= CameraNativa.TESTE_DA_PARADA ? caminhoForcado : CameraNativa.AUTOMATICO;
            cameraNativa.ligar(caminho, giroDaTela());
            return true;
        }

        @JavascriptInterface
        public void cameraNativaDesligar() {
            cameraNativa.desligar("pedido do jogo");
        }

        /** Uma linha do jogo para o histórico da câmera (por que ele desligou a câmera, quando a imagem parou e voltou). */
        @JavascriptInterface
        public void anotar(String texto) {
            Historico.anotar(texto);
        }

        /** As últimas linhas do histórico, a mais recente em cima, para a tela de diagnóstico. */
        @JavascriptInterface
        public String historico() {
            return Historico.texto(26);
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
    protected void onStart() {
        super.onStart();
        if (web != null) web.onResume();
    }

    @Override
    protected void onResume() {
        super.onResume();
        telaCheia();
        if (cobriram) {
            cobriram = false;
            Historico.anotar("o jogo voltou para a frente");
        }
    }

    @Override
    protected void onPause() {
        // Outra janela passou por cima, mas o jogo continua na tela: a página segue rodando e a câmera segue ligada.
        // Se ele sair da tela de vez, o onStop vem logo em seguida e desliga tudo.
        if (!recomecando) {
            cobriram = true;
            Historico.anotar(isFinishing() ? "o jogo está fechando"
                    : "outra janela passou por cima do jogo" + (cameraNativa != null && cameraNativa.ligada() ? "; a câmera segue ligada" : ""));
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (!recomecando) Historico.anotar("o jogo saiu da tela");
        if (web != null) web.onPause();   // a página percebe que saiu da frente e desliga a câmera dela
        // a câmera lida pelo app não fica ligada com o jogo fora da tela
        if (cameraNativa != null) cameraNativa.desligar(recomecando ? "a página do jogo caiu" : "o jogo saiu da tela");
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (pedidoPendente != null) {
            pedidoPendente.deny();
            pedidoPendente = null;
        }
        soltarPagina();
        super.onDestroy();
    }

    private void soltarPagina() {
        if (web == null) return;
        ViewGroup pai = (ViewGroup) web.getParent();
        if (pai != null) pai.removeView(web);
        web.destroy();
        web = null;
    }
}
