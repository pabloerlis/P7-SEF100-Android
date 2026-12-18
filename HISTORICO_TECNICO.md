# Histórico técnico de soluções — SEF100 Lab

Registro cumulativo de problemas, evidências, decisões, correções e validação em bancada. Não confundir uma hipótese de causa com uma causa comprovada nem testes de software com validação física.

## Estado de referência — 17/12/2026

- APK: **1.0.4-lab**; interface: **0.5.0**.
- Referência de código: [edde498](https://github.com/pabloerlis/P7-SEF100-Android/commit/edde4985ee0e7bef2032056cd6d9882260fbd8fa).
- **Dupla tentativa de conexão USB: resolvida em bancada**, conforme relato do usuário em 17/12/2026: "Corrigiu o USB."
- A causa física exata da falha inicial não foi isolada por logs. A solução validada combina confirmação de permissão e confirmação de prontidão serial mantendo a porta aberta.
- Firmware do Arduino Mega 2560 permanece inalterado. API TEXTO; sem JSON nem expansão de relés neste aplicativo.

## Registro de soluções

| ID | Versão | Problema / necessidade | Solução adotada | Evidência / estado |
|---|---|---|---|---|
| S01 | Diagnostic 0.3.0 | Modo manual bloqueado, apesar de terminal funcional | Referência do protocolo observado: IN? → IN=16 bits; OUT:24 bits → OUT=24 bits. Remover bloqueio de perfil e enviar vetor completo após alteração. | Terminal confirmado pelo usuário; comportamento manual e frequência efetiva ainda exigem validação específica. |
| S02 | Lab 1.0.0 / UI 0.4.0 | Recompilar APK a cada mudança | Separar transporte USB e recuperação nativos da interface HTML/CSS/JS atualizável por GitHub. Armazenamento offline, versões anterior/original e verificação do blob. | Implementado; testes Java/JS e compilação aprovados. Atualização e restauração em aparelho ainda sem confirmação explícita. |
| S03 | Lab 1.0.1 | WebView exibia ERR_HTTP_RESPONSE_CODE_FAILURE | Servir HTML em URL virtual exclusiva, aceitar somente a requisição principal autorizada, bloquear outras requisições e confirmar prontidão da ponte JS. | Interceptador anterior retornava 403 indiscriminadamente. Teste offline em emulador aprovado; regressão de inicialização corrigida no software. |
| S04 | Lab 1.0.2 / UI 0.4.1 | Seleção USB não aparecia | Restaurar enumeração e seleção nativas; configurar baud/terminador após selecionar dispositivo; guardar em preferências nativas; exibir diagnóstico de detecção. | Usuário confirmou "Funcionou", mas relatou necessidade de duas tentativas. Enumeração em emulador aprovada. |
| S05 | Lab 1.0.3 / UI 0.5.0 | Dupla tentativa USB e interface extensa | Aguardar Activity retomada e foco após permissão; verificar hasPermission; janela de inicialização de 2,2 s. Interface paginada e compacta, menu Lab, terminal e editor paginados. | Dupla tentativa persistiu segundo usuário. Layout implementado, sem confirmação explícita de todas as dimensões físicas. |
| S06 | Lab 1.0.4 / UI 0.5.0 | Dupla tentativa persistente | Não declarar conexão funcional apenas após espera fixa. Validar IN= de 16 bits antes de liberar operação; até quatro consultas IN? de leitura com 1,5 s por tentativa, sem reabrir porta. Confirmar permissão por UsbManager; registrar diagnóstico com tempos e etapas. | **Resolvido em bancada em 17/12/2026**, conforme usuário. Testes simulados de inicialização e compilação aprovados. Causa exata isolada permanece desconhecida. |

| S07 | Lab 1.0.4 / UI 0.5.1 | Indicadores I/O e sincronização automática inicial | Lentes redondas vermelhas nas saídas confirmadas e verdes nas entradas válidas; estado desconhecido apagado/tracejado e alteração pendente em âmbar. Consultar IN? seguido de OUT? em nova conexão, sem escrita automática. Migração única ativa OUT? por padrão; ajuste permite desativar. | Implementado; validação automatizada e bancada a confirmar. Se OUT? ficar completamente sem resposta, o transporte 1.0.4 pode desconectar por timeout; desativar consulta em Ajustes se necessário. |

| S08 | Lab 1.0.4 / UI 0.5.2 | Aparência próxima dos LEDs físicos da placa e posição dos bancos | SVGs autocontidos com resina colorida também em OFF, flange, eletrodos, reflexos e halo somente em ON confirmado. Entradas verdes em cima, saídas vermelhas clicáveis embaixo; paginação apenas em altura extremamente reduzida. Manter sincronização e transporte da versão anterior. | Implementado; testes automatizados e validação visual/física a confirmar. |

| S09 | Lab 1.0.4 / UI 0.5.3 | Operador rejeitou a vista circular superior e forneceu SVG frontal de LED THT | Adotar a geometria da referência: cúpula cilíndrica com domo, flange, terminais metálicos assimétricos, eletrodos e reflexos. Corrigir arco direito que podia ultrapassar o corpo e recortar todos os reflexos com clipPath; encurtar terminais para o painel; organizar 2×8 entradas acima de 3×8 saídas. Estados especiais junto à numeração. | Implementado; validação automatizada e visual em bancada pendentes. USB, sincronização e firmware preservados. |

| S10 | Lab 1.0.4 / UI 0.5.4 | Melhorar distinção visual entre LED apagado e aceso | Resina OFF significativamente mais escura, reflexos reduzidos, núcleo ON mais intenso, halo colorido com Gaussian blur leve restrito à emissão externa. Geometria frontal, estados da API e interação preservados. | Implementado; testes automatizados e avaliação visual em aparelho pendentes. |

| S11 | Lab 1.0.4 / UI 0.5.5 | Identificação física dos LEDs em ordem crescente de 01 a 40 | Entradas 01–16 com associação invertida: posição original 1 → LED 16, posição original 16 → LED 01. Saídas 17–40 com associação original preservada: saída 1 → LED 17, saída 24 → LED 40. Alteração de identificação SVG, acessibilidade e associação visual IN; API, vetores OUT, geometria e sincronização preservados. | Implementado; testes de mapeamento individual e validação em bancada pendentes. |

| S12 | Lab 1.0.4 / UI 0.5.6 | Corrigir associação física das 24 saídas | Inverter exclusivamente o mapeamento entre LEDs 17–40 e posições do vetor OUT: LED 17 corresponde ao último bit, LED 40 ao primeiro. Aplicar a mesma função de índice na confirmação, pendência e toque. Entradas e numeração crescentes preservadas. | Implementado; testes de mapeamento individual e validação em bancada pendentes. |

## Regras para preservar as soluções

- Não substituir a seleção USB nativa por dependência exclusiva da WebView.
- Não declarar USB conectada antes de confirmar resposta serial válida IN= com 16 bits na rotina de inicialização atualmente validada.
- Não repetir automaticamente escritas OUT durante sondagem; manter a mesma porta aberta e serializar transações.
- Manter baud e terminador configuráveis e persistidos na camada nativa; não inferir valores do firmware.
- Preservar o protocolo TEXTO confirmado e a distinção entre estado solicitado, confirmação lógica de escrita e estado físico.
- Em alterações de interface, preservar o mecanismo de recuperação nativo e os testes de carregamento offline. Não disparar compilação APK por mudança somente no HTML.
- Preservar o firmware original. Não alterar lógica crítica de hardware sem autorização específica.
- Registrar problemas novos ou regressões neste histórico com data, versão/commit, sintoma, hipótese, correção, testes e confirmação em bancada. Atualizar o estado somente quando houver evidência correspondente.
- Não tratar a ausência de novos relatos como aprovação de funcionalidade.

## Pendências de validação

- Medir frequência real de IN? em bancada (meta 10 Hz; mínimo desejado 4 Hz).
- Confirmar comportamento dos 24 bits OUT no modo manual e em programas automáticos sob carga.
- Confirmar comandos auxiliares OUT?, ACK, MODEL, RESET e telemetria INA conforme firmware real.
- Validar atualização, restauração e layout em dispositivos físicos de diferentes dimensões.
- Antes do APK definitivo, registrar testes de regressão e congelar a versão funcional confirmada.
