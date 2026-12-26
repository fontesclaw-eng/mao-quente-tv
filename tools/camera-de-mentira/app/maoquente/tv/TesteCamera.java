package app.maoquente.tv;

import android.content.Context;
import teste.Mundo;

/**
 * Exercita a CameraNativa e o Historico de verdade contra uma câmera de mentira e um relógio que o teste controla
 * (veja teste.Mundo). Não precisa de Android: roda com "bash tools/teste_camera.sh" em qualquer máquina com Java.
 * Cada cena é uma história de câmera: ela liga, cai, some, volta; e o teste confere o que o app fez.
 */
public final class TesteCamera {
    static int falhas, feitos;
    static final Context contexto = new Context();
    static int marca;

    static void confere(boolean ok, String oque) { feitos++; System.out.println((ok ? "  ok     " : "  FALHA  ") + oque); if (!ok) falhas++; }
    static CameraNativa nova(String nome) { Mundo.zerar(); System.out.println(nome); Historico.anotar("--- " + (++marca)); return new CameraNativa(contexto); }
    /** O que entrou no histórico desde o começo do teste atual, do mais antigo para o mais novo. */
    static String historia() {
        String[] l = Historico.texto(80).split("\n"); StringBuilder s = new StringBuilder();
        for (String linha : l) { if (linha.endsWith("--- " + marca)) break; s.insert(0, linha.substring(15) + "\n"); }
        return s.toString();
    }
    static int numero(CameraNativa c) { String q = c.quadro(0, 128, 72); return q.isEmpty() ? 0 : Integer.parseInt(q.substring(0, q.indexOf(','))); }
    static boolean chegando(CameraNativa c) { int a = numero(c); Mundo.avancar(500); return numero(c) > a; }
    static String est() { return CameraNativa.estado; }

    public static void main(String[] args) {
        Historico.abrir(contexto);
        CameraNativa c;

        c = nova("1. Liga, entrega imagem e desliga");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(3000);
        confere(est().startsWith("ligada (Camera2, /dev/video0, 640×480)"), "estado: " + est());
        confere(chegando(c) && Mundo.aberturasNova == 1 && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 0, "quadros chegando por uma única abertura da Camera2 (" + Mundo.motor() + ")");
        confere(historia().contains("câmera: ligando") && historia().contains("câmera: primeira imagem em 1,"), "histórico: ligando e primeira imagem");
        Mundo.avancar(60000); confere(Mundo.aberturasNova == 1 && Mundo.fechamentos == 0 && chegando(c), "um minuto depois, nada foi religado");
        c.desligar("teste"); Mundo.avancar(5000);
        confere(est().startsWith("desligada (antes: ligada") && Mundo.fechamentos == 1 && !c.ligada() && numero(c) == 0, "desligada, câmera fechada uma vez; estado: " + est().substring(0, 40));
        confere(historia().contains("câmera: desligada (teste)"), "histórico: desligada com o motivo");

        c = nova("2. A câmera avisa um erro no meio do jogo");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000); int antes = numero(c);
        Mundo.novaAberta.erro(4); Mundo.avancar(100);
        confere(est().startsWith("religando: a câmera avisou o erro 4 (falha do aparelho de câmera)"), "na hora: " + est());
        confere(Mundo.fechamentos == 1 && Mundo.aberturasNova == 1, "a câmera que caiu foi fechada e a nova ainda não abriu");
        Mundo.avancar(1000); confere(est().startsWith("religando"), "1 s depois ainda religando");
        Mundo.avancar(3500);
        confere(est().startsWith("ligada (Camera2") && chegando(c) && numero(c) > antes, "4,6 s depois: " + est());
        confere(Mundo.aberturasNova == 2 && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 1, "religada pela mesma Camera2, sem passar pela API antiga (" + Mundo.motor() + ")");
        confere(historia().contains("parou no meio do jogo (a câmera avisou o erro 4 (falha do aparelho de câmera)); religando") && historia().contains("câmera: imagem de volta 3,"), "histórico: parou, religando, imagem de volta");
        c.desligar("teste");

