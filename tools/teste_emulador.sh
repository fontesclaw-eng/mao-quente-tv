#!/usr/bin/env bash
# Abre o APK num emulador de Android TV e confere, pelo registro do app e por fotos da tela,
# se o jogo sobe dentro do app e obedece ao controle remoto. Roda no GitHub depois da compilação.
# Uso: bash tools/teste_emulador.sh mao-quente-tv.apk teste
set -u
APK="${1:-mao-quente-tv.apk}"
OUT="${2:-teste}"
APP=app.maoquente.tv
mkdir -p "$OUT"

tecla() { adb shell input keyevent "$1"; sleep "${2:-1}"; }
foto() { adb exec-out screencap -p > "$OUT/$1.png" || true; }
registro() { adb logcat -d -s MaoQuente:V > "$OUT/registro.txt" 2>/dev/null || true; }
conta() { registro; grep -c -- "$1" "$OUT/registro.txt" || true; }   # quantas vezes o trecho já apareceu no registro
espera() {   # espera <segundos> <trecho> <quantas já existiam>: aguarda uma ocorrência nova
  local fim=$((SECONDS + $1))
  while [ "$SECONDS" -lt "$fim" ]; do
    [ "$(conta "$2")" -gt "$3" ] && return 0
    sleep 1
  done
  return 1
}
falhas=0
confere() {   # confere <segundos> <trecho> <quantas já existiam> <o que isso prova>
  if espera "$1" "$2" "$3"; then echo "OK: $4"; else echo "::error::Falhou no emulador: $4"; falhas=$((falhas + 1)); fi
}

adb shell getprop ro.build.version.release | sed 's/^/Android do emulador: /'
adb shell dumpsys package com.google.android.webview com.android.webview 2>/dev/null | grep -m 1 versionName | sed 's/^ */WebView do emulador: /'
adb install -r "$APK" || { echo "::error::O APK não instalou no emulador"; exit 1; }   # sem conceder permissões: a TV vai perguntar
adb logcat -c
adb shell am start -W -n "$APP/.MainActivity"

confere 90 "pronto, tela" 0 "o jogo abre dentro do app"
sleep 3
foto 1-inicio

# Controle remoto: duas setas para baixo chegam em "Jogar com o controle remoto" (a primeira para em "Dois jogadores"); OK confirma.
tecla KEYCODE_DPAD_DOWN
tecla KEYCODE_DPAD_DOWN
tecla KEYCODE_DPAD_CENTER 2
confere 10 "fase ready, modo ptr" 0 "o OK do controle escolhe o modo sem câmera"
foto 2-controle
for _ in 1 2 3 4 5 6 7 8; do tecla KEYCODE_DPAD_CENTER 1.3; done
confere 5 "fase playing" 0 "o OK do controle arremessa e a partida começa"
foto 3-jogando

# Voltar abre a pausa; a seta para cima dá a volta até "Sair para o início".
inicios=$(conta "fase attract")
tecla KEYCODE_BACK 1.5
foto 4-pausa
tecla KEYCODE_DPAD_UP
tecla KEYCODE_DPAD_CENTER 2
confere 5 "fase attract" "$inicios" "o Voltar abre a pausa e dá para sair para o início"

# Câmera pelo caminho de verdade: o app está sem a permissão, a TV pergunta e o OK do controle responde.
# Daqui em diante é informativo: o emulador pode não ter câmera, e a pergunta muda de uma versão do Android para outra.
camera_do_emulador=0
ligadas=$(conta "câmera ligada")
tecla KEYCODE_DPAD_CENTER 5            # "Ligar a câmera": deve abrir a pergunta da TV
foto 5-pergunta-da-camera
adb shell dumpsys window 2>/dev/null | grep -m 1 mCurrentFocus | sed 's/^ */Janela em foco: /'
tecla KEYCODE_DPAD_CENTER 1            # confirma a opção em foco
if espera 10 "câmera ligada" "$ligadas"; then
  echo "OK: a TV perguntou, o OK do controle permitiu e a câmera ligou"
  camera_do_emulador=1
