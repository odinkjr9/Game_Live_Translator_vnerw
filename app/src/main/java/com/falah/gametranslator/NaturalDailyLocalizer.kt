package com.falah.gametranslator

object NaturalDailyLocalizer {

    @Volatile
    var isNaturalDailyEnabled: Boolean = true

    // 1. Pre-translation normalization: Indonesian slang / bahasa gaul -> clean Indonesian so ML Kit translates accurately
    private val idDailyPreMap: List<Pair<Regex, String>> = listOf(
        // Pronouns & particles
        Regex("\\bgue\\b|\\bgua\\b|\\bgw\\b", RegexOption.IGNORE_CASE) to "aku",
        Regex("\\blu\\b|\\bloe\\b|\\blo\\b", RegexOption.IGNORE_CASE) to "kamu",
        Regex("\\bdia\\b|\\bdoi\\b", RegexOption.IGNORE_CASE) to "dia",
        Regex("\\bbro\\b|\\bbre\\b|\\bbang\\b|\\bgan\\b|\\bsob\\b|\\bcuys\\b|\\bcuy\\b", RegexOption.IGNORE_CASE) to "teman",
        Regex("\\bguys\\b|\\bges\\b|\\bgaes\\b", RegexOption.IGNORE_CASE) to "teman-teman",
        Regex("\\bgak\\b|\\bga\\b|\\bnggak\\b|\\bngga\\b|\\bgk\\b|\\bkagak\\b", RegexOption.IGNORE_CASE) to "tidak",
        Regex("\\budah\\b|\\buda\\b|\\bdah\\b", RegexOption.IGNORE_CASE) to "sudah",
        Regex("\\bbelom\\b|\\bblm\\b", RegexOption.IGNORE_CASE) to "belum",
        Regex("\\bbanget\\b|\\bbgt\\b|\\bparah\\b", RegexOption.IGNORE_CASE) to "sekali",
        Regex("\\bbentar\\b|\\bbtr\\b", RegexOption.IGNORE_CASE) to "sebentar",
        Regex("\\bemang\\b|\\bemg\\b", RegexOption.IGNORE_CASE) to "memang",
        Regex("\\bkalo\\b|\\bkl\\b|\\bklau\\b", RegexOption.IGNORE_CASE) to "kalau",
        Regex("\\bgimana\\b|\\bgmn\\b", RegexOption.IGNORE_CASE) to "bagaimana",
        Regex("\\bkenapa\\b|\\bknp\\b", RegexOption.IGNORE_CASE) to "mengapa",
        Regex("\\bngapain\\b", RegexOption.IGNORE_CASE) to "sedang melakukan apa",
        Regex("\\bsoalnya\\b", RegexOption.IGNORE_CASE) to "karena",
        Regex("\\bmakanya\\b", RegexOption.IGNORE_CASE) to "oleh karena itu",
        Regex("\\bpadahal\\b", RegexOption.IGNORE_CASE) to "meskipun sebenarnya",
        Regex("\\bdoang\\b|\\baja\\b|\\baj\\b", RegexOption.IGNORE_CASE) to "saja",
        Regex("\\bgitu\\b|\\bgt\\b", RegexOption.IGNORE_CASE) to "begitu",
        Regex("\\bgini\\b", RegexOption.IGNORE_CASE) to "begini",
        Regex("\\bkayak\\b|\\bkaya\\b|\\bkyk\\b", RegexOption.IGNORE_CASE) to "seperti",
        Regex("\\bpengen\\b|\\bpingin\\b|\\bpgn\\b", RegexOption.IGNORE_CASE) to "ingin",
        Regex("\\btau\\b|\\btahu\\b", RegexOption.IGNORE_CASE) to "tahu",
        Regex("\\bkasih tau\\b|\\bkasih tahu\\b", RegexOption.IGNORE_CASE) to "beri tahu",

        // Indonesian modern slang / bahasa gaul sehari-hari
        Regex("\\bmager\\b", RegexOption.IGNORE_CASE) to "malas bergerak",
        Regex("\\bgabut\\b", RegexOption.IGNORE_CASE) to "tidak ada kerjaan dan bosan",
        Regex("\\bbaper\\b", RegexOption.IGNORE_CASE) to "terbawa perasaan",
        Regex("\\bgercep\\b", RegexOption.IGNORE_CASE) to "gerak cepat",
        Regex("\\bsantuy\\b|\\bselo\\b|\\bselow\\b", RegexOption.IGNORE_CASE) to "santai saja",
        Regex("\\bwoles\\b", RegexOption.IGNORE_CASE) to "santai tenang",
        Regex("\\bcekidot\\b", RegexOption.IGNORE_CASE) to "lihat ini",
        Regex("\\bgokil\\b|\\bgoks\\b", RegexOption.IGNORE_CASE) to "luar biasa gila",
        Regex("\\bmantul\\b", RegexOption.IGNORE_CASE) to "mantap betul",
        Regex("\\bpecah\\b", RegexOption.IGNORE_CASE) to "sangat seru",
        Regex("\\bseru abis\\b", RegexOption.IGNORE_CASE) to "sangat menyenangkan",
        Regex("\\bkeren abis\\b", RegexOption.IGNORE_CASE) to "sangat keren",
        Regex("\\banjir\\b|\\banjay\\b|\\banjim\\b", RegexOption.IGNORE_CASE) to "astaga gila",
        Regex("\\bbuset\\b|\\bbujug\\b", RegexOption.IGNORE_CASE) to "astaga",
        Regex("\\bwkwk\\w*\\b|\\bhaha\\w*\\b|\\bngakak\\b", RegexOption.IGNORE_CASE) to "tertawa terbahak-bahak",
        Regex("\\breceh\\b", RegexOption.IGNORE_CASE) to "lucu sederhana",
        Regex("\\bgaring\\b", RegexOption.IGNORE_CASE) to "tidak lucu",
        Regex("\\bhalu\\b", RegexOption.IGNORE_CASE) to "berkhayal",
        Regex("\\bhalu banget\\b", RegexOption.IGNORE_CASE) to "terlalu berkhayal",
        Regex("\\boverthinking\\b|\\bovt\\b", RegexOption.IGNORE_CASE) to "terlalu banyak berpikir",
        Regex("\\bhealing\\b", RegexOption.IGNORE_CASE) to "istirahat menenangkan diri",
        Regex("\\bvibes\\b", RegexOption.IGNORE_CASE) to "suasana",
        Regex("\\bflexing\\b", RegexOption.IGNORE_CASE) to "pamer",
        Regex("\\bghosting\\b", RegexOption.IGNORE_CASE) to "menghilang tanpa kabar",
        Regex("\\bphp\\b", RegexOption.IGNORE_CASE) to "memberi harapan palsu",
        Regex("\\bcinlok\\b", RegexOption.IGNORE_CASE) to "cinta lokasi",
        Regex("\\bbucin\\b", RegexOption.IGNORE_CASE) to "tergila-gila cinta",
        Regex("\\bjomblo\\b", RegexOption.IGNORE_CASE) to "sendirian belum punya pasangan",
        Regex("\\bpansos\\b", RegexOption.IGNORE_CASE) to "cari perhatian",
        Regex("\\bkepo\\b", RegexOption.IGNORE_CASE) to "ingin tahu urusan orang",
        Regex("\\bjulid\\b", RegexOption.IGNORE_CASE) to "iri dan suka berkomentar negatif",
        Regex("\\bnyinyir\\b", RegexOption.IGNORE_CASE) to "berkomentar pedas",
        Regex("\\bsotoy\\b", RegexOption.IGNORE_CASE) to "sok tahu",
        Regex("\\blebay\\b", RegexOption.IGNORE_CASE) to "berlebihan",
        Regex("\\balay\\b", RegexOption.IGNORE_CASE) to "norak berlebihan",
        Regex("\\bculun\\b|\\bcupu\\b", RegexOption.IGNORE_CASE) to "payah dan lemah",
        Regex("\\bpro banget\\b|\\bpro player\\b", RegexOption.IGNORE_CASE) to "sangat ahli bermain",
        Regex("\\bnoob\\b|\\bnub\\b|\\bnewbie\\b", RegexOption.IGNORE_CASE) to "pemula",
        Regex("\\bbeban\\b", RegexOption.IGNORE_CASE) to "menyusahkan tim",
        Regex("\\bampun\\b|\\bampun dah\\b", RegexOption.IGNORE_CASE) to "menyerah",
        Regex("\\bauto\\b", RegexOption.IGNORE_CASE) to "otomatis langsung",
        Regex("\\bfix\\b", RegexOption.IGNORE_CASE) to "pasti",
        Regex("\\bvalid\\b", RegexOption.IGNORE_CASE) to "benar sekali",
        Regex("\\breal\\b", RegexOption.IGNORE_CASE) to "nyata sungguhan",
        Regex("\\bsabi\\b", RegexOption.IGNORE_CASE) to "bisa ayo",
        Regex("\\bkuy\\b|\\byuk\\b|\\bgaskeun\\b|\\bgaspol\\b", RegexOption.IGNORE_CASE) to "ayo berangkat",
        Regex("\\bskip\\b", RegexOption.IGNORE_CASE) to "lewati saja",
        Regex("\\bcabut\\b", RegexOption.IGNORE_CASE) to "pergi meninggalkan tempat",
        Regex("\\bnebeng\\b", RegexOption.IGNORE_CASE) to "menumpang",
        Regex("\\btraktir\\b", RegexOption.IGNORE_CASE) to "membayari makan",
        Regex("\\bbokek\\b|\\bkere\\b", RegexOption.IGNORE_CASE) to "tidak punya uang",
        Regex("\\bcuan\\b", RegexOption.IGNORE_CASE) to "untung uang",
        Regex("\\bsultan\\b", RegexOption.IGNORE_CASE) to "orang sangat kaya",
        Regex("\\bmiskin\\b", RegexOption.IGNORE_CASE) to "tidak punya uang",
        Regex("\\bpelit\\b", RegexOption.IGNORE_CASE) to "kikir",
        Regex("\\bbocil\\b", RegexOption.IGNORE_CASE) to "anak kecil",
        Regex("\\bbaperan\\b", RegexOption.IGNORE_CASE) to "mudah tersinggung",
        Regex("\\bmood\\b", RegexOption.IGNORE_CASE) to "suasana hati",
        Regex("\\bbad mood\\b", RegexOption.IGNORE_CASE) to "suasana hati buruk",
        Regex("\\bgalau\\b", RegexOption.IGNORE_CASE) to "sedih bingung",
        Regex("\\bpusing\\b|\\bpuyeng\\b", RegexOption.IGNORE_CASE) to "sakit kepala bingung",
        Regex("\\bcapek\\b|\\bcape\\b", RegexOption.IGNORE_CASE) to "lelah",
        Regex("\\bngantuk\\b", RegexOption.IGNORE_CASE) to "mengantuk",
        Regex("\\blaper\\b", RegexOption.IGNORE_CASE) to "lapar",
        Regex("\\bhaus\\b", RegexOption.IGNORE_CASE) to "dahaga",

        // Indonesian gaming & voice chat slang
        Regex("\\bbantuin\\b", RegexOption.IGNORE_CASE) to "tolong bantu",
        Regex("\\btungguin\\b", RegexOption.IGNORE_CASE) to "tolong tunggu",
        Regex("\\bliatin\\b", RegexOption.IGNORE_CASE) to "tolong awasi",
        Regex("\\bjagain\\b", RegexOption.IGNORE_CASE) to "tolong jaga",
        Regex("\\bkasihin\\b", RegexOption.IGNORE_CASE) to "tolong berikan",
        Regex("\\bambillin\\b|\\bambilin\\b", RegexOption.IGNORE_CASE) to "tolong ambilkan",
        Regex("\\bsekarat\\b", RegexOption.IGNORE_CASE) to "nyawanya hampir habis",
        Regex("\\bmabar\\b", RegexOption.IGNORE_CASE) to "main bersama",
        Regex("\\bnyangkut\\b", RegexOption.IGNORE_CASE) to "terjebak tidak bisa bergerak",
        Regex("\\bngelag\\b|\\blagging\\b|\\bpatah-patah\\b", RegexOption.IGNORE_CASE) to "koneksi internet lambat",
        Regex("\\bafk\\b", RegexOption.IGNORE_CASE) to "sedang meninggalkan permainan sebentar",
        Regex("\\bbrb\\b", RegexOption.IGNORE_CASE) to "segera kembali",
        Regex("\\botw\\b", RegexOption.IGNORE_CASE) to "sedang dalam perjalanan",
        Regex("\\bgg\\b", RegexOption.IGNORE_CASE) to "permainan yang bagus",
        Regex("\\bggwp\\b", RegexOption.IGNORE_CASE) to "permainan yang sangat bagus",
        Regex("\\bnt\\b", RegexOption.IGNORE_CASE) to "usaha yang bagus",
        Regex("\\bwp\\b", RegexOption.IGNORE_CASE) to "bermain dengan bagus",
        Regex("\\bop\\b", RegexOption.IGNORE_CASE) to "terlalu kuat",
        Regex("\\bnerf\\b", RegexOption.IGNORE_CASE) to "diperlemah",
        Regex("\\bbuff\\b", RegexOption.IGNORE_CASE) to "diperkuat",
        Regex("\\brespawn\\b", RegexOption.IGNORE_CASE) to "hidup kembali",
        Regex("\\bheal\\b|\\bhealin\\b", RegexOption.IGNORE_CASE) to "pulihkan darah",
        Regex("\\brevive\\b|\\brevivin\\b", RegexOption.IGNORE_CASE) to "hidupkan kembali",
        Regex("\\blooting\\b|\\bloot\\b", RegexOption.IGNORE_CASE) to "mengambil barang",
        Regex("\\bfarming\\b", RegexOption.IGNORE_CASE) to "mengumpulkan sumber daya",
        Regex("\\bpush\\b", RegexOption.IGNORE_CASE) to "maju menyerang",
        Regex("\\bdefend\\b|\\bdef\\b", RegexOption.IGNORE_CASE) to "bertahan",
        Regex("\\bflank\\b", RegexOption.IGNORE_CASE) to "menyerang dari samping",
        Regex("\\bbackstab\\b", RegexOption.IGNORE_CASE) to "menyerang dari belakang",
        Regex("\\bcamper\\b|\\bngendok\\b", RegexOption.IGNORE_CASE) to "bersembunyi menunggu musuh",
        Regex("\\bcheater\\b|\\bcit\\b", RegexOption.IGNORE_CASE) to "pemain curang",
        Regex("\\btoxic\\b", RegexOption.IGNORE_CASE) to "kasar dan tidak sportif",
        Regex("\\bsmurf\\b", RegexOption.IGNORE_CASE) to "pemain ahli memakai akun baru",
        Regex("\\bcarry\\b|\\bgendong\\b", RegexOption.IGNORE_CASE) to "membantu tim menang",
        Regex("\\bclutch\\b", RegexOption.IGNORE_CASE) to "menang sendirian di situasi kritis",
        Regex("\\bspawn kill\\b", RegexOption.IGNORE_CASE) to "membunuh saat baru hidup",
        Regex("\\bobby\\b", RegexOption.IGNORE_CASE) to "rintangan lompat",
        Regex("\\btrade\\b", RegexOption.IGNORE_CASE) to "tukar item",
        Regex("\\bscam\\b|\\bketipu\\b", RegexOption.IGNORE_CASE) to "penipuan"
    )