        c = nova("3. A câmera é desconectada no meio do jogo");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.desconectar(); Mundo.avancar(200);
        confere(est().startsWith("religando: a câmera foi desconectada"), "na hora: " + est());
        Mundo.avancar(4500); confere(est().startsWith("ligada (Camera2") && chegando(c) && Mundo.aberturasNova == 2, "voltou: " + est());
        c.desligar("teste");

        c = nova("4. A imagem para de chegar sem aviso nenhum");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.parada = true; Mundo.avancar(2900);
        confere(est().startsWith("ligada") && Mundo.fechamentos == 0, "2,9 s sem imagem: ainda não mexeu em nada");
        Mundo.avancar(2400);
        confere(est().startsWith("religando") && Mundo.fechamentos == 1, "5,3 s sem imagem: " + est());
        Mundo.avancar(5000); confere(est().startsWith("ligada (Camera2") && chegando(c) && Mundo.aberturasNova == 2, "voltou: " + est());
        confere(historia().contains("parou no meio do jogo (a imagem parou de chegar); religando"), "histórico: a imagem parou de chegar");
        c.desligar("teste");

        c = nova("5. Um engasgo de 3,4 s não religa a câmera");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.parada = true; Mundo.avancar(3400); Mundo.novaAberta.parada = false; Mundo.avancar(8000);
        confere(Mundo.aberturasNova == 1 && Mundo.fechamentos == 0 && chegando(c), "seguiu com a mesma câmera (" + Mundo.motor() + ")");
        c.desligar("teste");

        c = nova("6. Câmera lenta (4 quadros por segundo) não é confundida com câmera parada");
        Mundo.intervalo = 250; c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(40000);
        confere(Mundo.aberturasNova == 1 && Mundo.fechamentos == 0 && est().contains("4 quadros/s"), est());
        c.desligar("teste");

        c = nova("7. Três quedas seguidas: religa duas vezes e depois para de insistir");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.erro(4); Mundo.avancar(6000); confere(est().startsWith("ligada"), "primeira queda: voltou");
        Mundo.novaAberta.erro(4); Mundo.avancar(6000); confere(est().startsWith("ligada"), "segunda queda: voltou");
        Mundo.novaAberta.erro(4); Mundo.avancar(200);
        confere(est().startsWith("erro: a câmera parou (a câmera avisou o erro 4"), "terceira queda: " + est());
        int aberturas = Mundo.aberturasNova; Mundo.avancar(30000);
        confere(Mundo.aberturasNova == aberturas && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 3 && Mundo.novaAberta == null, "depois disso nada mais abre a câmera (" + Mundo.motor() + ")");
        confere(historia().contains("já tinha sido religada 2 vezes há pouco e ficou desligada") && historia().split("ficou desligada").length == 2, "histórico: uma única linha de desistência");
        c.desligar("teste");

        c = nova("8. Quedas espaçadas (uma a cada 70 s): religa até o limite da sessão");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        int voltas = 0;
        for (int i = 0; i < 9 && Mundo.novaAberta != null; i++) { Mundo.novaAberta.erro(4); Mundo.avancar(70000); if (est().startsWith("ligada")) voltas++; }
        confere(voltas == 6 && est().startsWith("erro: a câmera parou"), "voltou " + voltas + " vezes e parou na sétima: " + est());
        c.desligar("teste");

