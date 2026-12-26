package com.coffeelabs.monitor.brain

/**
 * As frases de fábrica do "comando ou conversa?" ([SpeechAct]) e as frases de prova.
 *
 * - Pedidos: os exemplos do cérebro ([SenseExamples]), o que está no manual do Hélio (todo comando novo do manual vira
 *   exemplo sozinho, sem ninguém lembrar de pôr aqui) e os jeitos de mandar abaixo.
 * - Perguntas do mundo e conversa: escritas aqui. A conversa tem frases difíceis de propósito, com palavra do celular
 *   mas sem pedido nenhum ("esqueci o celular no carro ontem").
 * - Frases de prova ([probes]): ficam FORA do treino (o teste confere) e servem para medir e para segurar o modelo
 *   que aprende com as suas frases.
 * Nenhuma frase aqui é sua.
 */
object SpeechActData {

    // ---------- pedidos ----------

    /** Jeitos de mandar que os exemplos do cérebro e o manual não cobrem (apps pelo nome, pedido educado, pedido curto). */
    val commands: List<String> = listOf(
        "bloqueia a internet do instagram", "bloquear o tiktok", "corta a internet do facebook", "barra o youtube em segundo plano",
        "libera o whatsapp", "liberar a internet do nubank", "solta o chrome", "trava todos menos o helio", "encerrar bloqueio geral",
        "liga o firewall", "desliga o firewall", "o que o firewall bloqueou hoje", "quais apps estão bloqueados",
        "abre o whatsapp", "abrir o spotify", "abre o nubank pra mim", "abre a câmera", "abrir configurações",
        "mostra a bateria", "me mostra o uso de dados", "quero ver a bateria", "quero ver meus alertas", "mostra o gráfico da bateria",
        "pode verificar o wi-fi pra mim", "você consegue ver quem está na minha rede?", "dá pra ver a temperatura?", "tem como liberar espaço?",
        "preciso que você bloqueie o instagram", "queria ver o tempo de tela", "gostaria de ver o resumo do celular",
        "faz uma varredura", "roda a varredura agora", "escaneia os apps", "verifica se tem vírus", "checa as permissões do telegram",
        "valide o app do banco", "valida o instagram", "o whatsapp é seguro?", "o tiktok espiona?", "raio-x do facebook",
        "quem usou a câmera", "quem ligou o microfone", "qual app está usando a câmera agora", "tem app gastando internet escondido?",
        "trava agora", "pânico", "tranca as memórias", "destranca as memórias", "travar o helio com digital",
        "abre a wallet", "qual meu saldo", "mostra o extrato da carteira", "quanto tenho de usdc", "cotação do bitcoin",
        "abrir o chat firewall", "abre o chat casa", "meus chats", "novo chat", "apagar esse chat", "abre o manual",
        "toca a próxima música", "pausa a música", "aumenta o volume", "abaixa o volume", "liga a lanterna", "desliga o bluetooth",
        "salva no drive", "faz o backup agora", "restaurar backup", "exportar dados de treino", "apagar dados de treino",
        "atualiza o helio", "tem atualização?", "qual a versão do hélio", "o que mudou nessa versão",
        "cadê meus alertas", "qual o alerta?", "por que você está vermelho?", "o que aconteceu agora?", "tudo certo com o celular?",
        "tô sem internet, vê o que é", "o wi-fi caiu, confere aí", "meu celular tá muito lento", "o celular tá esquentando demais",
        "a bateria tá acabando rápido", "acho que tem alguém na minha rede", "apareceu um aparelho estranho no wi-fi",
        "esse link é seguro?", "isso é golpe?", "confere esse arquivo", "analisa esse apk", "verifica esse site",
        "quem está no meu wi-fi", "vigia minha rede", "checar roteador", "portas abertas do roteador", "qual meu ip",
        "radar bluetooth", "tem rastreador perto de mim?", "caçar rastreador", "varredura de quarto", "abre o campo",
        "o que você sabe fazer", "quais são seus comandos", "ajuda", "me ajuda com o firewall", "como eu bloqueio um app?",
        "como faço para liberar a internet de um app?", "onde fica o firewall?", "onde vejo minhas senhas?", "como ligo a guarda?",
        "liga a guarda", "modo discreto", "desligar modo discreto", "vou dormir", "cheguei em casa", "saí de casa",
        "lembra que meu wi-fi de casa é o deco", "aprenda que o portão é a câmera 2", "esquece isso", "me chama de ana",
        "status de segurança", "resumo", "como está o celular", "como tá a bateria", "bateria", "ram", "memória", "wi-fi", "alertas",
        "notificações", "senhas", "abrir gavetas", "nova senha", "senha do wi-fi", "mostrar câmera da garagem", "próxima câmera",
        "pesquisa sobre criptografia pós-quântica", "pesquisar no google como trocar a senha do roteador", "o que você sabe sobre bitcoin?",
        "minhas pesquisas", "estude redes mesh", "régua do cérebro", "como está o núcleo?", "o celular foi mexido?",
        "desbloqueia o tiktok", "desbloquear o chrome", "bloqueie o facebook", "reinicia a varredura", "confirma o backup", "mostre as portas do whatsapp",
        "quem entrou na rede hoje?", "quem mexeu no celular?", "por que o helio ficou vermelho?", "por que você ficou em alerta?", "o que te deixou amarelo?",
        "a carga tá caindo rápido demais", "o celular descarrega rápido demais", "tá gastando muita bateria", "a memória tá quase cheia",
        "sim", "não", "pode", "isso", "faz isso", "a primeira", "a segunda", "de novo", "repete", "voltar", "cancela",
    )

