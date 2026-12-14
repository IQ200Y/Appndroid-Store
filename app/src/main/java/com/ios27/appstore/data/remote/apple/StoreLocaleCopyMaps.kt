package com.ios27.appstore.data.remote.apple

import java.util.Locale

/**
 * Centralized 12-language copy & genre fallback helper (`en`, `ar`, `fr`, `es`, `de`, `tr`,
 * `it`, `pt`, `ru`, `ja`, `ko`, `zh`) shared by `Arcade` and `Games` sanitizers/sources.
 *
 * Preserves 100% parity for existing English (`en`) and Arabic (`ar`) copy while ensuring
 * every other supported language receives crisp localized genres, badges, and structural
 * fallbacks instead of raw English strings.
 */
object StoreLocaleCopyMaps {

    fun normalizeLang(langCode: String): String {
        val lower = langCode.trim().lowercase(Locale.US)
        return when {
            lower.startsWith("ar") -> "ar"
            lower.startsWith("fr") -> "fr"
            lower.startsWith("es") -> "es"
            lower.startsWith("de") -> "de"
            lower.startsWith("tr") -> "tr"
            lower.startsWith("it") -> "it"
            lower.startsWith("pt") -> "pt"
            lower.startsWith("ru") -> "ru"
            lower.startsWith("ja") -> "ja"
            lower.startsWith("ko") -> "ko"
            lower.startsWith("zh") -> "zh"
            else -> "en"
        }
    }

    /**
     * Translates a normalized English Play Store game genre key (e.g. `"action"`, `"role playing"`,
     * `"strategy"`, `"board"`, `"card"`, `"arcade"`, `"indie"`) across all 12 supported locales.
     */
    fun localizePlayGenre(rawKey: String, langCode: String): String? {
        val key = when (val k = rawKey.trim().lowercase(Locale.US)) {
            "roleplaying", "rpg" -> "role playing"
            else -> k
        }
        val lang = normalizeLang(langCode)
        val table = GENRES_BY_LANG[lang] ?: GENRES_BY_LANG["en"]!!
        return table[key]
    }

    fun localizeBadge(upperEnglishBadge: String, langCode: String): String? {
        val lang = normalizeLang(langCode)
        if (lang == "en") return null
        val norm = upperEnglishBadge.trim().uppercase(Locale.US).replace('’', '\'').replace('–', '-').replace('—', '-')
        return BADGES_BY_LANG[lang]?.get(norm)
    }

    fun arcadeWord(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "أركيد"
        "ja" -> "アーケード"
        "ko" -> "아케이드"
        "ru" -> "Аркада"
        else -> "Arcade"
    }

    fun gamesWord(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "ألعاب"
        "fr" -> "Jeux"
        "es" -> "Juegos"
        "de" -> "Spiele"
        "tr" -> "Oyunlar"
        "it" -> "Giochi"
        "pt" -> "Jogos"
        "ru" -> "Игры"
        "ja" -> "ゲーム"
        "ko" -> "게임"
        "zh" -> "游戏"
        else -> "Games"
    }

    fun categoriesTitle(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "الفئات"
        "fr" -> "Catégories"
        "es" -> "Categorías"
        "de" -> "Kategorien"
        "tr" -> "Kategoriler"
        "it" -> "Categorie"
        "pt" -> "Categorias"
        "ru" -> "Категории"
        "ja" -> "カテゴリ"
        "ko" -> "카테고리"
        "zh" -> "分类"
        else -> "Categories"
    }

    fun discoverPerksTitle(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "اكتشف مزايا الأركيد"
        "fr" -> "Découvrez les avantages d'Arcade"
        "es" -> "Descubre las ventajas de Arcade"
        "de" -> "Entdecke die Vorteile von Arcade"
        "tr" -> "Arcade Avantajlarını Keşfet"
        "it" -> "Scopri i vantaggi di Arcade"
        "pt" -> "Descubra as vantagens do Arcade"
        "ru" -> "Преимущества Arcade"
        "ja" -> "Arcadeの魅力を発見"
        "ko" -> "Arcade의 장점 알아보기"
        "zh" -> "探索 Arcade 精彩特色"
        else -> "Discover the Perks of Arcade"
    }