        c = nova("9. Na religada a Camera2 não entrega mais imagem: passa para a API antiga");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaMuda = true; Mundo.novaAberta.erro(4); Mundo.avancar(5000);
        confere(est().startsWith("religando: ligada (Camera2"), "5 s: " + est());
        Mundo.avancar(6000); confere(est().startsWith("religando: ligada (API antiga") || est().startsWith("religando: a Camera2 falhou"), "11 s: " + est());
        Mundo.avancar(3000);
        confere(est().startsWith("ligada (API antiga, câmera 0, 640×480)") && est().contains("a Camera2 falhou: sem imagem em 8 s") && chegando(c), "14 s: " + est());
        confere(Mundo.aberturasNova == 2 && Mundo.aberturasAntiga == 1 && Mundo.fechamentos == 2, Mundo.motor());
        confere(historia().contains("a Camera2 não entregou imagem (sem imagem em 8 s); tentando a API antiga") && historia().contains("imagem de volta 1"), "histórico: troca de caminho e imagem de volta");
        c.desligar("teste");

        c = nova("10. Na religada nenhum caminho entrega imagem: desiste com o motivo");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaMuda = true; Mundo.antigaMuda = true; Mundo.novaAberta.erro(4); Mundo.avancar(23000);
        confere(est().startsWith("erro: Camera2: sem imagem em 8 s; API antiga: sem imagem em 12 s"), est());
        confere(historia().contains("câmera: não voltou (Camera2: sem imagem em 8 s; API antiga: sem imagem em 12 s)") && !historia().contains("nova tentativa"), "histórico: não voltou, sem rodada a mais (câmera que abre e fica muda)");
        aberturas = Mundo.aberturasNova + Mundo.aberturasAntiga; Mundo.avancar(30000);
        confere(Mundo.aberturasNova + Mundo.aberturasAntiga == aberturas && Mundo.fechamentos == 3 && Mundo.antigaAberta == null, "nada mais abre a câmera (" + Mundo.motor() + ")");
        c.desligar("teste");

        c = nova("11. Ao ligar, a Camera2 abre e não entrega imagem: vale a API antiga (como antes)");
        Mundo.novaMuda = true; c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(7900);
        confere(est().startsWith("ligada (Camera2") && est().contains("esperando a primeira imagem") && Mundo.aberturasAntiga == 0, "7,9 s: " + est());
        Mundo.avancar(3000);
        confere(est().startsWith("ligada (API antiga") && est().contains("a Camera2 falhou: sem imagem em 8 s") && chegando(c), "10,9 s: " + est());
        confere(!historia().contains("parou no meio do jogo"), "histórico: não fala em parada no meio do jogo");
        c.desligar("teste");

        c = nova("12. Ao ligar, a Camera2 responde com erro: vale a API antiga");
        Mundo.novaNaoAbre = true; c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(4000);
        confere(est().startsWith("ligada (API antiga") && est().contains("a Camera2 falhou: a câmera avisou o erro 4") && chegando(c), est());
        c.desligar("teste");

        c = nova("13. Ao ligar, nenhum caminho abre: erro com os dois motivos");
        Mundo.novaNaoAbre = true; Mundo.antigaNaoAbre = true; c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        confere(est().startsWith("erro: Camera2: a câmera avisou o erro 4") && est().contains("API antiga: RuntimeException") && Mundo.aberturasAntiga == 2, est());
        c.desligar("teste");

        c = nova("14. Só a API antiga: erro no meio do jogo religa pela API antiga");
        c.ligar(CameraNativa.SO_ANTIGA, 0); Mundo.avancar(5000); confere(est().startsWith("ligada (API antiga") && chegando(c), est());
        Mundo.antigaAberta.erro(100); Mundo.avancar(100); confere(est().startsWith("religando: a câmera avisou o erro 100"), est());
        Mundo.avancar(5000); confere(est().startsWith("ligada (API antiga") && chegando(c) && Mundo.aberturasAntiga == 2 && Mundo.aberturasNova == 0 && Mundo.fechamentos == 1, "voltou: " + Mundo.motor());
        Mundo.antigaAberta.parada = true; Mundo.avancar(5300); confere(est().startsWith("religando: a imagem parou de chegar"), "imagem parada na API antiga: " + est());
        Mundo.avancar(5000); confere(est().startsWith("ligada (API antiga") && chegando(c) && Mundo.aberturasAntiga == 3, "voltou de novo");
        c.desligar("teste");

