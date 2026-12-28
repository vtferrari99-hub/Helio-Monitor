# Política de Privacidade do Hélio Monitor

Última atualização: 28 de dezembro de 2026

O Hélio Monitor é um app Android de segurança pessoal da CoffeeLabs, instalado direto pelo APK. Esta política explica o que o app faz com os seus dados.

## Resumo

- Os seus dados ficam no seu celular.
- Não existe servidor do desenvolvedor: a CoffeeLabs não recebe, não guarda e não vê nenhum dado seu.
- O app não tem anúncios nem ferramentas de análise de uso.
- Nada é vendido nem compartilhado com terceiros.

## Conta Google

O login do Google é opcional e só acontece quando você toca em Entrar. O app pede ao Google apenas a sua identidade e o seu e-mail (permissões `openid` e `email`).

- Para que serve: definir de quem é o app naquele celular e garantir que o backup só conecte na conta do dono.
- O que fica guardado, só no celular: o e-mail e um resumo (hash) do número da conta.
- O que não fica guardado: senha e tokens do Google. O app pede um token ao próprio Android na hora de usar, e ele vale por pouco tempo.

## Google Drive

O backup no Drive é opcional e nasce desligado. O app pede duas permissões:

- `drive.appdata`: uma pasta escondida no seu Drive, que só o Hélio enxerga. É onde ficam as cópias de segurança (memórias dos chats, carteira da Wallet e Gavetas).
- `drive.file`: só os arquivos que o próprio Hélio criar, quando você pede para salvar um arquivo no seu Drive.

O Hélio não lê, não lista e não apaga nenhum outro arquivo do seu Drive.

As cópias de segurança sobem cifradas com a senha do backup, que só você conhece. Sem essa senha, nem o Google nem a CoffeeLabs conseguem abrir o conteúdo. As cópias vão para o seu próprio Drive e de lá não saem.

## Uso limitado dos dados do Google

O uso que o Hélio Monitor faz das informações recebidas das APIs do Google segue a [Política de Dados do Usuário dos Serviços de API do Google](https://developers.google.com/terms/api-services-user-data-policy), incluindo os requisitos de Uso Limitado. Esses dados servem só para o login e o backup descritos acima. Eles não são transferidos a terceiros, não são usados para publicidade e não são lidos por pessoas.

## Outros serviços

Algumas funções consultam serviços públicos direto do seu celular, sem passar por nenhum servidor da CoffeeLabs. Exemplos: clima, cotações, Wikipédia, a busca de atualização do app no GitHub e as redes públicas das carteiras da Wallet.

- Cada serviço é um conector, que você liga e desliga na aba Conectores do app.
- A aba mostra, para cada conector, o que sai do celular.
- Como em qualquer acesso à internet, o serviço consultado vê o endereço de internet do seu celular.

## Permissões do Android

O app pede permissões do aparelho (por exemplo câmera, microfone, localização, Bluetooth e notificações) conforme a função que você usa. O que essas funções leem é tratado no próprio celular e não é enviado à CoffeeLabs.

## Como apagar os seus dados

- No celular: desinstalar o app apaga os dados guardados nele.
- No Drive: em Configurações do Google Drive > Gerenciar apps, escolha o Hélio Monitor e apague os dados ocultos do app.
- Acesso à conta: em [myaccount.google.com/connections](https://myaccount.google.com/connections), remova o acesso do Hélio Monitor.

## Crianças

O Hélio Monitor não é destinado a menores de 13 anos.

## Mudanças nesta política

Se esta política mudar, a nova versão é publicada nesta mesma página, com a data atualizada.

## Contato

Dúvidas sobre privacidade: abra um chamado em [github.com/vtferrari99-hub/Helio-Monitor/issues](https://github.com/vtferrari99-hub/Helio-Monitor/issues).