    /** Apps que entram no lugar do "X" dos comandos do manual. */
    private val apps = listOf("instagram", "whatsapp", "nubank", "chrome", "spotify", "telegram", "tiktok", "itaú")

    /**
     * Os comandos do manual ("o que você diz") viram exemplos de pedido. Cada linha pode ter vários jeitos, separados por
     * vírgula ou barra; "X" é o nome de um app. Ficam de fora os que não são fala (toques, avisos sozinhos, links, exemplos com "…").
     */
    fun fromManual(says: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        var n = 0
        for (say in says) {
            if (say.isBlank() || say.trim().startsWith("(") || say.firstOrNull()?.isDigit() == true) continue
            for (piece in say.split(" / ", ", ")) {
                var p = piece.trim().trim('"', '“', '”')
                if (p.length < 3 || p.length > 80 || p.contains('(') || p.contains('…') || p.contains("http") || p.contains("://")) continue
                if (Regex("\\bX\\b").containsMatchIn(p)) p = p.replace(Regex("\\bX\\b"), apps[n++ % apps.size])
                out += p
            }
        }
        return out.toList()
    }

    // ---------- perguntas do mundo ----------

    val questions: List<String> = listOf(
        "quem descobriu o brasil?", "qual a capital da austrália?", "o que é inflação?", "quem escreveu dom casmurro?",
        "quando foi a proclamação da república?", "quantos habitantes tem são paulo?", "por que o céu é azul?",
        "como funciona um motor elétrico?", "qual a distância da terra até a lua?", "o que significa resiliência?",
        "quem ganhou a copa de 2002?", "quem é o presidente da frança?", "o que é um buraco negro?", "como se faz arroz soltinho?",
        "qual o maior rio do mundo?", "quem pintou a mona lisa?", "o que é fotossíntese?", "quantos planetas tem o sistema solar?",
        "quem inventou o avião?", "qual a altura do monte everest?", "o que foi a guerra fria?", "como surgiu a internet?",
        "qual a diferença entre vírus e bactéria?", "o que é o pib?", "quem foi santos dumont?", "quando acabou a segunda guerra?",
        "qual a fórmula da água?", "quantos ossos tem o corpo humano?", "o que é blockchain?", "como funciona o pix?",
        "qual a população do brasil?", "quem é o autor de o pequeno príncipe?", "o que é uma supernova?", "por que o mar é salgado?",
        "como as abelhas fazem mel?", "qual o animal mais rápido do mundo?", "o que quer dizer a sigla onu?", "quem compôs a nona sinfonia?",
        "quantos quilômetros tem uma maratona?", "qual a língua mais falada do mundo?", "o que é efeito estufa?", "como funciona uma vacina?",
        "quem foi tiradentes?", "qual a moeda do japão?", "o que é inteligência artificial?", "quanto tempo a luz do sol leva para chegar aqui?",
        "qual o país mais populoso do mundo?", "o que é um átomo?", "como é feito o vidro?", "quem descobriu a penicilina?",
        "o que foi a revolução francesa?", "qual a temperatura de ebulição da água?", "quem dirigiu o filme cidade de deus?",
        "como funciona um painel solar?", "o que é democracia?", "qual o significado de empatia?", "quantos estados tem o brasil?",
        "quem foi cleópatra?", "o que são juros compostos?", "como nasce um furacão?", "qual é a velocidade do som?",
        "o que é o efeito placebo?", "por que temos estações do ano?", "quem criou o linux?", "como funciona a bolsa de valores?",
        "o que é computação quântica?", "qual a receita de pão de queijo?", "como tirar mancha de café da roupa?",
        "quanto tempo leva pra cozinhar feijão?", "qual o melhor jeito de aprender inglês?", "como declarar imposto de renda?",
        "o que é selic?", "quem foi einstein?", "qual a origem do carnaval?", "o que é uma startup?", "como funciona o gps?",
        "qual a diferença entre clima e tempo?", "o que é um eclipse lunar?", "quem escreveu a constituição de 88?",
        "como se calcula a área de um círculo?", "o que é dna?", "quanto pesa um elefante?", "qual o menor país do mundo?",
        "onde fica o deserto do atacama?", "quando o homem pisou na lua?", "por que os gatos ronronam?",
        "quem inventou o celular?", "como funciona o bluetooth?", "quem criou o android?", "o que é 5g?", "como surgiu o wi-fi?",
        "quem inventou a bateria?", "como funciona uma câmera fotográfica?", "quem fundou a apple?", "o que é um processador quântico?",
        "como funciona a memória humana?", "quem inventou a internet?", "o que é uma rede neural?", "como funciona um radar de trânsito?",
        "qual foi o primeiro vírus de computador?", "quem criou o bitcoin?", "o que é um firewall de carro?", "como funciona a fibra óptica?",
        "quem inventou o microfone?", "qual a história do telefone?", "como os satélites ficam em órbita?", "o que é energia nuclear?",
        "quem foi alan turing?", "como funciona o cérebro?", "o que é a teoria da relatividade?", "por que o sol brilha?",
        "qual a origem da palavra saudade?", "quem inventou a lâmpada?", "como funciona um avião?", "o que é o big bang?",
        "quantas línguas existem no mundo?", "qual o maior animal do planeta?", "o que é filosofia?", "quem foi sócrates?",
        "como se formam os vulcões?", "o que causa um terremoto?", "por que as folhas caem no outono?", "qual a capital da argentina?",
        "quem descobriu a américa?", "o que é mitologia grega?", "o que é o gás hélio?", "quantos anos vive uma tartaruga?",
        "como funciona o coração?", "o que é colesterol?", "qual a função do fígado?", "por que bocejamos?", "o que é ansiedade?",
        "como funciona um carro elétrico?", "o que é energia solar?", "quem ganhou o último mundial de futebol?", "qual a regra do impedimento?",
        "como se joga xadrez?", "qual a origem do futebol?", "o que é um soneto?", "quem foi machado de assis?", "o que é o modernismo?",
        "como se escreve exceção?", "qual o plural de cidadão?", "o que é um substantivo?", "quanto mede um campo de futebol?",
        "qual a diferença entre país e nação?", "o que é a onu?", "como funciona uma eleição?", "o que faz um deputado?",
        "qual a melhor época pra visitar o nordeste?", "onde fica machu picchu?", "qual a moeda da inglaterra?", "que horas são em tóquio?",
        // busca sem verbo e sem "?": também é pergunta do mundo, não conversa
        "receita de bolo de fubá", "receita de lasanha", "significado de saudade", "significado do nome helena", "história do império romano",
        "história da segunda guerra", "resultado do jogo do flamengo", "resultado da mega-sena", "letra da música evidências", "tabela do brasileirão",
        "sinônimo de bonito", "antônimo de feliz", "tradução de thank you", "capital da noruega", "população da índia", "presidente dos estados unidos",
        "biografia de ayrton senna", "filmes do tarantino", "livros de clarice lispector", "regras do vôlei", "sintomas de dengue", "benefícios do chá verde",
        "preço do iphone novo", "horário do jogo do brasil", "distância de são paulo ao rio", "fuso horário de londres", "moeda da suíça",
        "idade do universo", "altura do cristo redentor", "inventor da lâmpada", "autor de vidas secas", "elenco de cidade de deus",
        "como fazer brigadeiro", "como plantar tomate", "como trocar um pneu", "como aprender a nadar", "como tirar passaporte",
        "dicas para dormir melhor", "exercícios para dor nas costas", "ideias de presente de aniversário", "melhores praias do brasil",
        "curiosidades sobre o japão", "notícias de hoje", "previsão do dólar para amanhã", "quem é elon musk", "o que é uma nebulosa",
    )

