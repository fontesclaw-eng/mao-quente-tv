# Mão quente para Android TV

Jogo de arremesso de basquete em que a câmera da TV enxerga o movimento da sua mão: você passa a mão
pela bola, de baixo para cima, e ela voa para a cesta. Sem câmera, dá para jogar só com o controle remoto.

Este repositório empacota a página do jogo (`app/src/main/assets/index.html`, a mesma da versão web)
num app de Android TV. O GitHub compila o APK sozinho a cada envio para a branch `main`.

## Baixar o APK

1. Abra a aba **Actions** do repositório e espere a execução "Gerar APK" ficar verde (o APK sai em alguns minutos; o teste no emulador continua depois).
2. Abra **Releases** (na página inicial do repositório, coluna da direita) e baixe `mao-quente-tv.apk`.

Se o repositório for público, este endereço sempre entrega a versão mais recente, sem login:

    https://github.com/fontesclaw-eng/mao-quente-tv/releases/latest/download/mao-quente-tv.apk

Em repositório privado o download pede login no GitHub: baixe no celular ou no computador e leve o arquivo para a TV.

## Instalar na TV

1. Na TV, abra **Configurações** e procure **Segurança e restrições > Fontes desconhecidas** (fica dentro de "Aplicativos", "Preferências do dispositivo" ou "Privacidade", conforme a versão do sistema).
2. Leve o APK para a TV por um destes caminhos:
   - **Pen drive:** copie o APK para um pen drive, conecte na TV e abra o arquivo com um gerenciador de arquivos instalado pela Play Store da TV.
   - **Pelo celular:** com um app de transferência como o Send Files to TV instalado no celular e na TV, na mesma rede Wi-Fi, envie o APK.
   - **Pelo endereço (repositório público):** instale o app Downloader pela Play Store da TV e digite o endereço acima.
3. Na lista de "Fontes desconhecidas", permita o app que vai abrir o APK (o gerenciador de arquivos, o Send Files to TV ou o Downloader).
4. Abra o APK na TV e escolha **Instalar**. O jogo aparece na lista de apps como **Mão quente**.

Para atualizar, instale o APK novo por cima do antigo. O recorde fica guardado.

## Jogar

- **Ligar a câmera:** a TV pergunta se o jogo pode usar a câmera. Escolha "Permitir".
- **Posição da bola:** na primeira vez, use as setas do controle para deixar a bola ao alcance da sua mão na imagem e confirme com OK.
- **Aquecimento:** os três primeiros arremessos servem para o jogo medir a força do seu gesto.
- **Valendo:** 60 segundos. A cada duas cestas a distância muda (lance livre, meia distância, três pontos). Três cestas seguidas acendem a "mão quente" e os pontos dobram.
- **Voltar** no controle: pausa, posição da bola e ajustes (mão direita ou esquerda, sensibilidade, som). Na tela inicial, Voltar fecha o jogo.
- **Sem câmera:** "Jogar com o controle remoto". Aperte OK quando o marcador de força estiver na faixa clara.

## Dois jogadores

Na tela inicial, escolha **Dois jogadores**. A cesta vai para o meio da tela e aparecem duas bolas: a laranja, do jogador 1,
à esquerda, e a verde-água, do jogador 2, à direita. Cada um fica diante da sua, lado a lado, com a bola ao alcance da mão.

- **Aquecimento:** cada um faz três arremessos de teste na sua bola, e o jogo mede a força do gesto de cada um em separado. Quem termina primeiro continua treinando enquanto espera.
- **Valendo:** contagem de 3 a 1 e o relógio de 60 segundos parte para os dois. A distância muda pelo relógio: 20 segundos no lance livre, 20 na meia distância e 20 nos três pontos. Cada um tem o seu placar e a sua "mão quente", e as bolas de um não esbarram nas do outro.
- **Fim de jogo:** vence quem fez mais pontos. "Revanche" começa outra partida sem refazer o aquecimento, e as vitórias vão sendo somadas.
- **Bola longe da mão:** Voltar > Posicionar as bolas. As setas movem a bola do jogador 1; OK confirma e passa para a do jogador 2. Cada bola pode ficar numa altura, o que ajuda quando um adulto joga com uma criança.
- No fim de uma partida com a câmera, "Dois jogadores" e "Um jogador" trocam de modo sem desligar a câmera.

Fique a uns 2 ou 3 metros da TV, sem gente passando atrás de você. O jogo enxerga a mão mesmo com pouca luz,
mas uma luz acesa na sua frente (e não atrás de você) deixa a câmera mais nítida e o gesto mais fácil de medir.

## Se o gesto não for percebido

- Ponha a bola num lugar da imagem onde nada mais se mexe: Voltar > Posicionar a bola.
- Passe a mão (ou o antebraço) por cima da bola, de baixo para cima, num gesto só. Na TV o que conta é o ritmo e a força do gesto; a direção quase não pesa.
- Em Voltar > Ajustes, aumente a sensibilidade ao movimento.
- O **Diagnóstico da câmera** (Voltar > Ajustes) tem a linha "Sensor", com os quadros por segundo da câmera, o brilho da imagem
  (escuro, meio e claro, de 0 a 255), o ruído e o limiar de movimento. Câmera abaixo de 20 quadros por segundo ou brilho do meio
  abaixo de 45 querem dizer sala escura demais para ela.