else
  echo "::notice::A pergunta de permissão não se resolveu com um OK (veja a foto 5); repetindo com a permissão concedida por fora"
  adb shell am force-stop "$APP"
  adb shell pm grant "$APP" android.permission.CAMERA
  prontos=$(conta "pronto, tela")
  adb shell am start -W -n "$APP/.MainActivity" > /dev/null
  espera 60 "pronto, tela" "$prontos" || true
  sleep 3
  tecla KEYCODE_DPAD_CENTER 1
  if espera 10 "câmera ligada" "$ligadas"; then echo "OK: com a permissão já concedida, a câmera do emulador chegou ao jogo"; camera_do_emulador=1
  else echo "::notice::Câmera no emulador: $(grep -o 'câmera recusada.*' "$OUT/registro.txt" | tail -n 1) (o emulador pode não ter câmera)"; fi
fi
sleep 3
foto 6-posicao-da-bola
tecla KEYCODE_DPAD_CENTER 4            # confirma a posição da bola
foto 7-aquecimento

# Diagnóstico da câmera: Voltar (pausa) > Ajustes > último botão. Depois, "Procurar a câmera de novo" reabre o app.
tecla KEYCODE_BACK 1.5
tecla KEYCODE_DPAD_DOWN
tecla KEYCODE_DPAD_DOWN
tecla KEYCODE_DPAD_CENTER 1.5          # Ajustes
tecla KEYCODE_DPAD_UP                  # dá a volta até o último botão: Diagnóstico da câmera
diags=$(conta "diag: Android (Camera2)")
tecla KEYCODE_DPAD_CENTER 2
foto 8-diagnostico
if espera 5 "diag: Android (Camera2)" "$diags"; then echo "OK: a tela de diagnóstico abre e lista as câmeras do Android"
else echo "::notice::A tela de diagnóstico não abriu pelo caminho Voltar > Ajustes (veja a foto 8)"; fi
antes=$(adb shell pidof "$APP" | tr -d '\r')
prontos=$(conta "pronto, tela")
ligadas=$(conta "câmera ligada")
tecla KEYCODE_DPAD_CENTER 1            # Procurar a câmera de novo: fecha o processo e reabre já ligando a câmera
if espera 40 "pronto, tela" "$prontos" && espera 15 "câmera ligada" "$ligadas"; then
  depois=$(adb shell pidof "$APP" | tr -d '\r')
  if [ -n "$depois" ] && [ "$antes" != "$depois" ]; then echo "OK: o app reabriu num processo novo ($antes -> $depois) e ligou a câmera sozinho"
  else echo "::notice::O app ligou a câmera de novo, mas o processo parece o mesmo ($antes -> $depois)"; fi
else
  echo "::notice::O app não reabriu sozinho depois de \"Procurar a câmera de novo\" (veja a foto 9)"
fi
sleep 3
foto 9-depois-de-reabrir

# Câmera lida pelo app, para as TVs em que a página não enxerga a câmera do Android. O teste força esse caminho
# três vezes: só pela Camera2, só pela API antiga e com a Camera2 "muda", para o app trocar sozinho para a antiga.
# Em cada uma, a página tem de receber quadros do app (ela anota quantos, em janelas de 2 s). Com câmera no emulador,
# uma falha aqui reprova o teste.
n=10
for caminho in 2 1 3; do
  case "$caminho" in
    2) nome="Camera2"; trecho="pelo app em .* s: [1-9][0-9]* quadros.*; ligada (Camera2" ;;
    1) nome="API antiga"; trecho="pelo app em .* s: [1-9][0-9]* quadros.*; ligada (API antiga" ;;
    *) nome="troca da Camera2 para a API antiga"; trecho="pelo app em .* s: [1-9][0-9]* quadros.*; ligada (API antiga.*a Camera2 falhou: sem imagem" ;;
  esac
  adb shell am force-stop "$APP"
  prontos=$(conta "pronto, tela")
  quadros=$(conta "$trecho")
  adb shell am start -W -n "$APP/.MainActivity" --ez ligar true --ei camera_nativa "$caminho" > /dev/null
  if espera 40 "pronto, tela" "$prontos" && espera 40 "$trecho" "$quadros"; then
    echo "OK: câmera lida pelo app ($nome): $(grep -o 'câmera pelo app em .*' "$OUT/registro.txt" | tail -n 1)"
  elif [ "$camera_do_emulador" = 1 ]; then
    echo "::error::Falhou no emulador: câmera lida pelo app ($nome): $(grep -o 'câmera pelo app.*' "$OUT/registro.txt" | tail -n 1)"
    falhas=$((falhas + 1))
  else
    echo "::notice::Câmera lida pelo app ($nome) sem resultado, e o emulador não mostrou câmera antes: $(grep -o 'câmera pelo app.*' "$OUT/registro.txt" | tail -n 1)"
  fi
  sleep 5                                # dá tempo de a terceira janela de 2 s entrar no registro
  foto "$n-camera-pelo-app-$caminho"
  registro
  grep -o 'câmera pelo app em .*' "$OUT/registro.txt" | tail -n 1 | sed 's/^/   depois: /'
  n=$((n + 1))