    // ---------- conversa ----------

    val chats: List<String> = listOf(
        // o dia, o tempo, a vida
        "hoje tá muito quente aqui em sp", "a pizza chegou fria", "limpei a casa hoje", "tô cansado hoje", "meu time perdeu ontem",
        "que dia longo", "acabei de chegar do trabalho", "minha filha tirou dez na prova", "passei o dia inteiro em reunião",
        "o trânsito tava horrível hoje", "vou viajar semana que vem", "tô pensando em trocar de carro", "adorei o filme de ontem",
        "tô com fome", "que saudade da praia", "o café daqui é o melhor da cidade", "hoje foi puxado", "choveu o dia todo aqui",
        "meu cachorro destruiu o sofá", "dormi mal essa noite", "finalmente sexta-feira", "amanhã é feriado, graças a deus",
        "fui na academia hoje cedo", "almocei com meu pai hoje", "o jogo de ontem foi emocionante", "tô lendo um livro muito bom",
        "minha mãe faz o melhor bolo do mundo", "comecei a aprender violão", "a reunião demorou três horas", "perdi o ônibus de novo",
        "tô de dieta, mas tá difícil", "o vizinho fez barulho a noite inteira", "comprei um tênis novo", "fiz um churrasco no domingo",
        "meu filho começou na escola nova", "tô precisando de férias", "esse frio tá demais", "acordei atrasado hoje",
        "a semana passou voando", "tava pensando na vida", "tive um dia ótimo", "hoje nada deu certo", "o almoço tava uma delícia",
        "meu carro quebrou na estrada", "consegui a promoção no trabalho", "tô morrendo de sono", "fui ao médico hoje de manhã",
        "o show de ontem foi incrível", "minha esposa adorou o presente", "a gente foi pra praia no fim de semana",
        "tô aprendendo a cozinhar", "o dólar tá caro pra viajar", "essa música não sai da minha cabeça", "tô sem ideia do que fazer hoje",
        // mais do dia a dia
        "o almoço de domingo foi na casa da minha vó", "meu filho perdeu o primeiro dente", "a obra do prédio ao lado não acaba nunca",
        "fui ao mercado e esqueci a carteira", "o pão da padaria da esquina é imbatível", "tô tentando beber mais água",
        "peguei uma chuva no caminho de volta", "minha planta finalmente deu flor", "a fila do banco tava enorme",
        "encontrei um amigo que não via há anos", "o bebê não deixou ninguém dormir", "resolvi pintar a sala de azul",
        "tô juntando dinheiro pra reformar a cozinha", "meu aniversário é mês que vem", "o professor elogiou minha apresentação",
        "queimei o arroz de novo", "o ar-condicionado do escritório vive gelado", "meu joelho tá doendo desde ontem",
        "ganhamos o campeonato do bairro", "o gato derrubou o vaso da mesa", "voltei a correr depois de meses parado",
        "o chefe cancelou a reunião em cima da hora", "minha vó conta as melhores histórias", "fiz minha primeira trilha no sábado",
        "o dentista disse que tá tudo certo", "tô assistindo aquela série nova de detetive", "o bolo de cenoura ficou perfeito",
        "minha mala não chegou no aeroporto", "o elevador do prédio quebrou outra vez", "a festa da firma foi animada",
        "tô estudando pra um concurso", "meu primo vai casar em outubro", "esse mês passou rápido demais", "o mar tava gelado mas valeu",
        "consegui terminar o relatório antes do prazo", "o cheiro de café de manhã é a melhor coisa", "amanhã tenho prova de direção",
        "fomos jantar fora pra comemorar", "esse calor me deixa sem ânimo", "a vida anda corrida", "nem vi o dia passar",
        "tô feliz que o fim de semana chegou", "tive uma ideia boa no banho", "meu pai se aposentou esse ano", "a cidade tá linda no natal",
        "o cachorro aprendeu a dar a pata", "não consigo parar de pensar naquela viagem", "hoje eu só quero sofá e filme",
        "o feijão da minha mãe não tem igual", "ri muito com meus amigos ontem", "perdi a hora conversando", "que sorte a minha hoje",
        "tô achando esse ano difícil", "o trânsito hoje colaborou", "segunda-feira ninguém merece", "enfim em casa",
        "às vezes eu só queria sumir uns dias", "a gente precisa de pouco pra ser feliz", "o tempo passa rápido demais",
        "nunca fui bom em matemática", "sempre quis conhecer o japão", "meu sonho é ter uma casa no campo",
        // mais conversa com o Hélio
        "você é meu parceiro", "tamo junto nessa", "valeu pela companhia", "você me entende", "gosto do seu jeito",
        "você é melhor que muita gente", "tava com saudade de falar com você", "você é chato às vezes", "hoje você tá inspirado",
        "o que você faz quando eu não tô aqui?", "você fica cansado?", "você gosta de trabalhar comigo?", "você já ficou com raiva?",
        "se você pudesse viajar, pra onde ia?", "você acredita em sorte?", "qual foi a coisa mais estranha que já te pediram?",
        "você prefere praia ou montanha?", "você gosta de pizza?", "o que te deixa feliz?", "você tem um sonho?",
        "me fala uma coisa boa", "quero só conversar um pouco", "posso desabafar com você?", "só queria falar com alguém",
        // mais reações
        "boa", "show", "top", "massa", "que loucura", "que absurdo", "que maravilha", "nossa senhora", "meu deus", "ai ai",
        "é mesmo", "pior que é", "nem sabia", "jura?", "mentira", "tá brincando", "que isso", "ah não", "ah sim", "hmm",
        "interessante", "curioso isso", "bacana", "que fofo", "coitado", "que vergonha", "arrasou", "mandou bem", "demais",
        "rindo até agora", "morri de rir", "sem palavras", "fazer o quê, né", "é a vida", "bola pra frente", "deus me livre",
        // falar com o Hélio como gente
        "você é engraçado", "gostei de você", "bom trabalho", "você é demais", "tô gostando de conversar com você",
        "tudo bem com você?", "você gosta de música?", "o que você acha de futebol?", "você dorme?", "você tem amigos?",
        "qual sua cor favorita?", "você fica entediado?", "você sonha?", "e aí, como foi seu dia?", "você tem medo de alguma coisa?",
        "você gosta de mim?", "você torce pra que time?", "o que você faria se fosse gente?", "você acha que eu trabalho demais?",
        "me conta uma coisa sobre você", "qual seu filme preferido?", "você já se sentiu sozinho?", "você prefere dia ou noite?",
        // reações curtas
        "kkkk boa", "nossa, que legal", "pois é, né", "sei lá", "tanto faz", "que coisa", "sério mesmo?", "não acredito",
        "caramba", "que bom", "que pena", "ah, entendi", "faz sentido", "verdade", "pode crer", "tá certo então", "hahaha",
        "eita", "poxa vida", "ufa", "legal demais", "aí sim", "nem me fale", "imagina",
        // opinião e desabafo
        "acho que vou mudar de emprego", "tô meio desanimado esses dias", "sinto falta dos meus amigos", "ando muito ansioso",
        "acho que exagerei no jantar", "tô feliz com o resultado", "fiquei chateado com meu chefe", "não aguento mais reunião",
        "tô orgulhoso do meu filho", "me sinto bem hoje", "acho esse seriado muito bom", "odeio acordar cedo", "adoro dia de chuva",
        "tô preocupado com a prova de amanhã", "queria morar na praia", "penso em abrir um negócio", "tô com preguiça de tudo hoje",
        // palavras do Hélio com outro sentido
        "o treino de perna hoje acabou comigo", "voltei pro treino depois das férias", "meu carro é manual e eu adoro", "li o manual da geladeira inteiro",
        "os jogos de ontem foram todos empate", "minha filha ama jogos de tabuleiro", "deixei as portas do carro abertas sem querer", "a porta da cozinha tá rangendo",
        "a trava da janela emperrou", "caiu um raio perto de casa na tempestade", "o mundo digital cansa às vezes", "o campo de futebol do bairro foi reformado",
        "passei o domingo no campo com a família", "meu cérebro não funciona antes do café", "fritei o cérebro estudando", "a guarda municipal passou aqui na rua",
        "minha carteira ficou em casa e paguei no pix", "perdi a carteira de motorista", "o saldo da viagem foi positivo", "a conexão entre a gente é rara",
        "o chat do trabalho não para de apitar", "o radar me pegou a setenta por hora", "meu alarme mental disparou na reunião", "esse link entre os dois fatos é curioso",
        "a chave reserva ficou com minha irmã", "o cofre do hotel não abria de jeito nenhum", "troquei a senha do portão e esqueci de avisar todo mundo",
        "minha rotina de manhã é sagrada", "essa rotina de escritório me cansa", "o backup do time entrou e fez dois gols", "o status dela mudou pra casada",
        "o resumo do livro era melhor que o livro", "o sistema de transporte daqui é ruim", "a rede elétrica do bairro vive caindo", "a temperatura da piscina tava perfeita",
        "o volume de trabalho esse mês tá absurdo", "a memória do meu avô é impressionante", "tô com a bateria arriada depois dessa semana", "recarreguei as energias no feriado",
        "bloqueei minha agenda pra almoçar em paz", "liberei espaço no armário doando roupa", "apaguei as velas do bolo", "travei as costas carregando caixa",
        "abri o jogo com meu chefe", "fechei o mês no azul", "atualizei a galera sobre a viagem", "conectei com gente incrível no evento",
        // difíceis: palavra do celular, mas sem pedido
        "esqueci o celular no carro ontem", "comprei um celular novo pro meu pai", "minha bateria social acabou",
        "meu filho não larga o celular", "a internet da empresa caiu e ninguém trabalhou hoje", "o wi-fi do hotel era péssimo",
        "minha memória tá cada vez pior, esqueço tudo", "tô sem energia pra nada", "a rede de mercados abriu loja aqui perto",
        "tirei umas fotos lindas com a câmera nova", "o app do banco me irritou hoje, mas resolvi no caixa", "passei a tarde no telefone com minha mãe",
        "troquei a tela da sala por uma tv maior", "meu chefe me mandou mensagem às onze da noite", "caí num golpe uma vez, faz tempo",
        "o técnico veio e arrumou a internet ontem", "ganhei um fone bluetooth de aniversário", "meu pai ainda usa aquele celular de botão",
        "perdi meu carregador na viagem", "o filme era sobre um hacker", "a senha do cadeado da bike eu esqueci",
        "minha irmã vive no instagram", "ontem fiquei até tarde no youtube", "o aplicativo de comida demorou uma hora",
        "tava sem sinal na estrada, foi um sufoco", "a música do vizinho tava no último volume", "meu notebook velho já era",
        "o jogo travou bem na hora do gol", "ficamos sem luz e sem internet o dia inteiro", "o alarme do carro disparou de madrugada",
        "tô com a memória cheia de coisa pra resolver", "minha energia hoje tá lá embaixo", "segurança no trabalho é assunto sério lá na firma",
        "o pessoal do suporte foi bem atencioso", "meu sobrinho ganhou um tablet no natal", "a câmera do casamento ficou com o fotógrafo",
        "o trânsito bloqueou a avenida inteira", "liberei a tarde pra ficar com as crianças", "apaguei na frente da tv ontem",
        "abri a janela e o calor entrou", "liguei pra minha vó hoje", "desliguei de tudo no fim de semana",
        "meu celular antigo durava a semana inteira", "o vendedor queria me empurrar um celular caro", "minha vó aprendeu a usar o whatsapp",
        "meu filho pediu um celular de presente", "o notebook do trabalho é lento que dói", "o wi-fi do avião custava uma fortuna",
        "a internet lá da roça ainda é via rádio", "antigamente não tinha internet e a gente se virava", "a bateria da moto morreu no meio do caminho",
        "troquei a bateria do relógio de parede", "minha memória de infância preferida é da fazenda", "a câmera do banco me filmou bocejando",
        "o microfone do karaokê falhou na minha vez", "o roteador do meu vizinho tem nome engraçado", "a rede do gol furou com o chute",
        "pesquei com rede no rio semana passada", "deitei na rede e dormi a tarde toda", "o alerta de chuva estragou o churrasco",
        "o aplicativo do cinema travou e perdi a sessão", "mandei mensagem pra ela e ela nem respondeu", "meu amigo vive postando no instagram",
        "o grupo da família no whatsapp não para", "vi um vídeo no youtube de um cara fazendo pão", "o tiktok tá cheio de dancinha",
        "paguei o boleto pelo aplicativo do banco e deu tudo certo", "o banco me ligou oferecendo cartão", "recebi uma ligação da escola do meu filho",
        "a senha do wi-fi da pousada era o nome do cachorro", "a tela do cinema era gigante", "a temperatura lá fora tá agradável",
        "a segurança do prédio é bem simpática", "o segurança do shopping me ajudou a achar o carro", "o porteiro guardou meu pacote",
        "minha conexão com ela é muito forte", "perdi a conexão do voo em lisboa", "o sistema de saúde me atendeu bem",
        "o arquivo morto da firma fica no porão", "tenho um arquivo de fotos antigas da família", "o volume do rádio do carro quebrou",
        "meu espaço preferido da casa é a varanda", "preciso de espaço pra pensar", "os dados do jogo deram seis e seis",
        "o processador de alimentos novo é ótimo", "comprei um carregador portátil pra viagem", "meu fone quebrou no meio da corrida",
        "a luz da lanterna acabou no acampamento", "o radar da estrada me multou", "tomei um golpe de sorte hoje",
        "o vírus da gripe me derrubou a semana toda", "o suspeito do filme era o mordomo", "o bloqueio na estrada atrasou a viagem",
        "liberaram a praia depois da ressaca", "o gerente liberou a gente mais cedo", "travei na hora da apresentação",
        "apagaram as luzes pra cantar parabéns", "instalei uma prateleira nova no quarto", "abri uma conta na padaria",
        "verifiquei a previsão e levei guarda-chuva", "atualizei meu currículo ontem", "mostrei as fotos da viagem pra minha mãe",
        "limparam a rua depois da feira", "a notificação da multa chegou pelo correio", "enchemos os balões com gás hélio",
    )