        c = nova("15. Desligar no meio de uma religada cancela a reabertura");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.erro(4); Mundo.avancar(300); confere(est().startsWith("religando"), est());
        c.desligar("teste"); Mundo.avancar(30000);
        confere(est().startsWith("desligada") && Mundo.aberturasNova == 1 && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 1 && Mundo.novaAberta == null, "ninguém reabriu a câmera (" + Mundo.motor() + ")");

        c = nova("16. Aviso atrasado da câmera antiga, depois de religada, é ignorado");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        android.hardware.camera2.CameraDevice velha = Mundo.novaAberta;
        velha.erro(4); Mundo.avancar(6000); confere(est().startsWith("ligada") && Mundo.aberturasNova == 2, "religada uma vez");
        velha.erro(5); velha.desconectar(); Mundo.avancar(6000);
        confere(est().startsWith("ligada") && Mundo.aberturasNova == 2 && Mundo.fechamentos == 1 && chegando(c), "avisos da câmera velha não derrubaram a nova (" + Mundo.motor() + ")");
        c.desligar("teste");

        c = nova("17. Ligar de novo com a câmera ligada fecha a anterior e zera a conta das religadas");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaAberta.erro(4); Mundo.avancar(6000); Mundo.novaAberta.erro(4); Mundo.avancar(6000);
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        confere(est().startsWith("ligada") && Mundo.fechamentos == 3 && Mundo.aberturasNova == 4, Mundo.motor());
        Mundo.novaAberta.erro(4); Mundo.avancar(6000); confere(est().startsWith("ligada") && chegando(c), "uma queda depois de ligar de novo ainda religa");
        c.desligar("teste");

        c = nova("18. Testes automáticos: queda de mentira e parada de mentira");
        c.ligar(CameraNativa.TESTE_DA_QUEDA, 0); Mundo.avancar(2600);
        confere(est().startsWith("ligada"), "antes dos 40 quadros: " + est());
        Mundo.avancar(600); confere(est().startsWith("religando: erro de mentira"), "depois de 40 quadros: " + est());
        Mundo.avancar(4000); confere(est().startsWith("ligada") && chegando(c) && Mundo.aberturasNova == 2, "voltou");
        Mundo.avancar(20000); confere(Mundo.aberturasNova == 2 && chegando(c), "a queda de mentira acontece uma vez só");
        c.ligar(CameraNativa.TESTE_DA_PARADA, 0); Mundo.avancar(3200); int n = numero(c);
        Mundo.avancar(3000); confere(numero(c) == n, "depois de 40 quadros a imagem para (quadro " + n + ")");
        Mundo.avancar(2500); confere(est().startsWith("religando: a imagem parou de chegar"), est());
        Mundo.avancar(4500); confere(est().startsWith("ligada") && chegando(c), "voltou; " + Mundo.motor());
        Mundo.avancar(20000); confere(est().startsWith("ligada") && chegando(c) && Mundo.aberturasNova == 4, "a parada de mentira acontece uma vez só");
        c.desligar("teste");

        c = nova("19. Teste da troca (Camera2 muda de propósito) continua levando à API antiga");
        c.ligar(CameraNativa.TESTE_DA_TROCA, 0); Mundo.avancar(11000);
        confere(est().startsWith("ligada (API antiga") && chegando(c), est());
        c.desligar("teste");