done

# Dois jogadores: com câmera no emulador, a segunda opção da tela inicial liga a câmera e abre o aquecimento de dois.
if [ "$camera_do_emulador" = 1 ]; then
  adb shell am force-stop "$APP"
  prontos=$(conta "pronto, tela")
  duplas=$(conta "fase warmup, modo cam, dois jogadores")
  adb shell am start -W -n "$APP/.MainActivity" > /dev/null
  espera 60 "pronto, tela" "$prontos" || true
  sleep 3
  tecla KEYCODE_DPAD_DOWN
  tecla KEYCODE_DPAD_CENTER 2
  confere 30 "fase warmup, modo cam, dois jogadores" "$duplas" "a opção \"Dois jogadores\" liga a câmera e abre o aquecimento de dois"
  sleep 4
  foto 13-dois-jogadores
  tecla KEYCODE_BACK 1.5
  foto 14-dois-jogadores-pausa
else
  echo "::notice::Sem câmera no emulador: o modo de dois jogadores não foi aberto aqui"
fi

# A câmera que para no meio do jogo. O teste força os dois defeitos de mentira de CameraNativa: um erro avisado pela
# câmera depois de alguns quadros (4) e a imagem que deixa de chegar sem aviso nenhum (5). Nos dois, o app tem de
# religar a câmera sozinho, a página tem de voltar a receber quadros e o jogo não pode cair na tela inicial.
# Depois de cada um, o teste abre o diagnóstico (Voltar > Ajustes > último botão) e, nele, o histórico.
abre_diagnostico() {   # da partida até a tela de diagnóstico
  tecla KEYCODE_BACK 1.5
  tecla KEYCODE_DPAD_DOWN
  tecla KEYCODE_DPAD_DOWN
  tecla KEYCODE_DPAD_CENTER 1.5          # Ajustes
  tecla KEYCODE_DPAD_UP                  # dá a volta até o último botão: Diagnóstico da câmera
  tecla KEYCODE_DPAD_CENTER 2
}
recebendo="diag: Jogo: câmera ligada, lida pelo app; a página recebe [1-9][0-9]* quadros/s"
n=15
for caminho in 4 5; do
  case "$caminho" in
    4) nome="erro avisado pela câmera"; parou="histórico: câmera: parou no meio do jogo (erro de mentira" ;;
    *) nome="imagem que deixa de chegar"; parou="histórico: câmera: parou no meio do jogo (a imagem parou de chegar" ;;
  esac
  if [ "$camera_do_emulador" != 1 ]; then echo "::notice::Sem câmera no emulador: a câmera que para no meio do jogo ($nome) não foi exercitada aqui"; continue; fi
  adb shell am force-stop "$APP"
  prontos=$(conta "pronto, tela")
  paradas=$(conta "$parou")
  voltas=$(conta "histórico: câmera: imagem de volta")
  esperas=$(conta "câmera: a imagem parou; o jogo espera")
  retomadas=$(conta "câmera: imagem de volta depois de")
  adb shell am start -W -n "$APP/.MainActivity" --ez ligar true --ei camera_nativa "$caminho" > /dev/null
  if espera 40 "pronto, tela" "$prontos" && espera 60 "$parou" "$paradas" && espera 40 "histórico: câmera: imagem de volta" "$voltas"; then
    echo "OK: câmera que para no meio do jogo ($nome): o app religou a câmera sozinho ($(grep -o 'histórico: câmera: imagem de volta.*' "$OUT/registro.txt" | tail -n 1))"
    inicios=$(conta "fase attract")
    recusas=$(conta "câmera recusada")
    if [ "$caminho" = 5 ]; then   # aqui a imagem falta por vários segundos: a página tem de avisar, esperar e retomar
      confere 5 "câmera: a imagem parou; o jogo espera" "$esperas" "sem imagem, a partida espera parada em vez de voltar ao início"
      confere 10 "câmera: imagem de volta depois de" "$retomadas" "a partida retoma quando a imagem volta"
    fi
    sleep 7                              # duas janelas de 2 s da contagem de quadros da página, já depois da religada
    diags=$(conta "$recebendo")
    abre_diagnostico
    confere 6 "$recebendo" "$diags" "depois de religada ($nome), a página continua recebendo quadros do app"
    foto "$n-diagnostico-depois-de-religar"
    tecla KEYCODE_DPAD_RIGHT             # do botão "Procurar a câmera de novo" para "Ver o histórico"
    tecla KEYCODE_DPAD_CENTER 1.5
    foto "$((n + 1))-historico"
    if [ "$(conta "fase attract")" -gt "$inicios" ] || [ "$(conta "câmera recusada")" -gt "$recusas" ]; then
      echo "::error::Falhou no emulador: depois de religada ($nome), o jogo voltou à tela inicial"
      falhas=$((falhas + 1))
    else
      echo "OK: depois de religada ($nome), o jogo seguiu na partida, sem voltar à tela inicial"
    fi
  else
    echo "::error::Falhou no emulador: câmera que para no meio do jogo ($nome): $(grep -o 'histórico: câmera:.*' "$OUT/registro.txt" | tail -n 2 | tr '\n' ' ')"
    falhas=$((falhas + 1))
  fi
  n=$((n + 2))
