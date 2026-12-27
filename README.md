# Hélio Monitor

App Android pessoal de segurança (Kotlin + Jetpack Compose). Nasceu do Zeus 2.6.0: o Hélio, que era o guia do Zeus, agora é o dono do app, em forma de átomo de hélio (núcleo e dois elétrons).

Instalação direta do APK, sem Play Store. Android 10 ou superior. Instala ao lado do Zeus (pacote `com.coffeelabs.helio`): cada app tem os seus dados, a sua trava e o seu backup.

Regras de segurança do repositório: [SECURITY.md](SECURITY.md).

## O que veio do Zeus

Chats: Hélio (o inicial), Casa, Segurança, Storm, Firewall, Storage, Campo, Wallet, USBc, Fundos, Alertas, Earth e Manual.
Abas: Notificações, Gavetas, Conectores e Segundo plano.

## O que ficou no Zeus

- Família Atômica (chat Bots training, o treino, o Fanes) e os bots de estratégia da Wallet.
- Chat Jogos (Duelo de átomos).
- Chat Segurança dos sites.
- Chat BTC (wallet de BTC por API).
- Aba GitHub e os chats Pesquisas e GitHub.
- Chat API (APIs das empresas, AWS CloudWatch e console).

A conexão com o GitHub (token de leitura) continua existindo por dentro: é por ela que o app procura a própria atualização e avisa de mudanças nos repositórios.

## Build

`.github/workflows/build.yml` testa (`testDebugUnitTest`) e compila o APK de release (`Helio.apk`).

- A chave de assinatura é própria do Hélio, separada da do Zeus: os segredos `HELIO_KEYSTORE_B64` e `HELIO_KEYSTORE_PASSWORD`, nos segredos do repositório (apelido da chave: `helio`). Sem eles o APK sai com a chave de teste, o app se considera adulterado (a Wallet e as Gavetas não abrem) e nenhuma release é publicada.
- Com os segredos, a release `ultima` é publicada na `main` do repositório `vtferrari99-hub/Helio-Monitor`, e é dela que o app lê a atualização (`BuildConfig.UPDATE_REPO`). O repositório é público: a release também fica.

## Dados de exemplo

Nomes de empresa, de rede Wi-Fi, de pessoa e endereços de aparelho que aparecem nos testes são fictícios.

## Onde ficam os comandos

No próprio app, no chat Manual (`app/src/main/assets/helio/manual.md`). Toda versão nova atualiza a linha `versao:` e a seção Novidades; o teste `ManualTest` trava o build se esquecer.
