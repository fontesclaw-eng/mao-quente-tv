package app.maoquente.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Histórico do que acontece com a câmera e com a tela do jogo: quando a câmera ligou, quando parou e por quê.
 *
 * Existe para descobrir, numa TV que não está na nossa mão, por que a câmera desligou (ou recolheu) no meio de
 * uma partida: a tela de diagnóstico mostra as últimas linhas, e basta uma foto dela. As linhas ficam guardadas
 * na TV, para sobreviverem a um fechamento do app, e não saem dela (o app nem tem permissão de internet).
 */
final class Historico {
    private static final String TAG = "MaoQuente";
    private static final String ARQUIVO = "historico";
    private static final String CHAVE = "linhas";
    private static final int MAXIMO = 80;         // linhas guardadas
    private static final int COMPRIMENTO = 170;   // de cada linha

    private static final List<String> linhas = new ArrayList<>();   // a mais antiga primeiro
    private static final SimpleDateFormat HORA = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT);
    private static SharedPreferences guardado;
    private static String ultimoTexto = "";
    private static int repeticoes;

    private Historico() {
    }

    /** Lê o que ficou guardado da vez anterior. Pode ser chamado mais de uma vez. */
    static synchronized void abrir(Context c) {
        if (guardado != null) return;
        try {
            guardado = c.getApplicationContext().getSharedPreferences(ARQUIVO, Context.MODE_PRIVATE);
            String tudo = guardado.getString(CHAVE, "");
            if (tudo != null && !tudo.isEmpty()) {
                for (String linha : tudo.split("\n")) {
                    linha = linha.trim();   // o arquivo de preferências do Android pode devolver espaços a mais no fim do texto
                    if (!linha.isEmpty()) linhas.add(linha);
                }
            }
            aparar();
        } catch (Throwable e) {
            Log.w(TAG, "histórico: não deu para ler o que estava guardado", e);
        }
    }

    /** Acrescenta uma linha, com dia e hora. Uma linha igual à anterior vira "(2 vezes)", "(3 vezes)"... em vez de se repetir. */
    static synchronized void anotar(String texto) {
        if (texto == null) return;
        texto = texto.replace('\n', ' ').replace('\r', ' ').trim();
        if (texto.isEmpty()) return;
        if (texto.length() > COMPRIMENTO) texto = texto.substring(0, COMPRIMENTO) + "…";
        String hora;
        try {
            hora = HORA.format(new Date());
        } catch (Throwable e) {
            hora = "??/?? ??:??:??";
        }
        if (texto.equals(ultimoTexto) && !linhas.isEmpty()) {
            repeticoes++;
            linhas.set(linhas.size() - 1, hora + " " + texto + " (" + repeticoes + " vezes)");
        } else {
            ultimoTexto = texto;
            repeticoes = 1;
            linhas.add(hora + " " + texto);
            aparar();
        }
        Log.i(TAG, "histórico: " + texto);
        guardar();
    }

    /** As últimas linhas, a mais recente em cima, uma por linha de texto. */
    static synchronized String texto(int quantas) {
        StringBuilder s = new StringBuilder();
        for (int i = linhas.size() - 1; i >= 0 && quantas > 0; i--, quantas--) {
            if (s.length() > 0) s.append('\n');
            s.append(linhas.get(i));
        }
        return s.toString();
    }

    private static void aparar() {
        while (linhas.size() > MAXIMO) linhas.remove(0);
    }

    private static void guardar() {
        if (guardado == null) return;
        try {
            // Sem quebra de linha no fim: o Android grava as preferências em XML e, depois de um texto que termina em
            // quebra de linha, acrescenta espaços de alinhamento que voltariam na leitura como uma linha em branco.
            StringBuilder s = new StringBuilder();
            for (String linha : linhas) {
                if (s.length() > 0) s.append('\n');
                s.append(linha);
            }
            guardado.edit().putString(CHAVE, s.toString()).apply();
        } catch (Throwable e) {
            // sem lugar para guardar, o histórico vale só enquanto o app estiver aberto
        }
    }
}