    fun viewGameCta(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "عرض اللعبة"
        "fr" -> "Voir le jeu"
        "es" -> "Ver juego"
        "de" -> "Spiel ansehen"
        "tr" -> "Oyunu Gör"
        "it" -> "Vedi gioco"
        "pt" -> "Ver jogo"
        "ru" -> "Открыть игру"
        "ja" -> "ゲームを見る"
        "ko" -> "게임 보기"
        "zh" -> "查看游戏"
        else -> "View Game"
    }

    fun seeAllGamesLabel(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "عرض جميع الألعاب"
        "fr" -> "Voir tous les jeux"
        "es" -> "Ver todos los juegos"
        "de" -> "Alle Spiele anzeigen"
        "tr" -> "Tüm Oyunları Gör"
        "it" -> "Vedi tutti i giochi"
        "pt" -> "Ver todos os jogos"
        "ru" -> "Показать все игры"
        "ja" -> "すべてのゲームを見る"
        "ko" -> "모든 게임 보기"
        "zh" -> "查看全部游戏"
        else -> "See All Games"
    }

    fun releasedPrefix(dateSuffix: String, langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "صدر في $dateSuffix"
        "fr" -> "Sorti le $dateSuffix"
        "es" -> "Lanzado el $dateSuffix"
        "de" -> "Erschienen am $dateSuffix"
        "tr" -> "Çıkış: $dateSuffix"
        "it" -> "Uscito il $dateSuffix"
        "pt" -> "Lançado em $dateSuffix"
        "ru" -> "Вышло: $dateSuffix"
        "ja" -> "リリース日: $dateSuffix"
        "ko" -> "출시일: $dateSuffix"
        "zh" -> "发布于 $dateSuffix"
        else -> "Released $dateSuffix"
    }

    fun onlyOnArcade(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "حصري على أركيد"
        "fr" -> "Exclusivité Arcade"
        "es" -> "Solo en Arcade"
        "de" -> "Nur auf Arcade"
        "tr" -> "Sadece Arcade'de"
        "it" -> "Solo su Arcade"
        "pt" -> "Só no Arcade"
        "ru" -> "Только в Arcade"
        "ja" -> "Arcade限定"
        "ko" -> "Arcade 독점"
        "zh" -> "Arcade 独占"
        else -> "Only on Arcade"
    }

    fun belovedClassics(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "ألعاب كلاسيكية محبوبة"
        "fr" -> "Grands classiques"
        "es" -> "Clásicos favoritos"
        "de" -> "Beliebte Klassiker"
        "tr" -> "Sevilen Klasikler"
        "it" -> "Grandi classici"
        "pt" -> "Clássicos queridos"
        "ru" -> "Любимая классика"
        "ja" -> "名作クラシック"
        "ko" -> "사랑받는 명작"
        "zh" -> "经典佳作"
        else -> "Beloved Classics"
    }

    fun fromGamingHistory(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "خالدة"
        "fr" -> "de l'histoire du jeu"
        "es" -> "de la historia del juego"
        "de" -> "der Spielegeschichte"
        "tr" -> "oyun tarihinden"
        "it" -> "della storia dei giochi"
        "pt" -> "da história dos jogos"
        "ru" -> "из истории игр"
        "ja" -> "ゲーム史の名作"
        "ko" -> "게임 역사의 명작"
        "zh" -> "游戏史上的经典"
        else -> "from gaming history"
    }

    fun storeWord(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "المتجر"
        "fr" -> "Boutique"
        "es" -> "Tienda"
        "de" -> "Store"
        "tr" -> "Mağaza"
        "it" -> "Store"
        "pt" -> "Loja"
        "ru" -> "Магазин"
        "ja" -> "ストア"
        "ko" -> "스토어"
        "zh" -> "商店"
        else -> "Store"
    }

    fun gameAwardsWord(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "جوائز الألعاب"
        "fr" -> "Prix des jeux"
        "es" -> "Premios de juegos"
        "de" -> "Spiele-Awards"
        "tr" -> "Oyun Ödülleri"
        "it" -> "Premi dei giochi"
        "pt" -> "Prêmios de jogos"
        "ru" -> "Награды игр"
        "ja" -> "ゲームアワード"
        "ko" -> "게임 어워드"
        "zh" -> "游戏大奖"
        else -> "Game Awards"
    }

