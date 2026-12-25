#!/usr/bin/env bash
# Abre o APK num emulador de Android TV e confere, pelo registro do app e por fotos da tela,
# se o jogo sobe dentro do app e obedece ao controle remoto. Roda no GitHub depois da compilação.
# Uso: bash tools/teste_emulador.sh mao-quente-tv.apk teste
set -u
APK="${1:-mao-quente-tv.apk}"
OUT="${2:-teste}"
mkdir -p "$OUT"

tecla() { adb shell input keyevent "$1"; sleep "${2:-1}"; }
foto() { adb exec-out screencap -p > "$OUT/$1.png" || true; }
registro() { adb logcat -d -s MaoQuente:V > "$OUT/registro.txt" 2>/dev/null || true; }
espera() {   # espera <segundos> <trecho do registro>
  local fim=$((SECONDS + $1))
  while [ "$SECONDS" -lt "$fim" ]; do
    registro
    grep -q "$2" "$OUT/registro.txt" && return 0
    sleep 1
  done
  return 1
}
falhas=0
confere() {   # confere <segundos> <trecho do registro> <o que isso prova>
  if espera "$1" "$2"; then echo "OK: $3"; else echo "::error::Falhou no emulador: $3"; falhas=$((falhas + 1)); fi
}

adb shell getprop ro.build.version.release | sed 's/^/Android do emulador: /'
adb shell dumpsys package com.google.android.webview com.android.webview 2>/dev/null | grep -m 2 versionName | sed 's/^ */WebView do emulador: /'
adb install -r -g "$APK" || { echo "::error::O APK não instalou no emulador"; exit 1; }
adb logcat -c
adb shell am start -W -n app.maoquente.tv/.MainActivity

confere 90 "pronto, tela" "o jogo abre dentro do app"
sleep 3
foto 1-inicio

# Controle remoto: uma seta para baixo chega em "Jogar com o controle remoto"; OK confirma.
tecla KEYCODE_DPAD_DOWN
tecla KEYCODE_DPAD_CENTER 2
confere 10 "fase ready, modo ptr" "o OK do controle escolhe o modo sem câmera"
foto 2-controle
for _ in 1 2 3 4 5 6 7 8; do tecla KEYCODE_DPAD_CENTER 1.3; done
confere 5 "fase playing" "o OK do controle arremessa e a partida começa"
foto 3-jogando

# Voltar abre a pausa; a seta para cima dá a volta até "Sair para o início".
tecla KEYCODE_BACK 1.5
foto 4-pausa
tecla KEYCODE_DPAD_UP
tecla KEYCODE_DPAD_CENTER 2
confere 5 "fase attract" "o Voltar abre a pausa e dá para sair para o início"

# Câmera: só informativo, porque o emulador pode não ter câmera nenhuma.
tecla KEYCODE_DPAD_CENTER 6
registro
if grep -q "câmera ligada" "$OUT/registro.txt"; then echo "OK: a câmera do emulador chegou ao jogo"
else echo "::notice::Câmera no emulador: $(grep -o 'câmera recusada.*' "$OUT/registro.txt" | tail -1 || true) (o emulador pode não ter câmera)"; fi
foto 5-camera
tecla KEYCODE_DPAD_CENTER 4
foto 6-depois-da-posicao

adb logcat -d > "$OUT/registro-completo.txt" 2>/dev/null || true
registro
echo "----- registro do app -----"
cat "$OUT/registro.txt"
exit "$falhas"