    // ---------- frases de prova (fora do treino) ----------

    val probeCommands: List<String> = listOf(
        "bloqueia o twitter pra mim", "libera a internet do itaú", "abre o telegram", "mostra o uso de ram", "quero ver quem está no wi-fi",
        "verifica se o celular tem vírus", "faz o backup das memórias", "trava o celular agora", "liga o modo discreto",
        "você pode checar o roteador?", "tem como ver o tempo de tela de hoje?", "me mostra os alertas de hoje", "o spotify é seguro?",
        "desbloqueia o youtube", "qual app gasta mais bateria?", "confere esse link pra mim", "abre o chat da wallet",
        "quanto tenho de solana?", "pausa a música aí", "minha internet tá lenta, vê pra mim", "o celular esquentou do nada",
        "quais apps estão sem internet?", "tira o instagram do bloqueio", "manda o relatório das apis", "procura atualização do hélio",
        "preciso ver as permissões do facebook", "dá uma olhada na rede de casa", "roda o raio-z das apis", "quem acessou a câmera de madrugada?",
        "ativa a guarda de instalação",
    )

    val probeQuestions: List<String> = listOf(
        "quem foi o primeiro presidente do brasil?", "qual a capital do canadá?", "o que é um quasar?", "como funciona um submarino?",
        "quantos continentes existem?", "quem escreveu grande sertão veredas?", "por que a lua muda de fase?", "o que significa a palavra efêmero?",
        "quando começou a primeira guerra mundial?", "qual o maior deserto do mundo?", "como é produzido o chocolate?", "o que é uma criptomoeda?",
        "quem inventou o telefone?", "qual a diferença entre asteroide e cometa?", "quantos litros de sangue tem o corpo humano?",
        "o que foi o iluminismo?", "como funciona um micro-ondas?", "qual o rio mais extenso do brasil?", "quem foi marie curie?",
        "por que o gelo boia na água?", "o que é renda fixa?", "como se forma um arco-íris?", "qual o ponto mais fundo do oceano?",
        "quem compôs garota de ipanema?", "o que é o teorema de pitágoras?",
        "receita de pudim de leite", "significado de resiliente", "história da torre eiffel", "letra de asa branca", "capital da nova zelândia",
        "como fazer pão caseiro", "regras do basquete", "sintomas de gripe",
    )