    fun editorsWord(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "المحررين"
        "fr" -> "la rédaction"
        "es" -> "los editores"
        "de" -> "der Redaktion"
        "tr" -> "Editörler"
        "it" -> "la redazione"
        "pt" -> "os editores"
        "ru" -> "редакции"
        "ja" -> "エディター"
        "ko" -> "에디터"
        "zh" -> "编辑"
        else -> "Editors"
    }

    fun selectedByEditors(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "باختيار المحررين"
        "fr" -> "Sélection de la rédaction"
        "es" -> "Selección de los editores"
        "de" -> "Von der Redaktion ausgewählt"
        "tr" -> "Editörlerin seçimi"
        "it" -> "Scelti dalla redazione"
        "pt" -> "Seleção dos editores"
        "ru" -> "Выбор редакции"
        "ja" -> "エディターのおすすめ"
        "ko" -> "에디터 추천"
        "zh" -> "编辑精选"
        else -> "Selected by Editors"
    }

    fun showOffHighScores(langCode: String): String = when (normalizeLang(langCode)) {
        "ar" -> "استعرض أعلى نقاطك"
        "fr" -> "Affichez vos meilleurs scores"
        "es" -> "Presume de tus mejores puntuaciones"
        "de" -> "Zeig deine Highscores"
        "tr" -> "En yüksek skorlarını göster"
        "it" -> "Mostra i tuoi record"
        "pt" -> "Mostre suas maiores pontuações"
        "ru" -> "Покажите свои рекорды"
        "ja" -> "ハイスコアを披露しよう"
        "ko" -> "최고 점수를 뽐내 보세요"
        "zh" -> "炫耀你的最高分"
        else -> "Show off your high scores"
    }

