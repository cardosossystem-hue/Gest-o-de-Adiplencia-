# APIPAX Cobrador — serviço Android de localização corporativa

Este projeto é o núcleo técnico de rastreamento do smartphone fornecido pela empresa. Ele não define ainda o layout funcional do aplicativo do cobrador; essa interface permanece reservada às imagens de referência do projeto.

## O que está implementado no código

- Login Supabase com e-mail e senha do cobrador APIPAX.
- Acesso limitado a usuário com vínculo ativo e papel `collector`.
- Sessão e fila local protegidas com AES-GCM usando chave do Android Keystore.
- Serviço Android de localização em primeiro plano, iniciado a partir da tela visível.
- Notificação permanente e explícita enquanto o rastreamento está ativo, com ação para encerrar.
- Solicitações de localização de alta precisão em intervalo aproximado de 60 segundos e/ou 35 metros (o Android pode ajustar a frequência).
- Envio para `collector_locations` com `source=background`, organização, cobrador, instalação, modelo, bateria, precisão, horário e indicador de localização simulada.
- Registro inicial do aparelho na tabela `collector_devices`, vinculando instalação, modelo, empresa e cobrador.
- Cadastro administrativo do WhatsApp oficial de cobrança no painel GPS, associado ao aparelho cadastrado; o WhatsApp não é usado como fonte de localização.
- Comando técnico `LocationTrackingService.capturePaymentLocation(context)` para registrar uma coordenada independente com `source=payment` no instante da baixa. O gancho está pronto, mas só será chamado pelo fluxo de baixa quando a interface do cobrador for implementada.
- Fila local para tentar sincronizar novamente quando a rede voltar; IDs idempotentes evitam duplicação quando a API confirma uma repetição.
- Renovação de sessão pelo refresh token.

## Requisitos

- Android 8.0 (API 26) ou superior.
- Android Studio com JDK 17 e Android SDK 35.
- Internet e localização do aparelho ativadas.
- Permissão de localização precisa e notificações concedidas.
- O serviço deve ser iniciado com o aplicativo aberto. O sistema Android mostra uma notificação contínua enquanto coleta localização.

## Abrir e compilar

1. Abra a pasta `collector-android` no Android Studio.
2. Aguarde a sincronização do Gradle.
3. Conecte um smartphone Android corporativo.
4. Execute o app e entre com uma conta APIPAX cujo cargo seja Cobrador.
5. Leia e confirme o aviso, conceda as permissões e toque em **Iniciar rastreamento da jornada**.
6. Confirme a notificação persistente do Android.

## Limitações que precisam ser consideradas

- Este repositório contém o código-fonte, não um APK assinado. A compilação e os testes em aparelhos físicos ainda precisam ser executados.
- Android, fabricantes e economia de bateria podem reduzir a frequência, suspender o processo ou interromper atualizações. Não existe garantia de GPS ininterrupto em todos os modelos.
- Se o usuário forçar a parada do app, revogar permissões, desligar localização ou desligar o aparelho, não haverá novos registros até a recuperação.
- A coleta é visível e iniciada como uma atividade de jornada. Não existe modo oculto.
- O número oficial do WhatsApp não é uma fonte de geolocalização. O vínculo do número corporativo ao cadastro de aparelhos e a tela administrativa de gestão de dispositivos ainda precisam ser adicionados.
- A coordenada GPS é evidência operacional sujeita a erro ou simulação; não é prova absoluta de presença física.
- A captura GPS no momento da baixa de pagamento ainda precisa ser ligada ao fluxo de baixa do aplicativo do cobrador quando a interface de referência for implementada.
- O projeto usa a chave publishable do Supabase; nenhuma chave secreta/service_role é incluída.

## Dados gravados

Tabela `public.collector_locations`. A RLS atual permite que um cobrador autenticado insira somente registros vinculados ao próprio usuário e a uma associação ativa de cobrador na empresa. A leitura continua limitada à permissão GPS do escritório.
