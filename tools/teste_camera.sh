#!/usr/bin/env bash
# Testa a parte do app que cuida da câmera (CameraNativa e Historico) sem Android nenhum: os dois arquivos de verdade
# são compilados junto com um "Android de mentira" (tools/camera-de-mentira), em que a câmera e o relógio obedecem ao
# teste. Assim dá para conferir, em segundos, o que o app faz quando a câmera cai, some ou para de mandar imagem no
# meio de uma partida. Só precisa de Java (JDK 11 ou mais novo).
# Uso: bash tools/teste_camera.sh
set -eu
cd "$(dirname "$0")/.."
saida="$(mktemp -d)"
trap 'rm -rf "$saida"' EXIT
# shellcheck disable=SC2046
javac -encoding UTF-8 -proc:none -nowarn -d "$saida" $(find tools/camera-de-mentira -name '*.java') \
  app/src/main/java/app/maoquente/tv/CameraNativa.java app/src/main/java/app/maoquente/tv/Historico.java
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$saida" app.maoquente.tv.TesteCamera