    private val GENRES_BY_LANG: Map<String, Map<String, String>> = mapOf(
        "en" to mapOf(
            "action" to "Action", "adventure" to "Adventure", "arcade" to "Arcade",
            "board" to "Board", "card" to "Card", "casino" to "Casino",
            "casual" to "Casual", "educational" to "Educational", "family" to "Family",
            "indie" to "Indie", "music" to "Music", "puzzle" to "Puzzle",
            "racing" to "Racing", "role playing" to "Role Playing", "simulation" to "Simulation",
            "sports" to "Sports", "strategy" to "Strategy", "trivia" to "Trivia",
            "word" to "Word", "games" to "Games", "social" to "Social", "entertainment" to "Entertainment"
        ),
        "ar" to mapOf(
            "action" to "أكشن", "adventure" to "مغامرات", "arcade" to "أركيد",
            "board" to "ألعاب لوحية", "card" to "ألعاب الورق", "casino" to "كازينو",
            "casual" to "خفيفة", "educational" to "تعليمية", "family" to "عائلية",
            "indie" to "مستقلة", "music" to "موسيقى", "puzzle" to "ألغاز",
            "racing" to "سباقات", "role playing" to "تقمص الأدوار", "simulation" to "محاكاة",
            "sports" to "رياضة", "strategy" to "استراتيجية", "trivia" to "معلومات عامة",
            "word" to "كلمات", "games" to "ألعاب", "social" to "تواصل اجتماعي", "entertainment" to "ترفيه"
        ),
        "fr" to mapOf(
            "action" to "Action", "adventure" to "Aventure", "arcade" to "Arcade",
            "board" to "Société", "card" to "Cartes", "casino" to "Casino",
            "casual" to "Grand public", "educational" to "Éducatif", "family" to "Famille",
            "indie" to "Indé", "music" to "Musique", "puzzle" to "Réflexion",
            "racing" to "Course", "role playing" to "Jeu de rôle", "simulation" to "Simulation",
            "sports" to "Sport", "strategy" to "Stratégie", "trivia" to "Culture générale",
            "word" to "Mots", "games" to "Jeux", "social" to "Réseaux sociaux", "entertainment" to "Divertissement"
        ),
        "es" to mapOf(
            "action" to "Acción", "adventure" to "Aventura", "arcade" to "Arcade",
            "board" to "Mesa", "card" to "Cartas", "casino" to "Casino",
            "casual" to "Casual", "educational" to "Educativos", "family" to "Familia",
            "indie" to "Indie", "music" to "Música", "puzzle" to "Puzles",
            "racing" to "Carreras", "role playing" to "Rol", "simulation" to "Simulación",
            "sports" to "Deportes", "strategy" to "Estrategia", "trivia" to "Preguntas",
            "word" to "Palabras", "games" to "Juegos", "social" to "Social", "entertainment" to "Entretenimiento"
        ),
        "de" to mapOf(
            "action" to "Action", "adventure" to "Abenteuer", "arcade" to "Arcade",
            "board" to "Brettspiel", "card" to "Kartenspiel", "casino" to "Casino",
            "casual" to "Gelegenheitsspiel", "educational" to "Lernspiel", "family" to "Familie",
            "indie" to "Indie", "music" to "Musik", "puzzle" to "Puzzle",
            "racing" to "Rennen", "role playing" to "Rollenspiel", "simulation" to "Simulation",
            "sports" to "Sport", "strategy" to "Strategie", "trivia" to "Quiz",
            "word" to "Wortspiel", "games" to "Spiele", "social" to "Sozial", "entertainment" to "Unterhaltung"
        ),
        "tr" to mapOf(
            "action" to "Aksiyon", "adventure" to "Macera", "arcade" to "Arcade",
            "board" to "Masa", "card" to "Kart", "casino" to "Kumarhane",
            "casual" to "Klasik", "educational" to "Eğitici", "family" to "Aile",
            "indie" to "Bağımsız", "music" to "Müzik", "puzzle" to "Bulmaca",
            "racing" to "Yarış", "role playing" to "Rol Yapma", "simulation" to "Simülasyon",
            "sports" to "Spor", "strategy" to "Strateji", "trivia" to "Bilgi Yarışması",
            "word" to "Kelime", "games" to "Oyunlar", "social" to "Sosyal", "entertainment" to "Eğlence"
        ),
        "it" to mapOf(
            "action" to "Azione", "adventure" to "Avventura", "arcade" to "Arcade",
            "board" to "Da tavolo", "card" to "Carte", "casino" to "Casinò",
            "casual" to "Passatempo", "educational" to "Educativi", "family" to "Famiglia",
            "indie" to "Indie", "music" to "Musica", "puzzle" to "Rompicapo",
            "racing" to "Corse", "role playing" to "Giochi di ruolo", "simulation" to "Simulazione",
            "sports" to "Sport", "strategy" to "Strategia", "trivia" to "Quiz",
            "word" to "Parole", "games" to "Giochi", "social" to "Social", "entertainment" to "Intrattenimento"
        ),
        "pt" to mapOf(
            "action" to "Ação", "adventure" to "Aventura", "arcade" to "Arcade",
            "board" to "Tabuleiro", "card" to "Cartas", "casino" to "Cassino",
            "casual" to "Casual", "educational" to "Educativos", "family" to "Família",
            "indie" to "Indie", "music" to "Música", "puzzle" to "Quebra-cabeça",
            "racing" to "Corrida", "role playing" to "RPG", "simulation" to "Simulação",
            "sports" to "Esportes", "strategy" to "Estratégia", "trivia" to "Curiosidades",
            "word" to "Palavras", "games" to "Jogos", "social" to "Social", "entertainment" to "Entretenimento"
        ),
        "ru" to mapOf(
            "action" to "Экшен", "adventure" to "Приключения", "arcade" to "Аркады",
            "board" to "Настольные", "card" to "Карточные", "casino" to "Казино",
            "casual" to "Казуальные", "educational" to "Обучающие", "family" to "Семейные",
            "indie" to "Инди", "music" to "Музыкальные", "puzzle" to "Головоломки",
            "racing" to "Гонки", "role playing" to "Ролевые", "simulation" to "Симуляторы",
            "sports" to "Спорт", "strategy" to "Стратегии", "trivia" to "Викторины",
            "word" to "Словесные", "games" to "Игры", "social" to "Социальные", "entertainment" to "Развлечения"
        ),
        "ja" to mapOf(
            "action" to "アクション", "adventure" to "アドベンチャー", "arcade" to "アーケード",
            "board" to "ボード", "card" to "カード", "casino" to "カジノ",
            "casual" to "カジュアル", "educational" to "教育", "family" to "ファミリー",
            "indie" to "インディー", "music" to "音楽", "puzzle" to "パズル",
            "racing" to "レース", "role playing" to "ロールプレイング", "simulation" to "シミュレーション",
            "sports" to "スポーツ", "strategy" to "ストラテジー", "trivia" to "トリビア",
            "word" to "言葉", "games" to "ゲーム", "social" to "ソーシャル", "entertainment" to "エンタメ"
        ),
        "ko" to mapOf(
            "action" to "액션", "adventure" to "어드벤처", "arcade" to "아케이드",
            "board" to "보드", "card" to "카드", "casino" to "카지노",
            "casual" to "캐주얼", "educational" to "교육", "family" to "가족",
            "indie" to "인디", "music" to "음악", "puzzle" to "퍼즐",
            "racing" to "레이싱", "role playing" to "롤플레잉", "simulation" to "시뮬레이션",
            "sports" to "스포츠", "strategy" to "전략", "trivia" to "퀴즈",
            "word" to "단어", "games" to "게임", "social" to "소셜", "entertainment" to "엔터테인먼트"
        ),
        "zh" to mapOf(
            "action" to "动作", "adventure" to "冒险", "arcade" to "街机",
            "board" to "桌面", "card" to "卡牌", "casino" to "娱乐场",
            "casual" to "休闲", "educational" to "教育", "family" to "家庭",
            "indie" to "独立游戏", "music" to "音乐", "puzzle" to "益智",
            "racing" to "竞速", "role playing" to "角色扮演", "simulation" to "模拟",
            "sports" to "体育", "strategy" to "策略", "trivia" to "问答",
            "word" to "文字", "games" to "游戏", "social" to "社交", "entertainment" to "娱乐"
        )
    )

