package com.coffeelabs.monitor.brain

/**
 * Segurança do Bitcoin (1.50.0): o que o Hélio sabe explicar, tema por tema, em português simples. Cada tema tem a
 * resposta curta e uma lista do que fazer. Escolhe o tema pelas palavras da pergunta. Lógica pura (sem Android).
 */
object BtcSeguranca {

    data class Topic(val id: String, val title: String, val words: List<String>, val answer: String, val todo: List<String>)

    val topics = listOf(
        Topic(
            "frase", "Frase de recuperação (seed)",
            listOf("frase", "seed", "semente", "12 palavras", "24 palavras", "palavras", "recuperacao", "mnemonic", "backup da carteira", "passphrase", "25 palavra"),
            "A frase de 12 ou 24 palavras É o seu bitcoin: quem tem a frase leva tudo, de qualquer lugar do mundo, sem senha. Nenhum suporte, corretora, app ou pessoa de verdade pede a frase. Se alguém pediu, é golpe.",
            listOf(
                "Escreva em papel (ou placa de metal), à mão, e guarde em 2 lugares seguros",
                "Nunca: foto, print, nuvem, e-mail, WhatsApp, bloco de notas, gerenciador do navegador",
                "Nunca digite a frase em site, formulário ou app que você não instalou para isso",
                "Passphrase (a \"25ª palavra\") protege se acharem o papel, mas sem ela nem você recupera",
                "Teste a recuperação com valor pequeno antes de pôr muito",
            ),
        ),
        Topic(
            "custodia", "Quem guarda a chave",
            listOf("custodia", "corretora", "exchange", "binance", "mercado bitcoin", "chave privada", "private key", "minhas chaves", "not your keys", "deixar na corretora", "autocustodia"),
            "Bitcoin na corretora é uma promessa da corretora: se ela quebrar, travar ou for invadida, o saldo some com ela. Na carteira própria a chave é sua, e a responsabilidade também.",
            listOf(
                "Corretora: só o que você vai negociar logo",
                "O resto: carteira própria, de preferência de hardware",
                "Na corretora: 2FA por app (não SMS), lista de endereços liberados para saque e código anti-phishing",
                "Desconfie de corretora sem CNPJ no Brasil ou que promete rendimento fixo",
            ),
        ),
        Topic(
            "hardware", "Carteira de hardware e multisig",
            listOf("hardware", "ledger", "trezor", "coldcard", "bitbox", "cold wallet", "carteira fria", "multisig", "multi assinatura", "multiassinatura"),
            "A carteira de hardware guarda a chave num aparelho que nunca vai para a internet: mesmo com o celular ou o PC infectado, a assinatura acontece dentro dela e você confere o endereço na tela dela. Multisig (ex.: 2 de 3) pede mais de uma chave para gastar: um aparelho perdido ou roubado não leva tudo.",
            listOf(
                "Compre só do fabricante (nunca usado, nunca de marketplace)",
                "Quem gera a frase é o aparelho, na sua frente; frase que veio escrita na caixa = golpe",
                "Confira o endereço na telinha do aparelho, não só no celular",
                "Atualize o firmware só pelo app oficial",
                "Valor alto ou herança: multisig com chaves em lugares diferentes",
            ),
        ),
        Topic(
            "endereco", "Endereço: conferir antes de enviar",
            listOf("endereco", "enderecos", "bc1", "address", "copiar endereco", "colar endereco", "clipboard", "area de transferencia", "envenenamento", "poisoning", "parecido", "trocado"),
            "Bitcoin enviado não volta. Endereço de Bitcoin tem um código de conferência que pega erro de digitação, mas não pega troca de propósito: vírus que troca o endereço copiado (clipper) e o golpe do endereço parecido (mesmo começo e fim, meio diferente) mandam para um endereço válido de outra pessoa.",
            listOf(
                "Confira o endereço INTEIRO, não só o começo e o fim",
                "Nunca copie endereço do histórico de transações (é lá que entra o endereço parecido)",
                "Valor alto: mande um teste pequeno e peça para a pessoa confirmar por outro canal",
                "Peça \"confere esse endereço\" e cole: o Hélio diz se é válido, a rede e o tipo",
                "Para comparar dois: \"compare <endereço 1> com <endereço 2>\"",
            ),
        ),
        Topic(
            "tipos", "Tipos de endereço",
            listOf("tipo de endereco", "legado", "legacy", "segwit", "taproot", "bc1q", "bc1p", "p2pkh", "p2sh", "comeca com 1", "comeca com 3"),
            "Começa com 1: legado (taxa maior). Com 3: script, muitas vezes multisig. bc1q: SegWit nativo (o mais comum hoje, taxa menor). bc1p: Taproot (mais novo, mais privacidade em contratos). Todos são Bitcoin de verdade. tb1, m, n ou 2: rede de teste, sem valor.",
            listOf(
                "Prefira bc1q ou bc1p para receber",
                "Endereço de rede de teste (tb1) num pagamento \"de verdade\" = algo errado",
                "Carteira antiga pode não enviar para bc1p: teste com pouco",
            ),
        ),
        Topic(
            "confirmacoes", "Confirmações e pagamento recebido",
            listOf("confirmacao", "confirmacoes", "confirmado", "nao confirmado", "pendente", "mempool", "bloco", "gasto duplo", "double spend", "rbf", "0 conf", "zero conf"),
            "Transação sem confirmação ainda pode ser trocada por outra (gasto duplo), principalmente se estiver marcada como substituível (RBF). Cada bloco novo (uns 10 minutos) é uma confirmação a mais e deixa mais difícil desfazer.",
            listOf(
                "Venda ou entrega: só depois de confirmado",
                "Valor pequeno: 1 confirmação; médio: 3; alto: 6",
                "Print de transação, e-mail de \"pagamento enviado\" ou link de rastreio não é pagamento: confira na sua carteira",
                "Pendente por horas: a taxa foi baixa; quem enviou pode acelerar (RBF) ou você (CPFP)",
            ),
        ),
        Topic(
            "taxas", "Taxas",
            listOf("taxa", "taxas", "fee", "sat/vb", "sats por byte", "travada", "presa", "acelerar", "cpfp", "taxa alta", "taxa baixa"),
            "A taxa é por tamanho da transação (sat/vB), não por valor. Taxa baixa demais deixa a transação presa; taxa absurda (maior que o valor enviado) costuma ser erro ou app malicioso.",
            listOf(
                "Antes de assinar, veja a taxa em reais e compare com o valor",
                "Muitas moedinhas pequenas (UTXOs) deixam a taxa cara: junte quando a rede está calma",
                "Presa: RBF (quem enviou) ou CPFP (quem recebe)",
                "App que esconde a taxa ou não deixa você escolher: troque de carteira",
            ),
        ),
        Topic(
            "golpes", "Golpes com Bitcoin",
            listOf("golpe", "golpes", "fraude", "scam", "dobrar", "dobra", "investimento garantido", "lucro garantido", "suporte", "recuperar bitcoin", "recuperacao de cripto", "romance", "airdrop", "sorteio", "falso", "fake", "piramide", "trader", "robo"),
            "Os mais comuns: \"mande X e receba o dobro\", rendimento garantido, \"suporte\" que pede a frase ou acesso remoto, \"recuperadora\" de cripto perdida (golpe em quem já foi golpeado), romance que vira investimento, airdrop que pede para conectar ou assinar, app e site falsos de carteira, QR trocado em pagamento.",
            listOf(
                "Ninguém dobra bitcoin; rendimento garantido é pirâmide",
                "Suporte de verdade nunca pede frase, senha ou acesso remoto",
                "Baixe carteira só pelo site oficial ou pela loja, conferindo o desenvolvedor",
                "Pressa e segredo (\"só hoje\", \"não conte\") = pare",
                "Mande o link ou a mensagem para o Hélio: \"isso é golpe?\"",
            ),
        ),
        Topic(
            "celular", "Celular e contas",
            listOf("sim swap", "chip clonado", "2fa", "dois fatores", "autenticador", "sms", "celular roubado", "e-mail invadido", "senha da corretora", "acesso remoto", "anydesk", "teamviewer"),
            "Quem toma o seu número (troca de chip) recebe os SMS de código e entra na corretora. Quem entra no seu e-mail troca a senha da corretora. Acesso remoto (AnyDesk, TeamViewer) dá o celular inteiro na mão de outra pessoa.",
            listOf(
                "2FA por app autenticador ou chave física, nunca SMS",
                "PIN na operadora para trocar o chip",
                "E-mail da corretora só para ela, com senha forte e 2FA",
                "Nunca instale acesso remoto a pedido de \"suporte\"",
                "Celular roubado: troque senhas da corretora e mova o saldo",
            ),
        ),
        Topic(
            "privacidade", "Privacidade e poeira",
            listOf("privacidade", "anonimo", "rastreio", "rastrear", "reutilizar endereco", "reuso", "poeira", "dust", "utxo", "kyc", "coinjoin"),
            "Bitcoin não é anônimo: tudo fica público para sempre. Reusar endereço junta o seu histórico. \"Poeira\" (valor minúsculo que aparece do nada) serve para rastrear: se você gastar junto com o resto, liga as suas moedas.",
            listOf(
                "Endereço novo a cada recebimento (as carteiras fazem sozinhas)",
                "Poeira: não gaste; congele a moeda se a carteira deixar",
                "Não poste endereço ou print de saldo",
                "Corretora com cadastro (KYC) sabe que os saques são seus",
            ),
        ),
        Topic(
            "lightning", "Lightning",
            listOf("lightning", "relampago", "fatura", "invoice", "lnbc", "lnurl", "canal", "satoshi"),
            "Lightning é para valores pequenos e rápidos. A fatura (lnbc…) já diz o valor e vence (em geral em 1 hora); pagou, não volta. Carteira Lightning de custódia (o app guarda) tem o mesmo risco da corretora.",
            listOf(
                "Confira o valor da fatura antes de pagar: peça \"confere essa fatura\" e cole",
                "Fatura vencida não paga; peça outra",
                "Valor grande: rede principal (on-chain), não Lightning",
                "Lightning própria: faça o backup dos canais, não só da frase",
            ),
        ),
        Topic(
            "heranca", "Herança e plano de emergência",
            listOf("heranca", "morrer", "morte", "familia", "emergencia", "se eu morrer", "testamento"),
            "Se só você sabe onde está a frase, o bitcoin morre com você. Se a família sabe demais, ela vira alvo. O meio-termo é um plano escrito, sem a frase junto.",
            listOf(
                "Carta guardada à parte: qual carteira, onde está o papel e quem procurar",
                "Nunca a frase e a carta no mesmo lugar",
                "Valor alto: multisig com uma chave com pessoa de confiança ou advogado",
            ),
        ),
    )