## Se a câmera não ligar

O jogo mostra o motivo na tela inicial e oferece o botão **Diagnóstico da câmera**. Essa tela lista o que a TV,
o Android e o jogo enxergam: versão do Android e do WebView, câmeras que o Android oferece aos apps, aparelhos
ligados nas portas USB e como foi a última tentativa de ligar a câmera. Ela também abre por Voltar > Ajustes > Diagnóstico da câmera.

O jogo procura a câmera de dois jeitos. Primeiro pela própria página, como um site faria. Em algumas TVs o Android
tem a câmera e a página não recebe nenhuma (aconteceu numa TCL com Android 9, em que a câmera embutida aparece para o
sistema como `/dev/video0`). Nesse caso o app lê a câmera direto pelo Android e entrega à página só uma imagem pequena,
em tons de cinza, de cada quadro. No diagnóstico, isso aparece na linha "Câmera lida pelo app", com o caminho usado,
os quadros por segundo e o brilho médio da imagem (perto de zero quer dizer câmera tapada ou recolhida).

- **"A TV não entregou nenhuma câmera ao jogo":** confira se a câmera está encaixada e com a tampa aberta, e teste-a no app de videochamada da TV. Depois escolha "Ligar a câmera" de novo: o jogo fecha, reabre e procura a câmera do zero. Se a câmera funciona no app de videochamada e o diagnóstico mostra "Android (Camera2): 0 câmeras", esse modelo não entrega a câmera a apps comuns: jogue pelo controle remoto.
- **"A TV tem câmera, mas ela não entregou imagem ao jogo":** o Android lista a câmera, mas ela não abriu ou não mandou quadros. Tente de novo; se continuar, a linha "Câmera lida pelo app" do diagnóstico traz o erro.
- **"A TV não liberou a câmera para o jogo":** em Configurações > Aplicativos > Mão quente > Permissões, permita a câmera.
- **"A câmera está em uso por outro programa":** feche o app de videochamada e tente de novo.

Quem usa `adb` vê o diagnóstico completo com `adb logcat -s MaoQuente`.

## Privacidade

O app pede uma única permissão, a de câmera, e não tem permissão de internet. A imagem é analisada
na própria TV, quadro a quadro, só para achar movimento perto da bola. Nada é gravado nem enviado.
Isso vale também quando é o app que lê a câmera: cada quadro vira uma grade pequena de pontos e é descartado em seguida.

## Como o projeto está montado

| Caminho | O que é |
| --- | --- |
| `app/src/main/assets/index.html` | O jogo inteiro: tela, física, sensor de movimento e sons. O sensor compara cada quadro com uma cena de referência que acompanha a imagem com 0,2 s de atraso, com limiar proporcional ao ruído da câmera, para enxergar uma mão pequena, longe e com pouca luz. Com dois jogadores, a mesma imagem alimenta um rastreador de gesto por bola. |
| `app/src/main/java/app/maoquente/tv/MainActivity.java` | A casca Android: mostra a página, pede a permissão de câmera e traduz o controle remoto. |
| `app/src/main/java/app/maoquente/tv/CameraNativa.java` | Lê a câmera pelo Android (Camera2, com a API antiga de reserva) quando a página não a enxerga, e reduz cada quadro para a grade do jogo. |
| `app/src/main/java/app/maoquente/tv/Diagnostico.java` | Monta o texto da tela de diagnóstico da câmera. Só lê informações do aparelho. |
| `app/src/main/AndroidManifest.xml` | Permissão de câmera e registro como app de TV. |
| `app/debug.keystore` | Chave de teste para assinar o APK. Não é segredo: está aqui para todo APK ter a mesma assinatura e a atualização instalar por cima. |
| `tools/baixar_fontes.py` | Na compilação, traz as fontes Doto e Sofia Sans Semi Condensed (licença OFL, do Google Fonts) para dentro do app. |
| `tools/teste_emulador.sh` | Teste automático num emulador de Android TV 11: abre o app, joga pelo controle, responde à pergunta de permissão da câmera, força a câmera lida pelo app por cada caminho, abre o modo de dois jogadores e guarda fotos da tela. |
| `.github/workflows/apk.yml` | A receita que o GitHub segue para compilar, publicar e testar. |

As fotos e o registro do teste mais recente ficam na branch [`teste-emulador`](../../tree/teste-emulador) do repositório
(e também em **Actions > a execução > Artifacts > teste-no-emulador**).
Para desligar o teste, apague do `apk.yml` os passos finais, do "Liberar a virtualização" em diante.

## Compilar no computador (opcional)

Com o Android Studio, abra a pasta do projeto e rode. Pela linha de comando, com JDK 17 e o Android SDK instalados:

    python3 tools/baixar_fontes.py app/src/main/assets/fonts
    ./gradlew assembleDebug

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`.
