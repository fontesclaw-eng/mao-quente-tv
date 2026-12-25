#!/usr/bin/env python3
"""Traz as duas fontes do jogo para dentro do app.

A versão web carrega Doto e Sofia Sans Semi Condensed do Google Fonts. O app não tem acesso à internet,
então a compilação baixa as mesmas fontes uma vez e grava, na pasta indicada, os arquivos .woff2 e um
fonts.css que aponta para eles. Se o download falhar, a compilação segue e o jogo usa as fontes da TV.

Uso: python3 tools/baixar_fontes.py app/src/main/assets/fonts
"""
import pathlib
import re
import sys
import time
import urllib.request

# O mesmo pedido que o index.html faz ao Google Fonts.
CSS_URL = ('https://fonts.googleapis.com/css2?family=Doto:wght@700;900'
           '&family=Sofia+Sans+Semi+Condensed:wght@400;600;800&display=swap')
# Com identificação de navegador atual, o Google responde com arquivos .woff2.
NAVEGADOR = 'Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36'
ALFABETOS = ('latin', 'latin-ext')   # o que o português usa
BLOCO = re.compile(r'/\*\s*([\w-]+)\s*\*/\s*(@font-face\s*\{[^}]*\})')
ARQUIVO = re.compile(r'url\((https://fonts\.gstatic\.com/[^)\s]+\.woff2)\)')


def buscar(url, tentativas=3):
    erro = None
    for n in range(tentativas):
        try:
            pedido = urllib.request.Request(url, headers={'User-Agent': NAVEGADOR})
            with urllib.request.urlopen(pedido, timeout=30) as resposta:
                return resposta.read()
        except Exception as e:   # rede instável: tenta de novo
            erro = e
            time.sleep(2 * (n + 1))
    raise erro


def espelhar(css, baixar):
    """Devolve (css reescrito, {nome do arquivo: bytes}) só com os alfabetos de ALFABETOS."""
    nomes, arquivos, blocos = {}, {}, []
    for alfabeto, bloco in BLOCO.findall(css):
        if alfabeto not in ALFABETOS:
            continue
        achado = ARQUIVO.search(bloco)
        if not achado:
            raise ValueError('bloco sem arquivo .woff2: ' + bloco[:80])
        url = achado.group(1)
        if url not in nomes:
            dados = baixar(url)
            if dados[:4] != b'wOF2':
                raise ValueError('não é um arquivo woff2: ' + url)
            nomes[url] = 'f%d.woff2' % len(nomes)
            arquivos[nomes[url]] = dados
        blocos.append('/* %s */\n%s' % (alfabeto, bloco.replace(url, nomes[url])))
    if not blocos:
        raise ValueError('a resposta do Google Fonts veio sem blocos latinos')
    return '\n'.join(blocos) + '\n', arquivos


def main(destino):
    pasta = pathlib.Path(destino)
    try:
        css, arquivos = espelhar(buscar(CSS_URL).decode('utf-8'), buscar)
    except Exception as e:
        print('::warning::Fontes do jogo não baixadas (%s). O app vai usar as fontes da própria TV.' % e)
        return 0
    pasta.mkdir(parents=True, exist_ok=True)
    for nome, dados in arquivos.items():
        (pasta / nome).write_bytes(dados)
    (pasta / 'fonts.css').write_text(css, encoding='utf-8')
    print('Fontes no pacote: %d arquivos, %d KB.' % (len(arquivos), sum(map(len, arquivos.values())) // 1024))
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else 'app/src/main/assets/fonts'))
