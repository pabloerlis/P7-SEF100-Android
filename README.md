# SEF100 Lab — P7-SEF100-Android

APK laboratório separado do Diagnostic v0.3.0. O firmware do Arduino Mega não é modificado.

## Instalação
Baixe SEF100-Lab.apk em Releases. O pacote br.com.sef100.lab é independente do APK anterior. Configure baud rate e terminador reais do Arduino na aba Ajustes. Conecte somente em bancada isolada.

## Atualizar sem recompilar
A interface autocontida é lab/index.html. Altere o HTML/CSS/JavaScript, incremente a meta sef100-lab-version e preserve a meta sef100-lab-bridge=1. Commit em main. Alterações somente nessa pasta executam os testes JS, não a compilação APK. No aparelho, desconecte USB e use Atualizar na barra nativa. A confirmação mostra a versão e SHA do blob. Anterior restaura a versão previamente ativa; Original restaura a versão incorporada ao APK. O app mantém os arquivos offline. Se a interface falhar, os botões nativos continuam disponíveis (em caso de falha do processo de renderização, reabra o app).

A camada nativa baixa apenas o caminho fixo do GitHub por HTTPS, verifica o tamanho, UTF-8, versão da ponte e hash Git do blob, com limite de 512 KiB. Não há assinatura criptográfica independente do editor: confie nos mantenedores do repositório, proteja a conta/branch e revise o conteúdo antes de aplicar. WebView bloqueia recursos de rede, navegação e acesso a arquivos. A ponte v1 fornece ready(), connect(baud, terminador), disconnect() e request(id, cmd, prefix, timeoutMs, quietMs), respostas por LabHost.reply e estado por LabHost.state. Só há uma transação nativa por vez e apenas em primeiro plano com USB conectado.

## Tempo real
IN? -> IN=16 bits e OUT:24 bits -> OUT=24 bits foram confirmados pelo usuário. OUT? é hipótese de consulta; pode ser desabilitada em Ajustes. Sem sincronismo, não habilitamos as saídas até OUT= válido (via consulta ou inicialização explicitamente autorizada). Cada mudança envia o vetor inteiro, consolidando toques rápidos. A interface distingue seleção pendente e estado confirmado pela resposta, não medição física. Leitura IN? automática, alvo 100 ms, intervalo configurável 25–250 ms, frequência observada e aviso abaixo de 4 Hz. Uma leitura atrasada tem prioridade para não ser bloqueada indefinidamente por escritas. Não é garantia de tempo real rígido. Comandos ACK, modelo, RESET e INA219 ainda dependem de confirmação da API; telemetria opcional com comandos configuráveis. Sem JSON nem expansão de relés.

Timeout de transporte encerra USB; respostas de erro interrompem programas. Parar, perder USB, atualizar ou trocar de tela não garante desenergização física. Use proteção independente. O Lab não envia comandos ao abrir/atualizar enquanto estiver desconectado.

## Desenvolvimento
Java 17, Gradle 8.9, SDK 35. Testes: bash tests/run.sh; node tests/check-lab.mjs. Compilação: gradle :app:assembleDebug. O workflow Android dispara em mudanças da camada nativa ou manualmente. A assinatura debug do CI pode variar entre APKs; não é necessário reinstalar para atualizações HTML.

## Correção nativa 1.0.1
A versão 1.0.0 bloqueava a própria página HTML ao retornar HTTP 403 para todas as requisições. A versão 1.0.1 serve o documento principal em uma URL HTTPS virtual exclusiva, sem rede real, e bloqueia qualquer outra requisição. A mensagem Interface pronta só aparece após confirmação JavaScript. A origem virtual mudou: informe novamente as configurações da versão anterior. Em caso de conflito de assinatura debug, desinstale somente o Lab anterior. O Diagnostic permanece independente.

## Correção nativa 1.0.2 / interface 0.4.1
A barra nativa agora oferece Conectar USB e Desconectar USB. A enumeração ocorre antes de qualquer configuração de baud e independe da WebView. Se não houver driver reconhecido, exibe a quantidade de dispositivos detectados pelo Android e seus identificadores VID:PID. Após selecionar o Arduino, configure o baud real e o terminador; ficam salvos em preferências nativas. A ponte v1 mantém compatibilidade, incluindo connect(baud, terminador), e adiciona chooseUsb(). O transporte serial permanece com o mesmo driver, parâmetros e enquadramento. Por padrão em instalações novas, a consulta OUT? na conexão é opcional e desativada até confirmação de suporte; IN? permanece automático. Configurações já salvas de OUT? são preservadas. O teste em emulador cobre a abertura da interface e a enumeração sem dispositivo físico, não a comunicação com Mega real.

## Lab 1.0.3 / interface 0.5.0
A abertura da porta é adiada até a Activity estar retomada e com foco, com verificação de hasPermission e fallback por consulta durante a autorização. Nenhuma escrita é repetida automaticamente. A espera inicial do Mega passa a 2,2 s. A hipótese de corrida de permissões deve ser confirmada em hardware. Menu Lab reúne atualizações e restaurações. Interface sem rolagem de página, com I/O, Placa, INA, Testes, Serial e Ajustes. Em altura reduzida, I/O se divide em duas subpáginas. Terminal e editor usam páginas; o campo de edição de texto pode ter rolagem interna quando seu conteúdo exceder o espaço. A API permanece inalterada.

