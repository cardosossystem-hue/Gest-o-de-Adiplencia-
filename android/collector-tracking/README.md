# APIPAX — serviço Android de localização corporativa

Este diretório contém o núcleo Android nativo do rastreamento em segundo plano. Ele não altera nem antecipa o layout do aplicativo do cobrador, que continua reservado para as imagens de referência.

## Incluído

- Serviço Android de localização do tipo foreground service.
- Solicitações de posição GPS/rede com intervalo mínimo configurado de 60 segundos e distância mínima por provedor.
- Notificação persistente e visível enquanto o rastreamento estiver ativo, com ação para parar.
- Envio HTTPS para `collector_locations` usando a sessão autenticada do próprio cobrador e a chave publishable pública.
- Renovação da sessão com refresh token rotativo, guardado em armazenamento criptografado pelo Android Keystore.
- Fila local limitada a 500 pontos para períodos sem internet; reenvia quando novas posições chegam.
- `source=background`, para distinguir esses pontos de uma coordenada registrada no momento de uma baixa (`source=payment`).

## Uso transparente e permissões

O rastreamento não é oculto. Antes de iniciar, o aplicativo hospedeiro deve explicar finalidade, período de coleta, quem terá acesso e como o funcionário pode consultar a política. O funcionário concede as permissões do Android. A notificação persistente informa que a localização está sendo compartilhada e permite parar o serviço.

No Android 10 ou superior, a coleta fora da tela requer a permissão de localização em segundo plano ("Permitir o tempo todo"). A Activity hospedeira deve solicitar permissões em etapas, explicar a finalidade e iniciar o serviço a partir de uma ação explícita com o aplicativo visível. O sistema operacional, fabricante, economia de bateria, GPS desligado, falta de sinal ou revogação de permissões podem interromper/reduzir as atualizações. Não existe garantia de rastreamento absoluto.

O número corporativo de WhatsApp é um dado de identificação/contato e não é usado como sensor de localização. O módulo não lê IMEI, número do chip, mensagens ou conteúdo do WhatsApp.

## Integração com a autenticação APIPAX

Depois do login Supabase do cobrador, o aplicativo hospedeiro deve obter a sessão atual e chamar:

```kotlin
CollectorTracking.start(
    context,
    CollectorTrackingConfig(
        supabaseUrl = "https://SEU-PROJETO.supabase.co",
        publishableKey = "sb_publishable_...",
        organizationId = organizationIdDaSessao,
        collectorUserId = usuarioAutenticado.id,
        accessToken = sessao.accessToken,
        refreshToken = sessao.refreshToken,
        expiresAtEpochSeconds = sessao.expiresAtEpochSeconds
    )
)
```

Chamar somente depois do aviso/aceite e das permissões. Para parar, use `CollectorTracking.stop(context)`.

O aplicativo hospedeiro também precisa declarar/solicitar `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` (em fluxo separado, conforme a versão Android) e `POST_NOTIFICATIONS` (Android 13+). A Activity hospedeira é responsável por esse fluxo.

## Pendências de integração e validação

- Este é um módulo Android nativo, não um APK pronto para instalar.
- Ainda não foi conectado ao login/telas do aplicativo do cobrador, pois o desenho dessa área permanece reservado às imagens de referência.
- O cadastro administrativo do aparelho corporativo e a associação do número oficial de WhatsApp ao cobrador ainda precisam ser adicionados ao painel.
- A localização capturada na baixa ainda precisa ser ligada ao fluxo de pagamento do aplicativo do cobrador, com `source=payment`.
- O build Gradle/Android Studio, teste em aparelho físico, fluxo real de permissões, renovação de sessão e envio offline ainda precisam ser executados.
