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

# Controle remoto: uma seta para baixo chega em "Jogar com o controle remoto"; OK confirma.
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
ligadas=$(conta "câmera ligada")
tecla KEYCODE_DPAD_CENTER 5            # "Ligar a câmera": deve abrir a pergunta da TV
foto 5-pergunta-da-camera
adb shell dumpsys window 2>/dev/null | grep -m 1 mCurrentFocus | sed 's/^ */Janela em foco: /'
tecla KEYCODE_DPAD_CENTER 1            # confirma a opção em foco
if espera 10 "câmera ligada" "$ligadas"; then
  echo "OK: a TV perguntou, o OK do controle permitiu e a câmera ligou"
else
  echo "::notice::A pergunta de permissão não se resolveu com um OK (veja a foto 5); repetindo com a permissão concedida por fora"
  adb shell am force-stop "$APP"
  adb shell pm grant "$APP" android.permission.CAMERA
  prontos=$(conta "pronto, tela")
  adb shell am start -W -n "$APP/.MainActivity" > /dev/null
  espera 60 "pronto, tela" "$prontos" || true
  sleep 3
  tecla KEYCODE_DPAD_CENTER 1
  if espera 10 "câmera ligada" "$ligadas"; then echo "OK: com a permissão já concedida, a câmera do emulador chegou ao jogo"
  else echo "::notice::Câmera no emulador: $(grep -o 'câmera recusada.*' "$OUT/registro.txt" | tail -n 1) (o emulador pode não ter câmera)"; fi
fi
sleep 3
foto 6-posicao-da-bola
tecla KEYCODE_DPAD_CENTER 4            # confirma a posição da bola
foto 7-aquecimento

adb logcat -d > "$OUT/registro-completo.txt" 2>/dev/null || true
registro
echo "----- registro do app -----"
cat "$OUT/registro.txt"
exit "$falhas"
