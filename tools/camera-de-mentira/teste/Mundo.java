package teste;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/** O "aparelho" de mentira dos testes: um relógio que só anda quando o teste manda, a fila de tarefas dos fios e a câmera. */
public final class Mundo {
    public static long agora;
    public static Object fioAtual;                 // o Looper cuja tarefa está rodando agora
    private static long ordem;
    private static final PriorityQueue<Tarefa> fila = new PriorityQueue<>((a, b) -> a.em != b.em ? Long.compare(a.em, b.em) : Long.compare(a.ordem, b.ordem));

    static final class Tarefa { long em; long ordem; android.os.Looper fio; Runnable r; }

    public static void agendar(long daquiA, android.os.Looper fio, Runnable r) {
        Tarefa t = new Tarefa(); t.em = agora + Math.max(0, daquiA); t.ordem = ordem++; t.fio = fio; t.r = r; fila.add(t);
    }

    /** Anda o relógio, rodando na ordem tudo o que vencer no caminho. */
    public static void avancar(long ms) {
        long fim = agora + ms;
        while (!fila.isEmpty() && fila.peek().em <= fim) {
            Tarefa t = fila.poll();
            agora = Math.max(agora, t.em);
            if (t.fio != null && t.fio.morto) continue;
            fioAtual = t.fio;
            t.r.run();
        }
        agora = fim;
    }

    // ---- a câmera de mentira
    public static boolean semCameras;
    public static boolean novaNaoAbre;             // a Camera2 responde com erro ao abrir
    public static boolean novaMuda;                // abre e nunca entrega imagem
    public static boolean antigaNaoAbre;
    public static boolean antigaMuda;
    public static int brilho = 90;
    public static long intervalo = 33;             // entre quadros
    public static long demoraDaPrimeira = 1500;    // a câmera retrátil leva um tempo para subir
    public static int aberturasNova, aberturasAntiga, fechamentos, quadros;
    public static android.hardware.camera2.CameraDevice novaAberta;
    public static android.hardware.Camera antigaAberta;
    public static final List<String> registro = new ArrayList<>();

    public static void zerar() {
        semCameras = novaNaoAbre = novaMuda = antigaNaoAbre = antigaMuda = false;
        brilho = 90; intervalo = 33; demoraDaPrimeira = 1500;
        aberturasNova = aberturasAntiga = fechamentos = quadros = 0;
        novaAberta = null; antigaAberta = null;
    }

    /** Quantas vezes a câmera retrátil de mentira subiu (abriu) e desceu (fechou). */
    public static String motor() { return (aberturasNova + aberturasAntiga) + " subidas, " + fechamentos + " descidas"; }
}
