<p align="center">
  <img src="iconos-mp3/canonicos/logo-transparente-1024.png" alt="Directo MP3" width="400">
</p>

<p align="center">
  <b>Reprodutor de música para Android e Android TV, com sua biblioteca local e busca online opcional.</b><br>
  Android 7.0+ (Celular, Tablet e Android TV)
</p>

<p align="center">
  <a href="README.md">English</a> · <a href="README.es.md">Español</a> · <b>Português</b>
</p>

---

## Visão geral

Directo MP3 é um reprodutor de música leve e sem anúncios feito para celulares Android, tablets e
Android TV. Reproduza músicas salvas no seu dispositivo ou em pen drives USB, organize sua coleção
com playlists e favoritos e, se quiser, busque, ouça ou baixe faixas online na mesma interface.

O app sempre abre diretamente na sua biblioteca local e funciona totalmente offline, a menos que
você escolha usar a busca online.

## Recursos

- **Música local e USB:** encontra automaticamente as músicas do dispositivo e permite escolher
  pastas em armazenamento externo ou USB.
- **Feito para toque e controle de TV:** menu lateral e deslize horizontal entre seções no celular
  e tablet; navegação completa pelo controle remoto (D-pad) na Android TV.
- **Visualização em lista e grade:** alterne entre listas compactas e grades com capas.
- **Reprodutor completo:** reprodução em segundo plano, fila, aleatório, repetição, temporizador,
  capa em tela cheia e fundos dinâmicos de artistas.
- **Sua coleção organizada:** playlists personalizadas (com reordenação e seleção múltipla),
  favoritos e histórico de reprodução.
- **Capas e dados automáticos:** completa capas e informações ausentes das suas músicas.
- **Busca online e downloads opcionais:** busque, reproduza e baixe do YouTube, SoundCloud e
  Bandcamp com gerenciador de downloads integrado (pode ser ativado ou desativado nas Configurações).
- **Multilíngue:** disponível em inglês, espanhol e português, com escala de interface ajustável na
  TV.
- **Atualizações no app:** avisa quando há uma nova versão disponível e verifica cada download
  automaticamente.

## Download e instalação

1. Baixe o `.apk` mais recente em [Releases](https://github.com/orymizak/directo-mp3/releases).
2. Abra o arquivo no seu celular Android, tablet ou Android TV (o mesmo APK universal funciona em
   todos) e permita a instalação de fontes desconhecidas, se solicitado.
3. Conceda permissão de acesso a áudio na primeira abertura para escanear sua biblioteca.

Atualizações futuras podem ser verificadas e instaladas em **Configurações › Geral › Verificar
atualizações agora**.

## Requisitos

- **Android ou Android TV 7.0+** (celular, tablet ou TV)

## Créditos e licença

Directo MP3 é software livre licenciado sob [GPL-3.0](LICENSE). Todos os componentes e licenças
estão listados em [`LICENCIAS.md`](LICENCIAS.md), incluindo:

- [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0)
- [AndroidX Media3 / ExoPlayer](https://github.com/androidx/media) e [OkHttp](https://github.com/square/okhttp) (Apache-2.0)
- [Material Design Icons](https://github.com/Templarian/MaterialDesign) (Apache-2.0)
- Fotos dinâmicas de artistas do Wikimedia Commons / Wikidata (créditos individuais em **Configurações › Sobre › Créditos**)

<details>
<summary>Compilar a partir do código-fonte (para desenvolvedores)</summary>

Requer JDK 17 e Android SDK (`compileSdk 34`).

```bash
./gradlew assembleDebug    # APK de depuração
./gradlew assembleRelease  # APK de release (assine com seu keystore antes de instalar)
```

- As strings da interface são geradas a partir de `scripts/i18n/strings.py` (`python3 scripts/i18n/strings.py`).
- A assinatura de release lê `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` e
  `RELEASE_KEY_PASSWORD` de propriedades do Gradle ou variáveis de ambiente.
- Cada release deve anexar o `.apk` assinado e `SHA256SUMS.txt` (`shasum -a 256 *.apk > SHA256SUMS.txt`).

</details>