    // 2. Pre-translation normalization: English slang / Gen-Z / Gaming slang -> clear English so ML Kit translates accurately to Indonesian
    private val enSlangPreMap: List<Pair<Regex, String>> = listOf(
        // Internet & Gen-Z English Slang
        Regex("\\bno cap\\b", RegexOption.IGNORE_CASE) to "no lie, seriously",
        Regex("\\bfor real\\b|\\bfr\\b", RegexOption.IGNORE_CASE) to "seriously, truly",
        Regex("\\bong\\b|\\bon god\\b", RegexOption.IGNORE_CASE) to "I swear to God, seriously",
        Regex("\\bbet\\b", RegexOption.IGNORE_CASE) to "okay, deal",
        Regex("\\bsay less\\b", RegexOption.IGNORE_CASE) to "understood, I got it",
        Regex("\\bdeadass\\b", RegexOption.IGNORE_CASE) to "completely serious",
        Regex("\\blowkey\\b", RegexOption.IGNORE_CASE) to "kind of, secretly",
        Regex("\\bhighkey\\b", RegexOption.IGNORE_CASE) to "very much, openly",
        Regex("\\bsus\\b", RegexOption.IGNORE_CASE) to "suspicious",
        Regex("\\bsalty\\b", RegexOption.IGNORE_CASE) to "bitter and upset",
        Regex("\\btoxic\\b", RegexOption.IGNORE_CASE) to "rude and mean",
        Regex("\\bcringe\\b", RegexOption.IGNORE_CASE) to "embarrassing and awkward",
        Regex("\\bbased\\b", RegexOption.IGNORE_CASE) to "cool and fearless",
        Regex("\\bgoat\\b|\\bthe goat\\b", RegexOption.IGNORE_CASE) to "the greatest of all time",
        Regex("\\bslay\\b|\\bslaying\\b", RegexOption.IGNORE_CASE) to "doing amazing",
        Regex("\\blit\\b", RegexOption.IGNORE_CASE) to "super exciting and cool",
        Regex("\\bfire\\b", RegexOption.IGNORE_CASE) to "awesome",
        Regex("\\bdope\\b", RegexOption.IGNORE_CASE) to "really cool",
        Regex("\\bsick\\b", RegexOption.IGNORE_CASE) to "awesome",
        Regex("\\bbussin\\b", RegexOption.IGNORE_CASE) to "really delicious and great",
        Regex("\\bmid\\b", RegexOption.IGNORE_CASE) to "mediocre, average",
        Regex("\\btake the l\\b", RegexOption.IGNORE_CASE) to "accept the defeat",
        Regex("\\bbruh\\b|\\bbro\\b|\\bdude\\b|\\bman\\b|\\bmate\\b", RegexOption.IGNORE_CASE) to "bro",
        Regex("\\bfam\\b", RegexOption.IGNORE_CASE) to "friends",
        Regex("\\bbestie\\b", RegexOption.IGNORE_CASE) to "best friend",
        Regex("\\bhomie\\b", RegexOption.IGNORE_CASE) to "close friend",
        Regex("\\bsimp\\b", RegexOption.IGNORE_CASE) to "trying too hard for someone",
        Regex("\\bflex\\b|\\bflexing\\b", RegexOption.IGNORE_CASE) to "showing off",
        Regex("\\bghosted\\b|\\bghosting\\b", RegexOption.IGNORE_CASE) to "disappearing without replying",
        Regex("\\bshade\\b|\\bthrowing shade\\b", RegexOption.IGNORE_CASE) to "insulting subtly",
        Regex("\\btea\\b|\\bspill the tea\\b", RegexOption.IGNORE_CASE) to "gossip and truth",
        Regex("\\bvibe\\b|\\bvibes\\b", RegexOption.IGNORE_CASE) to "atmosphere and mood",
        Regex("\\bchill\\b|\\bchilling\\b", RegexOption.IGNORE_CASE) to "relaxing",
        Regex("\\bhang out\\b", RegexOption.IGNORE_CASE) to "spend time together",
        Regex("\\bbounce\\b|\\bgotta bounce\\b", RegexOption.IGNORE_CASE) to "have to leave now",
        Regex("\\bdip\\b|\\bgotta dip\\b", RegexOption.IGNORE_CASE) to "leave quickly",
        Regex("\\bclutch\\b", RegexOption.IGNORE_CASE) to "saving the game at the last second",
        Regex("\\bchoke\\b|\\bchoked\\b", RegexOption.IGNORE_CASE) to "failed under pressure",
        Regex("\\bnerf\\b", RegexOption.IGNORE_CASE) to "make weaker",
        Regex("\\bbuff\\b", RegexOption.IGNORE_CASE) to "make stronger",
        Regex("\\bop\\b|\\boverpowered\\b", RegexOption.IGNORE_CASE) to "too strong",
        Regex("\\bgg\\b", RegexOption.IGNORE_CASE) to "good game",
        Regex("\\bggwp\\b", RegexOption.IGNORE_CASE) to "good game well played",
        Regex("\\bnt\\b", RegexOption.IGNORE_CASE) to "nice try",
        Regex("\\bwp\\b", RegexOption.IGNORE_CASE) to "well played",
        Regex("\\bafk\\b", RegexOption.IGNORE_CASE) to "away from keyboard",
        Regex("\\bbrb\\b", RegexOption.IGNORE_CASE) to "be right back",
        Regex("\\botw\\b", RegexOption.IGNORE_CASE) to "on the way",
        Regex("\\bidk\\b", RegexOption.IGNORE_CASE) to "I do not know",
        Regex("\\bidc\\b", RegexOption.IGNORE_CASE) to "I do not care",
        Regex("\\bimo\\b|\\bimho\\b", RegexOption.IGNORE_CASE) to "in my opinion",
        Regex("\\btbh\\b", RegexOption.IGNORE_CASE) to "to be honest",
        Regex("\\bngl\\b", RegexOption.IGNORE_CASE) to "not going to lie",
        Regex("\\bsmh\\b", RegexOption.IGNORE_CASE) to "shaking my head in disbelief",
        Regex("\\blmao\\b|\\blmfao\\b|\\blol\\b", RegexOption.IGNORE_CASE) to "laughing out loud",
        Regex("\\bwtf\\b|\\bwth\\b", RegexOption.IGNORE_CASE) to "what the heck",
        Regex("\\bomg\\b", RegexOption.IGNORE_CASE) to "oh my God",
        Regex("\\bmy bad\\b", RegexOption.IGNORE_CASE) to "my fault, sorry",
        Regex("\\bno worries\\b", RegexOption.IGNORE_CASE) to "it is okay, do not worry",
        Regex("\\byou got this\\b", RegexOption.IGNORE_CASE) to "you can do it",
        Regex("\\bwatch your six\\b", RegexOption.IGNORE_CASE) to "watch behind you",
        Regex("\\bthird party\\b", RegexOption.IGNORE_CASE) to "another enemy team attacking us",
        Regex("\\b1 hp\\b|\\bone hp\\b|\\bhe's one\\b|\\bhes one\\b", RegexOption.IGNORE_CASE) to "he has very low health",
        Regex("\\bcracked\\b", RegexOption.IGNORE_CASE) to "insanely skilled at the game",
        Regex("\\bsweaty\\b|\\btryhard\\b", RegexOption.IGNORE_CASE) to "playing overly aggressively",
        Regex("\\bbot\\b", RegexOption.IGNORE_CASE) to "bad player",
        Regex("\\bsmurf\\b", RegexOption.IGNORE_CASE) to "pro player on a new account",
        Regex("\\bcarry\\b|\\bcarrying\\b", RegexOption.IGNORE_CASE) to "leading the team to win",
        Regex("\\bfeed\\b|\\bfeeding\\b", RegexOption.IGNORE_CASE) to "dying repeatedly to the enemy",
        Regex("\\bcamp\\b|\\bcamping\\b", RegexOption.IGNORE_CASE) to "hiding in one spot waiting",
        Regex("\\brush\\b|\\brushing\\b", RegexOption.IGNORE_CASE) to "attacking fast together",
        Regex("\\brotate\\b|\\brotating\\b", RegexOption.IGNORE_CASE) to "moving to another position",
        Regex("\\bping\\b", RegexOption.IGNORE_CASE) to "mark location"
    )