    private val BADGES_BY_LANG: Map<String, Map<String, String>> = mapOf(
        "fr" to mapOf(
            "NEW GAME" to "NOUVEAU JEU", "COMING SOON" to "BIENTÔT", "FEATURED" to "À LA UNE",
            "MAJOR UPDATE" to "MISE À JOUR MAJEURE", "NEW UPDATE" to "NOUVELLE MISE À JOUR",
            "SPECIAL EVENT" to "ÉVÉNEMENT SPÉCIAL", "LIMITED TIME" to "DURÉE LIMITÉE",
            "IN-APP EVENT" to "ÉVÉNEMENT EN JEU", "PRE-ORDER" to "PRÉCOMMANDE",
            "EDITORS' CHOICE" to "CHOIX DE LA RÉDACTION", "FROM THE EDITORS" to "DE LA RÉDACTION"
        ),
        "es" to mapOf(
            "NEW GAME" to "NUEVO JUEGO", "COMING SOON" to "PRÓXIMAMENTE", "FEATURED" to "DESTACADO",
            "MAJOR UPDATE" to "GRAN ACTUALIZACIÓN", "NEW UPDATE" to "NUEVA ACTUALIZACIÓN",
            "SPECIAL EVENT" to "EVENTO ESPECIAL", "LIMITED TIME" to "TIEMPO LIMITADO",
            "IN-APP EVENT" to "EVENTO DEL JUEGO", "PRE-ORDER" to "RESERVA",
            "EDITORS' CHOICE" to "SELECCIÓN DE LOS EDITORES", "FROM THE EDITORS" to "DE LOS EDITORES"
        ),
        "de" to mapOf(
            "NEW GAME" to "NEUES SPIEL", "COMING SOON" to "DEMNÄCHST", "FEATURED" to "EMPFOHLEN",
            "MAJOR UPDATE" to "GROSSES UPDATE", "NEW UPDATE" to "NEUES UPDATE",
            "SPECIAL EVENT" to "SPEZIAL-EVENT", "LIMITED TIME" to "BEGRENZTE ZEIT",
            "IN-APP EVENT" to "IN-APP-EVENT", "PRE-ORDER" to "VORBESTELLEN",
            "EDITORS' CHOICE" to "TIPP DER REDAKTION", "FROM THE EDITORS" to "VON DER REDAKTION"
        ),
        "tr" to mapOf(
            "NEW GAME" to "YENİ OYUN", "COMING SOON" to "YAKINDA", "FEATURED" to "ÖNE ÇIKAN",
            "MAJOR UPDATE" to "BÜYÜK GÜNCELLEME", "NEW UPDATE" to "YENİ GÜNCELLEME",
            "SPECIAL EVENT" to "ÖZEL ETKİNLİK", "LIMITED TIME" to "SINIRLI SÜRE",
            "IN-APP EVENT" to "OYUN İÇİ ETKİNLİK", "PRE-ORDER" to "ÖN SİPARİŞ",
            "EDITORS' CHOICE" to "EDİTÖRÜN SEÇİMİ", "FROM THE EDITORS" to "EDİTÖRLERDEN"
        ),
        "it" to mapOf(
            "NEW GAME" to "NUOVO GIOCO", "COMING SOON" to "IN ARRIVO", "FEATURED" to "IN EVIDENZA",
            "MAJOR UPDATE" to "AGGIORNAMENTO IMPORTANTE", "NEW UPDATE" to "NUOVO AGGIORNAMENTO",
            "SPECIAL EVENT" to "EVENTO SPECIALE", "LIMITED TIME" to "TEMPO LIMITATO",
            "IN-APP EVENT" to "EVENTO IN-APP", "PRE-ORDER" to "PREORDINE",
            "EDITORS' CHOICE" to "SCELTA DELLA REDAZIONE", "FROM THE EDITORS" to "DALLA REDAZIONE"
        ),
        "pt" to mapOf(
            "NEW GAME" to "NOVO JOGO", "COMING SOON" to "EM BREVE", "FEATURED" to "DESTAQUE",
            "MAJOR UPDATE" to "GRANDE ATUALIZAÇÃO", "NEW UPDATE" to "NOVA ATUALIZAÇÃO",
            "SPECIAL EVENT" to "EVENTO ESPECIAL", "LIMITED TIME" to "TEMPO LIMITADO",
            "IN-APP EVENT" to "EVENTO NO JOGO", "PRE-ORDER" to "PRÉ-VENDA",
            "EDITORS' CHOICE" to "ESCOLHA DOS EDITORES", "FROM THE EDITORS" to "DOS EDITORES"
        ),
        "ru" to mapOf(
            "NEW GAME" to "НОВАЯ ИГРА", "COMING SOON" to "СКОРО", "FEATURED" to "ПОДБОРКА",
            "MAJOR UPDATE" to "КРУПНОЕ ОБНОВЛЕНИЕ", "NEW UPDATE" to "ОБНОВЛЕНИЕ",
            "SPECIAL EVENT" to "ОСОБОЕ СОБЫТИЕ", "LIMITED TIME" to "ОГРАНИЧЕННО",
            "IN-APP EVENT" to "СОБЫТИЕ В ИГРЕ", "PRE-ORDER" to "ПРЕДЗАКАЗ",
            "EDITORS' CHOICE" to "ВЫБОР РЕДАКЦИИ", "FROM THE EDITORS" to "ОТ РЕДАКЦИИ"
        ),
        "ja" to mapOf(
            "NEW GAME" to "新作ゲーム", "COMING SOON" to "まもなく登場", "FEATURED" to "注目",
            "MAJOR UPDATE" to "大型アップデート", "NEW UPDATE" to "新アップデート",
            "SPECIAL EVENT" to "特別イベント", "LIMITED TIME" to "期間限定",
            "IN-APP EVENT" to "ゲーム内イベント", "PRE-ORDER" to "予約注文",
            "EDITORS' CHOICE" to "エディターのおすすめ", "FROM THE EDITORS" to "エディターより"
        ),
        "ko" to mapOf(
            "NEW GAME" to "신규 게임", "COMING SOON" to "출시 예정", "FEATURED" to "추천",
            "MAJOR UPDATE" to "대규모 업데이트", "NEW UPDATE" to "새 업데이트",
            "SPECIAL EVENT" to "특별 이벤트", "LIMITED TIME" to "기간 한정",
            "IN-APP EVENT" to "인앱 이벤트", "PRE-ORDER" to "사전 주문",
            "EDITORS' CHOICE" to "에디터 추천", "FROM THE EDITORS" to "에디터 선정"
        ),
        "zh" to mapOf(
            "NEW GAME" to "新游戏", "COMING SOON" to "即将推出", "FEATURED" to "精选",
            "MAJOR UPDATE" to "重大更新", "NEW UPDATE" to "最新更新",
            "SPECIAL EVENT" to "特别活动", "LIMITED TIME" to "限时",
            "IN-APP EVENT" to "游戏内活动", "PRE-ORDER" to "预订",
            "EDITORS' CHOICE" to "编辑精选", "FROM THE EDITORS" to "编辑推荐"
        )
    )
}
