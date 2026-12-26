# Segurança do repositório

Este repositório é privado, mas trate tudo nele como se pudesse vazar: uma conta comprometida, um colaborador a mais, um clone numa máquina alheia ou um repositório que vire público. O que está no git fica no histórico, mesmo depois de apagado.

## Não entra no repositório (nem no histórico)

- **Chaves e tokens reais** de qualquer serviço (Google, AWS, GitHub e outros), mesmo em teste, comentário ou documentação. Guarde no Keystore do celular ou no cofre do servidor.
- **Arquivos de assinatura e credenciais:** `*.jks`, `*.keystore`, `local.properties`, `google-services.json`, `.env`.
- **Dados pessoais reais:** e-mail, número de conta Google, CPF, telefone, endereço, nome de rede Wi-Fi, IP da sua casa, nome de usuário do servidor.
- **Como contornar uma proteção:** nomes de métodos de trava, condições de desbloqueio, listas de endereços liberados e o que cada proteção não cobre. A documentação diz o que o usuário vê, não por onde se entra.
- **Vulnerabilidades ainda abertas.** Elas ficam em documento privado, não no README nem no código.

## Nos testes e exemplos

- Use valores falsos e claramente fictícios: telefone `11 99999-0000`, e-mail `exemplo@exemplo.com`, número de conta `100000000000000000001`.
- Para testar a detecção de uma chave com formato real, monte a string em tempo de execução, como `"AKIA" + "..."`. Assim o scanner do GitHub não lê um valor com cara de chave.

## Antes de cada push

Confira se o git não acha nenhum destes padrões no que vai subir:

```
git grep -E "AIza[0-9A-Za-z_-]{30,}|AKIA[0-9A-Z]{16}|ghp_[A-Za-z0-9]{30,}|-----BEGIN [A-Z ]*PRIVATE KEY"
```

Se achar algo, pare e troque o valor antes de subir.

## Se algo vazar

1. **Revogue ou troque a credencial no provedor primeiro** (Google Cloud, AWS, GitHub). Apagar do código não basta, porque o valor continua no histórico.
2. Veja no provedor o uso recente dessa credencial: origem, IPs e datas. Uso que você não reconhece é sinal de vazamento real.
3. Só depois feche o alerta do GitHub, marcado como revogado ou falso positivo.
4. Reescrever o histórico (por exemplo, com `git filter-repo`) só com decisão explícita do dono. Isso quebra clones existentes e não combina com a regra de só avançar o `main`.

## Servidor da fábrica (`servidor/`)

- Os segredos do servidor chegam por credenciais do systemd (arquivos de 600 em `/etc/helio-fabrica`), e o serviço roda como usuário sem privilégios.
- **Pendente:** o token do GitHub ainda vai num cabeçalho de comando git, o que o deixa visível na lista de processos por alguns instantes. A correção é passá-lo por variável de ambiente. Mudar isso exige testar no servidor.

## Como avisar

Se achar algo exposto, avise o dono do repositório e não copie o valor para commit, issue ou chat.
