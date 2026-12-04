# ChatLivro

App Android que lê livros EPUB como uma conversa de chat: cada parágrafo chega como uma mensagem, com modo automático e narração por voz (TTS).

## Recursos
- Biblioteca de EPUBs com capa, busca e progresso de leitura
- Leitura parágrafo a parágrafo em balões de chat, com sumário de capítulos
- Modo automático com velocidade ajustável (palavras/min)
- Narração com escolha de idioma e de voz (português primeiro)
- Voz natural opcional (IA local Piper, roda no celular sem internet): baixe em Configurações → Escolher voz da narração
- Destaque da palavra que a voz está lendo, sincronizado com o áudio (pode desligar em Configurações)
- Modo soneca: escolha um tempo (⋮ → Modo soneca) e a leitura automática/narração pausa sozinha; no chat aparece onde o modo soneca foi ligado e onde a leitura parou
- Favoritar parágrafos e escrever opiniões; tudo reunido na tela de Favoritos, de todos os livros
- Contador de parágrafos em cada balão (ex.: 2% · 30/600)
- Tema claro/escuro e tamanho de texto ajustável

## Baixar
Baixe o APK pronto na página de [Releases](https://github.com/paulor8bit/Leitor-Epub/releases/latest) e instale no Android 6.0 ou mais novo, em celulares de 64 bits (arm64). Pode ser preciso permitir "instalar apps de fontes desconhecidas".

## Como compilar
O projeto não usa Android Studio nem Gradle: o `build.sh` chama direto `aapt`, `javac`, `dalvik-exchange`, `zipalign` e `apksigner`.

### Debian / Ubuntu (ou Termux com proot-distro Ubuntu)
```bash
sudo apt install openjdk-17-jdk-headless aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
./build.sh
```

O APK fica em `build/ChatLivro.apk`. Na primeira compilação o `build.sh` baixa a biblioteca de voz natural ([sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 1.13.8, só arm64).

### Outros sistemas
Instale o Android SDK (build-tools e a plataforma android-23) e aponte o `android.jar`:
```bash
ANDROID_JAR=$ANDROID_HOME/platforms/android-23/android.jar ./build.sh
```
Se o `dalvik-exchange` não existir, use o `d8` do build-tools no lugar dele.

### Opções
- `COPY_APK_TO=/pasta ./build.sh`: depois de compilar, copia o APK para essa pasta (por exemplo `/sdcard/Download` no Termux).
- Na primeira compilação é criada uma chave de depuração `debug.keystore`, que fica fora do git. Um APK assinado com outra chave não instala por cima do APK das Releases: desinstale antes.
