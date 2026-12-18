# Car Launcher (launcher da multimídia Adak 9232 / ac8227l)

Launcher em Kotlin, sem bibliotecas externas, para Android 8.1 ou mais novo.
Layout em dp, com as mesmas posições da prévia `previa_home_v3.html` (1024x600).

## 1. Gerar o APK (no Mac)
1. Abra o Android Studio e vá em **File > Open** e escolha a pasta `CarLauncher`.
2. Espere o Gradle sincronizar (a primeira vez baixa dependências; pode demorar).
3. Vá em **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
4. O arquivo sai em `app/build/outputs/apk/debug/app-debug.apk`.

Se aparecer erro de compilação, copie a mensagem completa e me envie.

## 2. Instalar na central
1. Copie o `app-debug.apk` para a central (pendrive ou LocalSend).
2. Em **Ajustes > Segurança**, permita instalar apps de fontes desconhecidas.
3. Abra o APK pelo gerenciador de arquivos e instale.
4. Não defina como padrão ainda. Teste primeiro.

## 3. Configuração inicial (uma vez)
- **Permissão de localização:** aceite quando o app pedir (velocímetro).
- **Acesso a notificações:** em **Ajustes > Acesso a notificações**, ative o **Car Launcher**. Sem isso, o player não mostra a música.
- **Escolher os apps:** **segure** cada ícone da tela. Vai abrir uma lista de apps. Escolha o app daquele atalho (ex.: Spotify em Música, SmartTube em Vídeo, Carlink em CarPlay).
- **Apagar a tela (lâmpada):** na primeira vez, o Android pede para ativar o Car Launcher como administrador de dispositivo. Aceite. Depois disso, a lâmpada apaga a tela.
- **Definir como início:** só quando estiver testado. Em **Ajustes > Apps > Apps padrão > Início**, escolha o Car Launcher. Para voltar ao original, escolha o launcher de fábrica nessa mesma tela.

## 4. O que cada ícone faz
| Ícone | Ação |
|---|---|
| Logo Jeep, relógio, data, clima | Mostra a hora, a data e o clima (clima é fixo, editável em `res/values/strings.xml`) |
| Saudação "Bom dia, Mazzini" | Texto fixo |
| CarPlay (topo) | Abre o app escolhido em `carplay_top` |
| Bluetooth, Wi-Fi, sinal | Abrem as telas de configuração do Android |
| Arquivos | Abre o app escolhido em `files` |
| Personalizar Tema | Abre as configurações de tela (placeholder para a personalização) |
| Lateral: navegação, rádio, música, vídeo, TV, internet, CarPlay | Abrem o app escolhido em cada atalho |
| Velocímetro | Velocidade pelo GPS. Mostra "--" sem sinal |
| Rádio (cartão) | Abre o app do rádio. Setas trocam de faixa/estação |
| Lembretes (setas) | Alternam entre as páginas de lembretes (fixos em `MainActivity.kt`) |
| Player | Título e artista da sessão de mídia (Bluetooth ou CarPlay). Play/pausa/anterior/próxima |
| − 10 + | Diminui, mostra e aumenta o volume de música |
| Lâmpada | Apaga a tela |
| Telefone, câmera frontal, câmera traseira | Abrem o app escolhido em cada atalho |
| Engrenagem | Abre as configurações do Android |
| Grade | Lista todos os apps |

## 5. Limites conhecidos
- **RDS e nome da estação:** o cartão mostra "Jovem Pan" fixo. Para mostrar o RDS real, o app de rádio precisa publicar a informação na sessão de mídia. Se publicar, dá para ligar no código.
- **Câmera traseira:** o app escolhido abre manualmente. A troca automática na ré depende da central (CANBUS).
- **Clima e lembretes:** são fixos. Para atualizar, edite os textos ou ligue a uma fonte de dados.
- **Fonte Noto Sans:** o app usa a fonte padrão do sistema. Para usar a Noto Sans, coloque os arquivos `.ttf` em `res/font/` e troque o estilo dos textos.