## Lab 1.0.4 — diagnóstico da dupla conexão
O estado conectado só é liberado após uma resposta IN= com 16 bits. Após a janela de boot, são feitas até quatro consultas IN? de leitura (1,5 s por resposta), mantendo uma única abertura da porta; nenhum OUT é repetido. O callback de autorização é confrontado com hasPermission e uma resposta negativa recebe uma breve janela de confirmação. Toque na faixa de status para copiar o histórico de enumeração, permissão, abertura, boot e falhas das últimas tentativas. Testes de prontidão simulada não substituem o Arduino físico. Interface 0.5.0 mantida integralmente.

## Histórico de soluções e validação
Consulte [HISTORICO_TECNICO.md](HISTORICO_TECNICO.md) para incidentes, soluções e evidências em bancada. Em 17/12/2026, o usuário confirmou a resolução da dupla tentativa USB no Lab 1.0.4. A causa exata isolada não foi comprovada; preservar a rotina de prontidão serial validada e o diagnóstico nativo.

## Interface 0.5.1 — indicadores e sincronização
Lentes circulares vermelhas (OUT confirmado) e verdes (IN válido); estados desconhecidos apagados/tracejados, escrita pendente em âmbar. A cada conexão consultar IN? primeiro e OUT? em seguida, com polling de entradas ativo. OUT? ativo por padrão após migração única; nenhuma escrita automática. Se OUT? não for suportado, desative e salve em Ajustes > Serial. Se não houver resposta alguma, o transporte nativo 1.0.4 encerra por timeout; o HTML não altera essa política. Sem sincronismo válido, saídas bloqueadas até confirmação ou inicialização autorizada. APK e firmware inalterados.

## Interface 0.5.2 — LEDs físicos em SVG
Entradas verdes acima das saídas vermelhas, logo após o menu I/O. Cada LED tem SVG autocontido com corpo colorido, flange, eletrodos, reflexos e brilho somente após confirmação. A numeração fica sob a lente; as 24 saídas mantêm toda a célula clicável. Estados desconhecidos e pendentes recebem anéis distintos. Em altura muito reduzida (até 350 px de WebView) os bancos usam subpáginas, começando pelas entradas. A rotina USB, API e sincronização da UI 0.5.1 permanecem inalteradas.

## Interface 0.5.3 — LED frontal conforme referência SVG do operador
A vista superior foi substituída pelo componente THT frontal, com cúpula, flange e terminais assimétricos encurtados para o painel. O arco de reflexão direito foi substituído por Bézier interno; todos os reflexos e a emissão central são recortados pela cúpula. LEDs verdes (2×8) acima dos vermelhos clicáveis (3×8), salvo adaptação por altura reduzida. Sincronização, transporte nativo e firmware inalterados.

## Interface 0.5.4 — contraste ON/OFF
Resina escura em OFF, núcleo brilhante em ON e desfoque gaussiano suave somente no halo. Mantidos geometria SVG, numeração, layout, comportamento dos botões e sincronização.

## Interface 0.5.5 — identificação física dos LEDs
Entradas exibidas de 01 a 16 em ordem crescente, associadas aos bits da resposta IN= em ordem inversa (LED 01 recebe a antiga entrada 16). Saídas 17 a 40 em ordem crescente, mantendo a ordem original dos 24 bits OUT (LED 17 é a antiga saída 1). Aparência, API, firmware e sincronização inalterados.

## Interface 0.5.6 — associação inversa das saídas
LED 17 corresponde à posição original 24 de OUT, LED 40 à posição original 1. A associação inversa vale para indicação confirmada, pendência e toque. O vetor serial continua na ordem original; nenhuma inversão global de OUT, alteração de programas ou mudança de firmware. Entradas 01–16 e demais funções preservadas.

## Interface 0.5.8 — Autoteste por realimentação
Em Testes > Autoteste: completo (68 etapas, além da inicialização), modelos P2/P6/P7/P12 com ACK, ACK atual somente leitura, entradas e saídas restantes. OUT 40–25 liga a IN 16–01, na mesma ordem serial; OUT 24–17 não possui retorno físico. A polaridade é selecionável (direta por padrão), espera padrão 100 ms (25–2000). Os modos de escrita exigem MODEL? válido e ACK LOW antes de iniciar, confirmam cada OUT= e param em erro de protocolo; divergências de loopback são registradas. O teste completo termina no modelo P12. Em conclusão normal, solicita 24 zeros; em parada controlada, apenas se a sessão e o modelo estiverem confirmados. Sem repetição de escrita em falha de transporte. Não comprova desenergização física. Testar em bancada isolada; sintaxe de MODEL e ACK e polaridade/tempo precisam de confirmação física.

## Interface 0.5.9 — Kanban de diagnóstico
Em Testes > Autoteste, o painel Kanban é a visualização padrão: pendentes/interrompidos, em execução, aprovados e reprovados. Cartões de modelo/ACK/entradas e canais individuais têm detalhes por toque. Verde exige todos os padrões previstos; divergência é vermelha; resultados incompletos permanecem cinza. Saídas 17–24 são azuis somente após confirmação serial, sem validação física. Relatório técnico e cópia continuam disponíveis. A grade usa duas colunas em retrato e quatro em paisagem larga; rolagem interna. O fluxo de comandos, firmware, USB, mapeamento e SVG dos LEDs não mudam.
