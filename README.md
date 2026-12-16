# P7 SEF100 Android

Cliente Android USB serial OTG para API TEXTO do Arduino Mega 2560. Não altera o firmware.

## APK

Acesse Actions > Build Android APK e baixe o artifact SEF100-Diagnostic-debug após uma compilação bem-sucedida. Android 7.0 ou superior.

## Utilização

Conecte por cabo OTG. Informe o baud rate real do firmware, selecione LF/CRLF/CR e confira PING e HELP. O painel de referência requer confirmação da sintaxe dos comandos e ordem dos bits antes de executar escritas. O terminal aceita os comandos adicionais da API TEXTO. Os 24 botões representam uma proposta local, não uma medição física.

Programas automáticos: uma linha por etapa (COMANDO | regex da resposta completa), WAIT em milissegundos ou comentário #. Repetições, timeout e geração Walking Bit. Não use na máquina em produção. Parada, timeout ou perda de USB não garante desativação das saídas; use proteção independente. O aplicativo não envia comandos automaticamente ao conectar.

## Compilação

Java 17, Gradle 8.9, Android SDK 35, AGP 8.7.3. Execute bash tests/run.sh e gradle :app:assembleDebug. Dependência USB Serial via JitPack. Comunicação e comandos ainda precisam ser validados com hardware real.