done

# Outra janela por cima do jogo, sem tirá-lo da tela: no Android TV, as Configurações abrem num painel de lado, por
# cima do app. Para o Android o jogo fica "em pausa", mas continua visível: a câmera tem de seguir ligada e o jogo não
# pode voltar à tela inicial. Se neste emulador a janela cobrir a tela inteira, o Android tira o jogo da tela, a
# câmera desliga de propósito, e o teste só informa.
if [ "$camera_do_emulador" = 1 ]; then
  adb shell am force-stop "$APP"
  prontos=$(conta "pronto, tela")
  ritmos=$(conta "pelo app em .* s: [1-9][0-9]* quadros")
  adb shell am start -W -n "$APP/.MainActivity" --ez ligar true --ei camera_nativa 0 > /dev/null
  if espera 40 "pronto, tela" "$prontos" && espera 40 "pelo app em .* s: [1-9][0-9]* quadros" "$ritmos"; then
    cobertas=$(conta "histórico: outra janela passou por cima do jogo")
    saidas=$(conta "histórico: o jogo saiu da tela")
    desligadas=$(conta "histórico: câmera: desligada")
    inicios=$(conta "fase attract")
    frentes=$(conta "histórico: o jogo voltou para a frente")
    adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
    if espera 15 "histórico: outra janela passou por cima do jogo" "$cobertas"; then
      sleep 6
      foto 19-outra-janela-por-cima
      adb shell dumpsys window 2>/dev/null | grep -m 1 mCurrentFocus | sed 's/^ */   janela em foco: /'
      adb shell dumpsys media.camera 2>/dev/null | grep -A 3 "Active Camera Clients" | sed 's/^/   câmeras em uso no Android: /'
      if [ "$(conta "histórico: o jogo saiu da tela")" -gt "$saidas" ]; then
        echo "::notice::A janela de teste cobriu a tela inteira neste emulador e o Android tirou o jogo da tela: a pausa passageira não foi exercitada"
      elif [ "$(conta "histórico: câmera: desligada")" -gt "$desligadas" ] || [ "$(conta "fase attract")" -gt "$inicios" ]; then
        echo "::error::Falhou no emulador: com outra janela por cima do jogo, a câmera desligou ou o jogo voltou ao início"
        falhas=$((falhas + 1))
      else
        echo "OK: com outra janela por cima do jogo, a câmera segue ligada e o jogo não volta ao início"
        tecla KEYCODE_BACK 2               # fecha a janela de cima
        if espera 10 "histórico: o jogo voltou para a frente" "$frentes"; then
          sleep 5
          diags=$(conta "$recebendo")
          abre_diagnostico
          confere 6 "$recebendo" "$diags" "de volta à frente, a página continua recebendo quadros do app"
          foto 20-depois-da-outra-janela
        else
          echo "::notice::A janela de teste não fechou com um Voltar (veja a foto 19): a volta do jogo à frente não foi conferida"
        fi
      fi
    else
      echo "::notice::Não deu para abrir outra janela por cima do jogo neste emulador: a pausa passageira não foi exercitada"
    fi
  else
    echo "::notice::A câmera lida pelo app não ligou para o teste da outra janela por cima: $(grep -o 'câmera pelo app.*' "$OUT/registro.txt" | tail -n 1)"
  fi