    fun prepareIndonesianForTranslation(rawId: String): String {
        if (!isNaturalDailyEnabled) return rawId
        var text = rawId.trim()
        for ((regex, replacement) in idDailyPreMap) {
            text = regex.replace(text, replacement)
        }
        return text
    }

    fun prepareEnglishForTranslation(rawEn: String): String {
        if (!isNaturalDailyEnabled) return rawEn
        var text = rawEn.trim()
        for ((regex, replacement) in enSlangPreMap) {
            text = regex.replace(text, replacement)
        }
        return text
    }

    fun localizeEnToId(rawIndonesian: String): String {
        if (!isNaturalDailyEnabled || rawIndonesian.isBlank()) return rawIndonesian

        var out = rawIndonesian.trim()

        val phraseRules: List<Pair<Regex, String>> = listOf(
            Regex("\\bApa yang kamu lakukan\\b", RegexOption.IGNORE_CASE) to "Kamu lagi ngapain",
            Regex("\\bApa yang Anda lakukan\\b", RegexOption.IGNORE_CASE) to "Kamu lagi ngapain",
            Regex("\\bApa yang sedang kamu lakukan\\b", RegexOption.IGNORE_CASE) to "Kamu lagi ngapain",
            Regex("\\bApa yang sedang Anda lakukan\\b", RegexOption.IGNORE_CASE) to "Kamu lagi ngapain",
            Regex("\\bApa yang terjadi\\b", RegexOption.IGNORE_CASE) to "Ada apa",
            Regex("\\bSaya tidak tahu\\b", RegexOption.IGNORE_CASE) to "Aku kurang tahu",
            Regex("\\bAku tidak tahu\\b", RegexOption.IGNORE_CASE) to "Aku kurang tahu",
            Regex("\\bSaya tidak peduli\\b", RegexOption.IGNORE_CASE) to "Aku enggak peduli",
            Regex("\\bAku tidak peduli\\b", RegexOption.IGNORE_CASE) to "Aku enggak peduli",
            Regex("\\bSaya mengerti\\b", RegexOption.IGNORE_CASE) to "Oke, paham",
            Regex("\\bAku mengerti\\b", RegexOption.IGNORE_CASE) to "Oke, paham",
            Regex("\\bTolong bantu saya\\b", RegexOption.IGNORE_CASE) to "Tolong bantu aku",
            Regex("\\bTunggu saya\\b", RegexOption.IGNORE_CASE) to "Tunggu aku",
            Regex("\\bIkuti saya\\b", RegexOption.IGNORE_CASE) to "Ikut aku",
            Regex("\\bIkuti aku\\b", RegexOption.IGNORE_CASE) to "Ikut aku",
            Regex("\\bJangan khawatir\\b", RegexOption.IGNORE_CASE) to "Tenang saja",
            Regex("\\bTidak masalah\\b", RegexOption.IGNORE_CASE) to "Enggak masalah",
            Regex("\\bTerima kasih banyak\\b", RegexOption.IGNORE_CASE) to "Makasih banyak",
            Regex("\\bTerima kasih\\b", RegexOption.IGNORE_CASE) to "Makasih",
            Regex("\\bMaafkan saya\\b", RegexOption.IGNORE_CASE) to "Maaf ya",
            Regex("\\bMaafkan aku\\b", RegexOption.IGNORE_CASE) to "Maaf ya",
            Regex("\\bApakah kamu\\b", RegexOption.IGNORE_CASE) to "Apa kamu",
            Regex("\\bApakah Anda\\b", RegexOption.IGNORE_CASE) to "Apa kamu",
            Regex("\\bApakah itu\\b", RegexOption.IGNORE_CASE) to "Apa itu",
            Regex("\\bSaudara laki-laki\\b", RegexOption.IGNORE_CASE) to "Bro",
            Regex("\\bsaudara\\b", RegexOption.IGNORE_CASE) to "bro",
            Regex("\\bbung\\b", RegexOption.IGNORE_CASE) to "bro",
            Regex("\\bSejujurnya\\b", RegexOption.IGNORE_CASE) to "Jujur aja",
            Regex("\\bTidak berbohong\\b", RegexOption.IGNORE_CASE) to "Seriusan",
            Regex("\\bTerus terang\\b", RegexOption.IGNORE_CASE) to "Jujur aja",
            Regex("\\bSangat mencurigakan\\b", RegexOption.IGNORE_CASE) to "Mencurigakan banget (sus)",
            Regex("\\bMencurigakan\\b", RegexOption.IGNORE_CASE) to "Mencurigakan (sus)",
            Regex("\\bLuar biasa\\b", RegexOption.IGNORE_CASE) to "Gokil / Keren banget",
            Regex("\\bPamer\\b", RegexOption.IGNORE_CASE) to "Pamer (flexing)"
        )

        for ((regex, rep) in phraseRules) {
            out = regex.replace(out, rep)
        }

        out = Regex("\\bSaya\\b").replace(out, "Aku")
        out = Regex("\\bsaya\\b").replace(out, "aku")
        out = Regex("\\bAnda\\b").replace(out, "Kamu")
        out = Regex("\\banda\\b").replace(out, "kamu")
        out = Regex("\\bTidak\\b").replace(out, "Enggak")
        out = Regex("\\btidak\\b").replace(out, "enggak")
        out = Regex("\\bMengapa\\b").replace(out, "Kenapa")
        out = Regex("\\bmengapa\\b").replace(out, "kenapa")
        out = Regex("\\bBagaimana\\b").replace(out, "Gimana")
        out = Regex("\\bbagaimana\\b").replace(out, "gimana")
        out = Regex("\\bSebentar\\b").replace(out, "Bentar")
        out = Regex("\\bsebentar\\b").replace(out, "bentar")
        out = Regex("\\bsangat\\s+([a-zA-Z]+)", RegexOption.IGNORE_CASE).replace(out) { m ->
            val word = m.groupValues[1]
            val startsAtBeginning = m.range.first == 0
            val formattedWord = if (startsAtBeginning) {
                word.replaceFirstChar { ch -> ch.titlecase() }
            } else {
                word.lowercase()
            }
            "$formattedWord banget"
        }

        return out.replace(Regex("\\s+"), " ").trim()
    }

