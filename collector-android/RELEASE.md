# Assinatura permanente e atualizações do APIPAX Cobrador

O APK de produção precisa ser assinado sempre com o mesmo arquivo de chave. **Não perca nem substitua essa chave**: sem ela, o Android não permite atualizar a instalação já existente.

## 1. Criar a chave uma única vez (Windows)

Instale o JDK 17 e execute no Prompt de Comando:

```bat
keytool -genkeypair -v -keystore apipax-release.jks -alias apipax -keyalg RSA -keysize 2048 -validity 10000
```

Guarde o arquivo `apipax-release.jks` e as senhas em local seguro, com cópia de segurança. Não envie esse arquivo pelo WhatsApp e não o coloque no repositório.

## 2. Cadastrar os segredos no GitHub

No repositório, abra **Settings → Secrets and variables → Actions → New repository secret** e crie:

- `APIPAX_KEYSTORE_BASE64`: conteúdo Base64 do arquivo JKS. No PowerShell, copie com:
  `[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\apipax-release.jks")) | Set-Clipboard`
- `APIPAX_KEYSTORE_PASSWORD`: senha do keystore.
- `APIPAX_KEY_ALIAS`: `apipax`.
- `APIPAX_KEY_PASSWORD`: senha da chave.

Nunca coloque as senhas em código, commit, issue ou conversa.

## 3. Publicar uma versão

Depois de cadastrar os quatro segredos, uma tag `collector-vX.Y.Z` aciona o fluxo de compilação e publicação. O APK publicado terá o nome `APIPAX-Cobrador.apk`.

O aplicativo consulta a última versão publicada no GitHub e oferece a atualização dentro da própria tela inicial. O Android ainda apresenta sua confirmação de instalação; não existe instalação silenciosa normal para APK distribuído fora do gerenciamento corporativo/Play.

## Importante

A assinatura de depuração usada nos APKs de teste anteriores não pode ser reaproveitada como assinatura permanente de produção. Instalações de teste assinadas com outra chave podem exigir desinstalação antes da primeira instalação da versão de produção. Depois que a versão de produção estiver instalada e assinada com a chave permanente, as versões seguintes devem usar exatamente a mesma chave.