fi

# O processo da página do jogo cai com a câmera ligada (numa TV de pouca memória, o Android às vezes o encerra).
# O teste derruba esse processo por fora: o app tem de anotar a queda e recomeçar já com a câmera ligada.
# Derrubar um processo pede permissão de administrador no emulador; sem ela, o teste só informa.
if [ "$camera_do_emulador" = 1 ]; then
  adb shell am force-stop "$APP"
  prontos=$(conta "pronto, tela")
  ritmos=$(conta "pelo app em .* s: [1-9][0-9]* quadros")
  adb shell am start -W -n "$APP/.MainActivity" --ez ligar true --ei camera_nativa 0 > /dev/null
  if espera 40 "pronto, tela" "$prontos" && espera 40 "pelo app em .* s: [1-9][0-9]* quadros" "$ritmos"; then
    quedas=$(conta "histórico: o processo da página do jogo caiu")
    recomecos=$(conta "recomeçando com a câmera, depois da queda da página")
    ligadas=$(conta "câmera ligada pelo app")
    adb root > /dev/null 2>&1 || true
    sleep 3
    adb wait-for-device
    pagina=$(adb shell ps -A 2>/dev/null | grep sandboxed_process | awk '{print $2}' | head -n 1 | tr -d '\r')
    if [ -n "$pagina" ]; then adb shell kill -9 "$pagina" > /dev/null 2>&1 || true; fi
    if [ -n "$pagina" ] && espera 20 "histórico: o processo da página do jogo caiu" "$quedas"; then
      if espera 30 "recomeçando com a câmera, depois da queda da página" "$recomecos" && espera 40 "câmera ligada pelo app" "$ligadas"; then
        echo "OK: o processo da página caiu com a câmera ligada, e o app anotou a queda e recomeçou com a câmera"
      else
        echo "::error::Falhou no emulador: o processo da página caiu e o app não recomeçou com a câmera"
        falhas=$((falhas + 1))
      fi
      sleep 4
      foto 21-depois-da-queda-da-pagina
    else
      echo "::notice::Não deu para derrubar o processo da página neste emulador (processo: ${pagina:-não encontrado}): a volta depois da queda não foi exercitada"
    fi
  else
    echo "::notice::A câmera lida pelo app não ligou para o teste da queda da página"
  fi
fi

adb logcat -d > "$OUT/registro-completo.txt" 2>/dev/null || true
registro
echo "----- registro do app -----"
cat "$OUT/registro.txt"
exit "$falhas"