    fun localizeIdToEn(rawEnglish: String): String {
        if (!isNaturalDailyEnabled || rawEnglish.isBlank()) return rawEnglish
        var out = rawEnglish.trim()

        val enNaturalRules: List<Pair<Regex, String>> = listOf(
            Regex("\\bI am\\b") to "I'm",
            Regex("\\bYou are\\b") to "You're",
            Regex("\\byou are\\b") to "you're",
            Regex("\\bWe are\\b") to "We're",
            Regex("\\bwe are\\b") to "we're",
            Regex("\\bThey are\\b") to "They're",
            Regex("\\bthey are\\b") to "they're",
            Regex("\\bIt is\\b") to "It's",
            Regex("\\bit is\\b") to "it's",
            Regex("\\bThat is\\b") to "That's",
            Regex("\\bthat is\\b") to "that's",
            Regex("\\bWhat is\\b") to "What's",
            Regex("\\bwhat is\\b") to "what's",
            Regex("\\bDo not\\b") to "Don't",
            Regex("\\bdo not\\b") to "don't",
            Regex("\\bCannot\\b") to "Can't",
            Regex("\\bcannot\\b") to "can't",
            Regex("\\bWill not\\b") to "Won't",
            Regex("\\bwill not\\b") to "won't",
            Regex("\\bgoing to\\b", RegexOption.IGNORE_CASE) to "gonna",
            Regex("\\bwant to\\b", RegexOption.IGNORE_CASE) to "wanna",
            Regex("\\bgot to\\b", RegexOption.IGNORE_CASE) to "gotta",
            Regex("\\bkind of\\b", RegexOption.IGNORE_CASE) to "kinda",
            Regex("\\bsort of\\b", RegexOption.IGNORE_CASE) to "sorta",
            Regex("\\bWait a moment\\b", RegexOption.IGNORE_CASE) to "Hold on a sec",
            Regex("\\bWait a minute\\b", RegexOption.IGNORE_CASE) to "Hold on a sec",
            Regex("\\bBe careful\\b", RegexOption.IGNORE_CASE) to "Watch out",
            Regex("\\bLet us go\\b", RegexOption.IGNORE_CASE) to "Let's go",
            Regex("\\bMy fault\\b", RegexOption.IGNORE_CASE) to "My bad",
            Regex("\\bI apologize\\b", RegexOption.IGNORE_CASE) to "Sorry about that",
            Regex("\\bGood game\\b", RegexOption.IGNORE_CASE) to "GG",
            Regex("\\bNice try\\b", RegexOption.IGNORE_CASE) to "NT",
            Regex("\\bOn the way\\b", RegexOption.IGNORE_CASE) to "OTW",
            Regex("\\bBe right back\\b", RegexOption.IGNORE_CASE) to "BRB"
        )

        for ((regex, rep) in enNaturalRules) {
            out = regex.replace(out, rep)
        }
        return out
    }
}