        c = nova("20. A imagem escurece de repente com a câmera ligada: fica anotado, sem religar");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(8000);
        Mundo.brilho = 4; Mundo.avancar(3000);
        confere(historia().contains("a imagem escureceu de repente, com a câmera ligada (brilho de 90 para 4 de 255)"), "histórico: escureceu");
        Mundo.brilho = 88; Mundo.avancar(3000);
        confere(historia().contains("a imagem clareou de novo (brilho 88 de 255)") && Mundo.aberturasNova == 1 && Mundo.fechamentos == 0, "histórico: clareou; câmera não foi religada");
        Mundo.brilho = 60; Mundo.avancar(20000); Mundo.brilho = 35; Mundo.avancar(20000);
        confere(historia().split("escureceu").length == 2, "luz baixando aos poucos (90, 60, 35) não é anotada como escurecimento");
        c.desligar("teste");

        c = nova("21. Sem câmera nenhuma no Android");
        Mundo.semCameras = true; c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        confere(est().startsWith("erro: Camera2: IllegalStateException (o Android não lista nenhuma câmera); API antiga: IllegalStateException (nenhuma câmera listada)"), est());
        c.desligar("teste");

        c = nova("23. A câmera some do Android por 6 s (a ligação interna caiu e voltou): o app espera e a religa");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.semCameras = true; Mundo.novaAberta.desconectar(); Mundo.avancar(3500);
        confere(est().startsWith("religando: a câmera ainda não voltou (Camera2: IllegalStateException (o Android não lista nenhuma câmera); API antiga: IllegalStateException (nenhuma câmera listada)); nova tentativa em 4 s"), "3,5 s: " + est());
        Mundo.avancar(2500); Mundo.semCameras = false; Mundo.avancar(3500);
        confere(est().startsWith("ligada (Camera2") && !est().contains("falhou") && chegando(c), "9,5 s: " + est());
        confere(Mundo.aberturasNova == 2 && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 1, "a câmera só subiu de novo quando voltou a existir (" + Mundo.motor() + ")");
        confere(historia().contains("câmera: ainda não voltou (") && historia().contains("câmera: imagem de volta"), "histórico: ainda não voltou, depois imagem de volta");
        Mundo.avancar(60000); confere(est().startsWith("ligada (Camera2") && chegando(c) && Mundo.aberturasNova == 2, "um minuto depois segue ligada");
        c.desligar("teste");

        c = nova("24. A câmera some do Android e não volta: três rodadas em uns 15 s e o app desiste");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.semCameras = true; Mundo.novaAberta.desconectar(); Mundo.avancar(14000);
        confere(est().startsWith("religando"), "14 s: " + est().substring(0, 60));
        Mundo.avancar(2000);
        confere(est().startsWith("erro: Camera2: IllegalStateException (o Android não lista nenhuma câmera); API antiga: IllegalStateException (nenhuma câmera listada)"), "16 s: " + est());
        Mundo.semCameras = false; Mundo.avancar(30000);
        confere(est().startsWith("erro") && Mundo.aberturasNova == 1 && Mundo.aberturasAntiga == 0 && Mundo.fechamentos == 1, "depois de desistir não abre mais nada, mesmo com a câmera de volta (" + Mundo.motor() + ")");
        confere(historia().split("ainda não voltou").length == 3 && historia().contains("câmera: não voltou ("), "histórico: duas esperas e a desistência");
        c.desligar("teste");

        c = nova("25. Desligar durante a espera de uma nova rodada cancela a rodada");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.semCameras = true; Mundo.novaAberta.desconectar(); Mundo.avancar(3500);
        confere(est().contains("nova tentativa"), est().substring(0, 50));
        c.desligar("teste"); Mundo.semCameras = false; Mundo.avancar(30000);
        confere(est().startsWith("desligada") && Mundo.aberturasNova == 1 && Mundo.aberturasAntiga == 0, "ninguém reabriu a câmera (" + Mundo.motor() + ")");