    val probeChats: List<String> = listOf(
        "hoje o dia foi bem corrido", "meu time ganhou de virada", "tô exausto depois do treino", "a comida da minha sogra é sensacional",
        "fiquei preso no elevador hoje", "tô pensando em adotar um gato", "choveu bem na hora que eu saí", "que semana cansativa",
        "minha filha aprendeu a andar de bicicleta", "o café da manhã do hotel era ótimo", "ando dormindo muito pouco",
        "acho que vou pedir uma pizza hoje", "você é bem esperto", "e você, tá bem?", "você gosta de chuva?", "kkkkk muito bom",
        "nossa, que susto", "poxa, que chato", "ah tá, entendi agora", "tô feliz demais hoje", "odeio segunda-feira",
        "sinto saudade da minha cidade", "perdi o celular na praia ano passado", "meu irmão só fala de bitcoin no almoço",
        "a bateria do carro arriou hoje cedo", "o wi-fi da casa da minha tia nunca funcionou", "minha memória anda péssima ultimamente",
        "tirei o dia pra descansar e desliguei o telefone", "o cara do aplicativo cancelou a corrida três vezes",
        "ontem assisti um documentário sobre golpes na internet", "comprei uma câmera pra fotografar pássaros",
        "meu chefe bloqueou minha agenda a semana inteira", "fiquei sem bateria social depois da festa", "o show foi tão bom que nem peguei o celular",
        "a senha da minha vida é paciência", "liguei pro meu pai e ficamos horas conversando", "abri um vinho pra comemorar",
        "o jogo de ontem travou minha garganta de tanto gritar", "tô sem cabeça pra nada hoje", "você já viu o pôr do sol hoje?",
    )

