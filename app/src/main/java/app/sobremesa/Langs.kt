package app.sobremesa

import java.util.Locale

/**
 * The languages that both models handle. The recogniser was measured on 22 to 30 real sentences
 * of each: 3 to 8 % of words wrong. Polish was heard well too, but the small summariser
 * invented details from it, so it is left out.
 *
 * The examples matter more than the instructions for a small model, so each language has its own:
 * [heard] is what people say at the table, [told] the summary somebody would like to read.
 */
enum class Lang(
    val prompt: String, val locale: Locale, val calling: String,
    val about: About, val heard: List<String>, val told: Told,
) {
    ES("espagnol", Locale.forLanguageTag("es-ES"), "Te hablan a ti.", About("Ayer fui al mercado con %s y compramos pescado para el domingo.",
        "Alguien fue ayer al mercado con %s y compraron pescado para el domingo."), listOf(
        "Tráeme un vaso, porfa. Voy. ¿Más ensalada? No, gracias, estoy llena.",
        "No sabéis lo que me pasó en el aeropuerto. Llego al control, abro la maleta y entonces el guardia me mira y",
        "Ayer se me rompió el coche en la autopista. ¿Otra vez? Sí, tuve que esperar dos horas a la gruga, y al final la reparación son cuatrocientos euros. Vende ya ese coche, hombre.",
        "¿has dormido bien? ¿Quieres venir mañana al mercado con nosotros a las nueve?",
        "A mi hermana Marta la han cogido en el hospital de Cádiz, empieza el tres de febrero. ¡Qué bien! ¿Y la casa? La vende ella, yo le pago la mudanza. Pide doscientos mil.",
        "Pásame la sal. Qué bueno está el vino este. ¿Quién quiere postre? Yo un poco."),
        Told("A alguien se le averió el coche ayer en la autopista: 400 € de reparación.",
            "A alguien se le averió el coche ayer en la autopista: dos horas de espera y 400 € de reparación. Le aconsejan vender el coche.",
            "te preguntan si has dormido bien y si quieres ir mañana al mercado a las 9.",
            "Marta empieza en el hospital de Cádiz el 3 de febrero y vende su casa por 200 000 €.",
            "Marta, la hermana de alguien, ha conseguido trabajo en el hospital de Cádiz y empieza el 3 de febrero. Vende su casa por 200 000 € y le pagan la mudanza.")),
    EN("anglais", Locale.UK, "They are talking to you.", About("Yesterday I went to the market with %s and we bought fish for Sunday.",
        "Someone went to the market with %s yesterday, and they bought fish for Sunday."), listOf(
        "Get me a glass, please. Coming. More salad? No thanks, I'm full.",
        "You won't believe what happened to me at the airport. I get to security, I open my suitcase and then the guard looks at me and",
        "My car broke down on the motorway yesterday. Again? Yes, I had to wait two hours for the toe truck, and in the end the repair is four hundred euros. Just sell that car, man.",
        "did you sleep well? Do you want to come to the market with us tomorrow at nine?",
        "My sister Marta got the job at the hospital in Cadiz, she starts on the third of February. That's great! And the house? She's selling it, I'm paying for the move. She wants two hundred thousand.",
        "Pass me the salt. This wine is so good. Who wants dessert? Just a little for me."),
        Told("Someone's car broke down on the motorway yesterday: a €400 repair.",
            "Someone's car broke down on the motorway yesterday: a two-hour wait and a €400 repair. They are told to sell the car.",
            "they are asking if you slept well, and if you want to come to the market tomorrow at 9.",
            "Marta starts at the hospital in Cadiz on 3 February and is selling her house for €200,000.",
            "Marta, someone's sister, got a job at the hospital in Cadiz and starts on 3 February. She is selling her house for €200,000, and the move is being paid for her.")),
    FR("français", Locale.FRANCE, "On te parle.", About("Hier je suis allé au marché avec %s et on a acheté du poisson pour dimanche.",
        "Quelqu'un est allé au marché avec %s hier, et ils ont acheté du poisson pour dimanche."), listOf(
        "Apporte-moi un verre, s'il te plaît. J'arrive. Encore de la salade ? Non merci, je n'ai plus faim.",
        "Vous ne savez pas ce qui m'est arrivé à l'aéroport. J'arrive au contrôle, j'ouvre ma valise et là le garde me regarde et",
        "Hier je suis tombé en panne sur l'autoroute. Encore ? Oui, j'ai attendu la des panneuses pendant deux heures, et au final la réparation c'est quatre cents euros. Mais vends-la, cette voiture.",
        "tu as bien dormi ? Tu veux venir au marché avec nous demain à neuf heures ?",
        "Ma sœur Marta a été prise à l'hôpital de Cadix, elle commence le trois février. Super ! Et la maison ? Elle la vend, moi je lui paie le déménagement. Elle en demande deux cent mille.",
        "Passe-moi le sel. Qu'est-ce qu'il est bon, ce vin. Qui veut du dessert ? Un peu pour moi."),
        Told("Quelqu'un est tombé en panne sur l'autoroute hier : 400 € de réparation.",
            "Quelqu'un est tombé en panne sur l'autoroute hier : deux heures d'attente et 400 € de réparation. On lui conseille de vendre la voiture.",
            "on te demande si tu as bien dormi, et si tu veux venir au marché demain à 9 h.",
            "Marta commence à l'hôpital de Cadix le 3 février et vend sa maison 200 000 €.",
            "Marta, la sœur de quelqu'un, est embauchée à l'hôpital de Cadix et commence le 3 février. Elle vend sa maison 200 000 €, et on lui paie le déménagement.")),
    DE("allemand", Locale.GERMANY, "Man spricht mit dir.", About("Gestern war ich mit %s auf dem Markt und wir haben Fisch für Sonntag gekauft.",
        "Jemand war gestern mit %s auf dem Markt, und sie haben Fisch für Sonntag gekauft."), listOf(
        "Bring mir bitte ein Glas. Komme schon. Noch Salat? Nein danke, ich bin satt.",
        "Ihr glaubt nicht, was mir am Flughafen passiert ist. Ich komme zur Kontrolle, mache den Koffer auf und dann schaut mich der Beamte an und",
        "Gestern ist mein Auto auf der Autobahn liegen geblieben. Schon wieder? Ja, ich musste zwei Stunden auf den Abschlepp Wagen warten, und am Ende kostet die Reparatur vierhundert Euro. Verkauf das Auto doch endlich.",
        "hast du gut geschlafen? Willst du morgen um neun mit uns auf den Markt kommen?",
        "Meine Schwester Marta hat die Stelle im Krankenhaus in Cádiz bekommen, sie fängt am dritten Februar an. Wie schön! Und das Haus? Das verkauft sie, ich zahle ihr den Umzug. Sie will zweihunderttausend.",
        "Gib mir mal das Salz. Der Wein ist aber gut. Wer möchte Nachtisch? Ich ein bisschen."),
        Told("Jemand hatte gestern eine Autopanne auf der Autobahn: 400 € Reparatur.",
            "Jemand hatte gestern eine Autopanne auf der Autobahn: zwei Stunden Wartezeit und 400 € Reparatur. Man rät, das Auto zu verkaufen.",
            "man fragt dich, ob du gut geschlafen hast und ob du morgen um 9 Uhr mit auf den Markt kommen willst.",
            "Marta fängt am 3. Februar im Krankenhaus in Cádiz an und verkauft ihr Haus für 200.000 €.",
            "Marta, die Schwester von jemandem, hat eine Stelle im Krankenhaus in Cádiz bekommen und fängt am 3. Februar an. Sie verkauft ihr Haus für 200.000 €, und der Umzug wird ihr bezahlt.")),
    IT("italien", Locale.ITALY, "Stanno parlando con te.", About("Ieri sono andato al mercato con %s e abbiamo comprato il pesce per domenica.",
        "Qualcuno è andato ieri al mercato con %s, e hanno comprato il pesce per domenica."), listOf(
        "Portami un bicchiere, per favore. Arrivo. Ancora insalata? No grazie, sono piena.",
        "Non sapete cosa mi è successo all'aeroporto. Arrivo al controllo, apro la valigia e a quel punto la guardia mi guarda e",
        "Ieri mi si è rotta la macchina in autostrada. Di nuovo? Sì, ho dovuto aspettare due ore il carro a trezzi, e alla fine la riparazione sono quattrocento euro. Ma vendila, quella macchina.",
        "hai dormito bene? Vuoi venire al mercato con noi domani alle nove?",
        "Mia sorella Marta è stata presa all'ospedale di Cadice, comincia il tre febbraio. Che bello! E la casa? La vende lei, io le pago il trasloco. Chiede duecentomila.",
        "Passami il sale. Che buono questo vino. Chi vuole il dolce? Io un pochino."),
        Told("Ieri a qualcuno si è rotta la macchina in autostrada: 400 € di riparazione.",
            "Ieri a qualcuno si è rotta la macchina in autostrada: due ore di attesa e 400 € di riparazione. Gli consigliano di vendere la macchina.",
            "ti chiedono se hai dormito bene e se vuoi andare al mercato domani alle 9.",
            "Marta comincia all'ospedale di Cadice il 3 febbraio e vende la casa a 200.000 €.",
            "Marta, la sorella di qualcuno, è stata assunta all'ospedale di Cadice e comincia il 3 febbraio. Vende la casa a 200.000 € e le pagano il trasloco.")),
    PT("portugais", Locale.forLanguageTag("pt-PT"), "Estão a falar contigo.", About("Ontem fui ao mercado com %s e comprámos peixe para domingo.",
        "Alguém foi ontem ao mercado com %s, e compraram peixe para domingo."), listOf(
        "Traz-me um copo, por favor. Já vou. Mais salada? Não, obrigada, estou cheia.",
        "Não sabem o que me aconteceu no aeroporto. Chego ao controlo, abro a mala e então o guarda olha para mim e",
        "Ontem o meu carro avariou na autoestrada. Outra vez? Sim, tive de esperar duas horas pelo rebo que, e no fim a reparação são quatrocentos euros. Vende lá esse carro.",
        "dormiste bem? Queres vir connosco ao mercado amanhã às nove?",
        "A minha irmã Marta ficou com o lugar no hospital de Cádis, começa no dia três de fevereiro. Que bom! E a casa? Ela vende-a, eu pago-lhe a mudança. Pede duzentos mil.",
        "Passa-me o sal. Que bom que está este vinho. Quem quer sobremesa? Eu um bocadinho."),
        Told("O carro de alguém avariou ontem na autoestrada: 400 € de reparação.",
            "O carro de alguém avariou ontem na autoestrada: duas horas de espera e 400 € de reparação. Aconselham a vender o carro.",
            "perguntam-te se dormiste bem e se queres ir ao mercado amanhã às 9 h.",
            "A Marta começa no hospital de Cádis a 3 de fevereiro e vende a casa por 200 000 €.",
            "A Marta, irmã de alguém, foi contratada pelo hospital de Cádis e começa a 3 de fevereiro. Vende a casa por 200 000 € e pagam-lhe a mudança.")),
    NL("néerlandais", Locale.forLanguageTag("nl-NL"), "Ze praten tegen jou.", About("Gisteren ben ik met %s naar de markt geweest en we hebben vis gekocht voor zondag.",
        "Iemand is gisteren met %s naar de markt geweest, en ze hebben vis gekocht voor zondag."), listOf(
        "Breng me even een glas, alsjeblieft. Ik kom. Nog wat salade? Nee dank je, ik zit vol.",
        "Jullie geloven nooit wat me op het vliegveld is overkomen. Ik kom bij de controle, doe mijn koffer open en dan kijkt die bewaker me aan en",
        "Gisteren kreeg ik autopech op de snelweg. Alweer? Ja, ik moest twee uur op de take wagen wachten, en uiteindelijk kost de reparatie vierhonderd euro. Verkoop die auto nou eens.",
        "heb je goed geslapen? Wil je morgen om negen uur mee naar de markt?",
        "Mijn zus Marta is aangenomen in het ziekenhuis van Cádiz, ze begint op drie februari. Wat goed! En het huis? Dat verkoopt ze, ik betaal haar verhuizing. Ze vraagt tweehonderdduizend.",
        "Geef me het zout eens. Wat is deze wijn lekker. Wie wil er een toetje? Ik een beetje."),
        Told("Iemand kreeg gisteren autopech op de snelweg: € 400 voor de reparatie.",
            "Iemand kreeg gisteren autopech op de snelweg: twee uur wachten en € 400 voor de reparatie. Het advies is om de auto te verkopen.",
            "ze vragen of je goed hebt geslapen en of je morgen om 9 uur mee wilt naar de markt.",
            "Marta begint op 3 februari in het ziekenhuis van Cádiz en verkoopt haar huis voor € 200.000.",
            "Marta, de zus van iemand, is aangenomen in het ziekenhuis van Cádiz en begint op 3 februari. Ze verkoopt haar huis voor € 200.000 en haar verhuizing wordt betaald."));

    /** The name of the language, in the language of the app. */
    val label get() = locale.getDisplayLanguage(Locale.forLanguageTag(t("fr", "en", "es"))).replaceFirstChar { it.uppercase() }

    companion object {
        /** The language of the phone when it is one of ours, else English. */
        val phone get() = entries.find { it.locale.language == Locale.getDefault().language } ?: EN
    }

    /** Somebody talks about the guest, whose first name replaces %s, but not to them. */
    class About(val heard: String, val told: String)

    /** Model answers for the third, fourth and fifth examples; the others are RIEN and ATTENDRE. */
    class Told(val carShort: String, val car: String, val you: String, val jobShort: String, val job: String)
}