        c = nova("26. Pela API antiga: a câmera some por 6 s e volta pela API antiga");
        c.ligar(CameraNativa.SO_ANTIGA, 0); Mundo.avancar(5000);
        Mundo.semCameras = true; Mundo.antigaAberta.erro(100); Mundo.avancar(100);
        confere(est().startsWith("religando: a câmera avisou o erro 100 (o serviço de câmera do Android caiu)"), est());
        Mundo.avancar(5900); Mundo.semCameras = false; Mundo.avancar(4000);
        confere(est().startsWith("ligada (API antiga") && chegando(c) && Mundo.aberturasNova == 0 && Mundo.aberturasAntiga == 2, est() + " (" + Mundo.motor() + ")");
        c.desligar("teste");

        c = nova("27. Uma queda a cada 15 minutos, dez vezes: sempre religa");
        Mundo.intervalo = 400;   // duas horas e meia de câmera de mentira: com poucos quadros por segundo o teste não demora
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        voltas = 0;
        for (int i = 0; i < 10 && Mundo.novaAberta != null; i++) { Mundo.novaAberta.erro(4); Mundo.avancar(15 * 60000); if (est().startsWith("ligada")) voltas++; }
        confere(voltas == 10 && chegando(c), "voltou " + voltas + " vezes de 10");
        c.desligar("teste");

        c = nova("28. A câmera cai e não abre mais por nenhum caminho (outro programa ficou com ela): poucas tentativas e o app desiste");
        c.ligar(CameraNativa.AUTOMATICO, 0); Mundo.avancar(5000);
        Mundo.novaNaoAbre = true; Mundo.antigaNaoAbre = true; Mundo.novaAberta.desconectar(); Mundo.avancar(17000);
        confere(est().startsWith("erro: Camera2: a câmera avisou o erro") && Mundo.novaAberta == null && Mundo.antigaAberta == null, est());
        c.desligar("teste");

        c = nova("29. Histórico: linhas repetidas se juntam e o total fica limitado");
        for (int i = 0; i < 5; i++) Historico.anotar("linha igual");
        confere(Historico.texto(1).endsWith("linha igual (5 vezes)"), Historico.texto(1));
        for (int i = 0; i < 200; i++) Historico.anotar("linha " + i);
        confere(Historico.texto(500).split("\n").length == 80 && Historico.texto(1).endsWith("linha 199"), "80 linhas guardadas, a última em cima");
        Historico.anotar("com\nquebra\rde linha e " + new String(new char[300]).replace('\0', 'x'));
        confere(!Historico.texto(1).contains("\r") && Historico.texto(1).length() < 200, "linha longa e com quebras é aparada");

        System.out.println("30. Histórico: o app fecha e abre de novo, e as linhas voltam do arquivo sem linha em branco no meio");
        try {
            Historico.anotar("antes de fechar");
            java.lang.reflect.Field guardado = Historico.class.getDeclaredField("guardado"), linhas = Historico.class.getDeclaredField("linhas");
            guardado.setAccessible(true); linhas.setAccessible(true);
            for (int vez = 0; vez < 3; vez++) {   // três fechamentos seguidos: o que foi lido é gravado e lido de novo
                guardado.set(null, null); ((java.util.List<?>) linhas.get(null)).clear();
                Historico.abrir(contexto); Historico.anotar("app aberto de novo, vez " + vez);
            }
            String[] l = Historico.texto(6).split("\n", -1); boolean limpo = l.length == 6;
            for (String linha : l) if (linha.trim().isEmpty() || !linha.equals(linha.trim())) limpo = false;
            confere(limpo && l[0].endsWith("vez 2") && l[1].endsWith("vez 1") && l[2].endsWith("vez 0") && l[3].endsWith("antes de fechar") && Historico.texto(500).split("\n", -1).length == 80,
                    "as seis últimas linhas, nenhuma em branco: [" + String.join("] [", l) + "]");
        } catch (ReflectiveOperationException e) {
            confere(false, "não deu para simular o fechamento do app: " + e);
        }

        System.out.println(falhas == 0 ? "\nTUDO CERTO: " + feitos + " conferências" : "\nFALHAS: " + falhas + " de " + feitos);
        if (falhas != 0) System.exit(1);
    }
}