    /** Todas as frases de prova com o rótulo. Os pedidos incluem as frases de prova da régua do cérebro. */
    val probes: List<ActExample> by lazy {
        (probeCommands + SenseRuler.probes.map { it.first }).distinct().map { ActExample(it, Act.COMMAND) } +
            probeQuestions.map { ActExample(it, Act.QUESTION) } +
            probeChats.map { ActExample(it, Act.CHAT) }
    }

    /**
     * As frases de fábrica do treino. [manualSays] = a coluna "o que você diz" do manual (vazio = só os exemplos escritos no código).
     * Frase que também é de prova nunca entra.
     */
    fun builtIn(manualSays: List<String> = emptyList()): List<ActExample> {
        val held = probes.map { SpeechAct.key(it.text) }.toSet()
        val out = LinkedHashMap<String, ActExample>()
        fun put(text: String, act: Act) {
            val k = SpeechAct.key(text)
            if (k.isEmpty() || k in held || k in out) return
            out[k] = ActExample(text, act)
        }
        // conversa e pergunta primeiro: se uma frase estiver nas duas listas, vale a que não vira comando
        chats.forEach { put(it, Act.CHAT) }
        questions.forEach { put(it, Act.QUESTION) }
        commands.forEach { put(it, Act.COMMAND) }
        SenseExamples.phrases.forEach { (phrase, target) -> put(phrase, Act.COMMAND); put(target, Act.COMMAND) }
        fromManual(manualSays).forEach { put(it, Act.COMMAND) }
        return out.values.toList()
    }
}