    /** O tema da pergunta (null = não é de segurança do Bitcoin). */
    fun pick(q: String): Topic? {
        val t = ChatBook.norm(q)
        val about = listOf("bitcoin", "btc", "satoshi", "sats", "lightning", "lnbc", "bc1", "cripto", "seed", "frase de recuperacao", "12 palavras", "24 palavras", "hardware wallet", "carteira fria", "cold wallet", "ledger", "trezor", "coldcard", "multisig")
        if (about.none { it in t }) return null
        val scored = topics.map { tp -> tp to tp.words.count { w -> w in t } }.filter { it.second > 0 }
        return scored.maxByOrNull { it.second }?.first
    }

    /** Pergunta geral ("segurança do bitcoin", "como proteger meu btc"): o resumo com os temas. */
    fun overview(q: String): Boolean {
        val t = ChatBook.norm(q)
        val btc = listOf("bitcoin", "btc", "cripto").any { it in t }
        val sec = listOf("seguranca", "seguro", "segura", "proteger", "protejo", "protege", "protecao", "cuidado", "dicas", "riscos", "risco", "ensina", "aprender").any { it in t }
        return btc && sec
    }

    val basics = listOf(
        "A frase de recuperação é o dinheiro: papel, nunca digital, nunca para ninguém",
        "Bitcoin na corretora é da corretora; o grosso em carteira própria (de hardware)",
        "Confira o endereço inteiro; nunca copie do histórico",
        "Venda só depois de confirmado (1, 3 ou 6 confirmações, conforme o valor)",
        "Ninguém dobra bitcoin; suporte nunca pede frase nem acesso remoto",
        "2FA por app, nunca SMS",
    )
}
