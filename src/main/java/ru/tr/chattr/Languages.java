package ru.tr.chattr;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Все языки Google Translate: код, название по-русски и по-английски, самоназвание. */
public final class Languages {
    public record Lang(String code, String ru, String nativeName, String en) {
        /** Название на языке интерфейса мода. */
        public String name() { return Config.L(en, ru); }
        public String label() { return name() + " — " + nativeName + " (" + code + ")"; }
        boolean matches(String q) {
            String s = q.toLowerCase(Locale.ROOT).trim();
            return s.isEmpty() || ru.toLowerCase(Locale.ROOT).contains(s) || en.toLowerCase(Locale.ROOT).contains(s)
                    || nativeName.toLowerCase(Locale.ROOT).contains(s) || code.toLowerCase(Locale.ROOT).startsWith(s);
        }
    }

    private static final Map<String, Lang> BY_CODE = new LinkedHashMap<>();
    /** Популярные — сверху списка. */
    private static final List<String> TOP = List.of("ru", "en", "uk", "kk", "be", "de", "fr", "es", "pt", "it", "pl",
            "tr", "zh-CN", "ja", "ko");

    private static final Map<String, String> EN = new LinkedHashMap<>();
    static {
        String s = "af=Afrikaans;sq=Albanian;am=Amharic;ar=Arabic;hy=Armenian;as=Assamese;ay=Aymara;az=Azerbaijani;bm=Bambara;"
                + "eu=Basque;be=Belarusian;bn=Bengali;bho=Bhojpuri;bs=Bosnian;bg=Bulgarian;ca=Catalan;ceb=Cebuano;ny=Chichewa;"
                + "zh-CN=Chinese (Simplified);zh-TW=Chinese (Traditional);co=Corsican;hr=Croatian;cs=Czech;da=Danish;dv=Dhivehi;"
                + "doi=Dogri;nl=Dutch;en=English;eo=Esperanto;et=Estonian;ee=Ewe;tl=Filipino;fi=Finnish;fr=French;fy=Frisian;"
                + "gl=Galician;ka=Georgian;de=German;el=Greek;gn=Guarani;gu=Gujarati;ht=Haitian Creole;ha=Hausa;haw=Hawaiian;"
                + "iw=Hebrew;hi=Hindi;hmn=Hmong;hu=Hungarian;is=Icelandic;ig=Igbo;ilo=Ilocano;id=Indonesian;ga=Irish;it=Italian;"
                + "ja=Japanese;jw=Javanese;kn=Kannada;kk=Kazakh;km=Khmer;rw=Kinyarwanda;gom=Konkani;ko=Korean;kri=Krio;"
                + "ku=Kurdish (Kurmanji);ckb=Kurdish (Sorani);ky=Kyrgyz;lo=Lao;la=Latin;lv=Latvian;ln=Lingala;lt=Lithuanian;"
                + "lg=Luganda;lb=Luxembourgish;mk=Macedonian;mai=Maithili;mg=Malagasy;ms=Malay;ml=Malayalam;mt=Maltese;mi=Maori;"
                + "mr=Marathi;mni-Mtei=Meiteilon (Manipuri);lus=Mizo;mn=Mongolian;my=Myanmar (Burmese);ne=Nepali;no=Norwegian;"
                + "or=Odia (Oriya);om=Oromo;ps=Pashto;fa=Persian;pl=Polish;pt=Portuguese;pa=Punjabi;qu=Quechua;ro=Romanian;"
                + "ru=Russian;sm=Samoan;sa=Sanskrit;gd=Scots Gaelic;nso=Sepedi;sr=Serbian;st=Sesotho;sn=Shona;sd=Sindhi;"
                + "si=Sinhala;sk=Slovak;sl=Slovenian;so=Somali;es=Spanish;su=Sundanese;sw=Swahili;sv=Swedish;tg=Tajik;ta=Tamil;"
                + "tt=Tatar;te=Telugu;th=Thai;ti=Tigrinya;ts=Tsonga;tr=Turkish;tk=Turkmen;ak=Twi;uk=Ukrainian;ur=Urdu;ug=Uyghur;"
                + "uz=Uzbek;vi=Vietnamese;cy=Welsh;xh=Xhosa;yi=Yiddish;yo=Yoruba;zu=Zulu";
        for (String kv : s.split(";")) { int i = kv.indexOf('='); EN.put(kv.substring(0, i), kv.substring(i + 1)); }
    }

    private static void add(String code, String ru, String nat) {
        BY_CODE.put(code, new Lang(code, ru, nat, EN.getOrDefault(code, nat)));
    }

    static {
        add("af", "Африкаанс", "Afrikaans"); add("sq", "Албанский", "Shqip"); add("am", "Амхарский", "አማርኛ");
        add("ar", "Арабский", "العربية"); add("hy", "Армянский", "Հայերեն"); add("as", "Ассамский", "অসমীয়া");
        add("ay", "Аймара", "Aymar aru"); add("az", "Азербайджанский", "Azərbaycan"); add("bm", "Бамбара", "Bamanankan");
        add("eu", "Баскский", "Euskara"); add("be", "Белорусский", "Беларуская"); add("bn", "Бенгальский", "বাংলা");
        add("bho", "Бходжпури", "भोजपुरी"); add("bs", "Боснийский", "Bosanski"); add("bg", "Болгарский", "Български");
        add("ca", "Каталанский", "Català"); add("ceb", "Себуанский", "Cebuano"); add("ny", "Чева", "Chichewa");
        add("zh-CN", "Китайский (упрощ.)", "简体中文"); add("zh-TW", "Китайский (традиц.)", "繁體中文");
        add("co", "Корсиканский", "Corsu"); add("hr", "Хорватский", "Hrvatski"); add("cs", "Чешский", "Čeština");
        add("da", "Датский", "Dansk"); add("dv", "Мальдивский", "ދިވެހި"); add("doi", "Догри", "डोगरी");
        add("nl", "Нидерландский", "Nederlands"); add("en", "Английский", "English"); add("eo", "Эсперанто", "Esperanto");
        add("et", "Эстонский", "Eesti"); add("ee", "Эве", "Eʋegbe"); add("tl", "Филиппинский", "Filipino");
        add("fi", "Финский", "Suomi"); add("fr", "Французский", "Français"); add("fy", "Фризский", "Frysk");
        add("gl", "Галисийский", "Galego"); add("ka", "Грузинский", "ქართული"); add("de", "Немецкий", "Deutsch");
        add("el", "Греческий", "Ελληνικά"); add("gn", "Гуарани", "Avañe'ẽ"); add("gu", "Гуджарати", "ગુજરાતી");
        add("ht", "Гаитянский креольский", "Kreyòl ayisyen"); add("ha", "Хауса", "Hausa"); add("haw", "Гавайский", "ʻŌlelo Hawaiʻi");
        add("iw", "Иврит", "עברית"); add("hi", "Хинди", "हिन्दी"); add("hmn", "Хмонг", "Hmoob");
        add("hu", "Венгерский", "Magyar"); add("is", "Исландский", "Íslenska"); add("ig", "Игбо", "Igbo");
        add("ilo", "Илоканский", "Ilokano"); add("id", "Индонезийский", "Bahasa Indonesia"); add("ga", "Ирландский", "Gaeilge");
        add("it", "Итальянский", "Italiano"); add("ja", "Японский", "日本語"); add("jw", "Яванский", "Basa Jawa");
        add("kn", "Каннада", "ಕನ್ನಡ"); add("kk", "Казахский", "Қазақ тілі"); add("km", "Кхмерский", "ខ្មែរ");
        add("rw", "Киньяруанда", "Kinyarwanda"); add("gom", "Конкани", "कोंकणी"); add("ko", "Корейский", "한국어");
        add("kri", "Крио", "Krio"); add("ku", "Курдский (курманджи)", "Kurdî"); add("ckb", "Курдский (сорани)", "کوردی");
        add("ky", "Киргизский", "Кыргызча"); add("lo", "Лаосский", "ລາວ"); add("la", "Латынь", "Latina");
        add("lv", "Латышский", "Latviešu"); add("ln", "Лингала", "Lingála"); add("lt", "Литовский", "Lietuvių");
        add("lg", "Луганда", "Luganda"); add("lb", "Люксембургский", "Lëtzebuergesch"); add("mk", "Македонский", "Македонски");
        add("mai", "Майтхили", "मैथिली"); add("mg", "Малагасийский", "Malagasy"); add("ms", "Малайский", "Bahasa Melayu");
        add("ml", "Малаялам", "മലയാളം"); add("mt", "Мальтийский", "Malti"); add("mi", "Маори", "Māori");
        add("mr", "Маратхи", "मराठी"); add("mni-Mtei", "Манипури", "ꯃꯤꯇꯩꯂꯣꯟ"); add("lus", "Мизо", "Mizo ṭawng");
        add("mn", "Монгольский", "Монгол"); add("my", "Бирманский", "မြန်မာ"); add("ne", "Непальский", "नेपाली");
        add("no", "Норвежский", "Norsk"); add("or", "Ория", "ଓଡ଼ିଆ"); add("om", "Оромо", "Afaan Oromoo");
        add("ps", "Пушту", "پښتو"); add("fa", "Персидский", "فارسی"); add("pl", "Польский", "Polski");
        add("pt", "Португальский", "Português"); add("pa", "Панджаби", "ਪੰਜਾਬੀ"); add("qu", "Кечуа", "Runa Simi");
        add("ro", "Румынский", "Română"); add("ru", "Русский", "Русский"); add("sm", "Самоанский", "Gagana Samoa");
        add("sa", "Санскрит", "संस्कृतम्"); add("gd", "Шотландский гэльский", "Gàidhlig"); add("nso", "Сепеди", "Sepedi");
        add("sr", "Сербский", "Српски"); add("st", "Сесото", "Sesotho"); add("sn", "Шона", "chiShona");
        add("sd", "Синдхи", "سنڌي"); add("si", "Сингальский", "සිංහල"); add("sk", "Словацкий", "Slovenčina");
        add("sl", "Словенский", "Slovenščina"); add("so", "Сомали", "Soomaali"); add("es", "Испанский", "Español");
        add("su", "Сунданский", "Basa Sunda"); add("sw", "Суахили", "Kiswahili"); add("sv", "Шведский", "Svenska");
        add("tg", "Таджикский", "Тоҷикӣ"); add("ta", "Тамильский", "தமிழ்"); add("tt", "Татарский", "Татар");
        add("te", "Телугу", "తెలుగు"); add("th", "Тайский", "ไทย"); add("ti", "Тигринья", "ትግርኛ");
        add("ts", "Тсонга", "Xitsonga"); add("tr", "Турецкий", "Türkçe"); add("tk", "Туркменский", "Türkmençe");
        add("ak", "Тви", "Twi"); add("uk", "Украинский", "Українська"); add("ur", "Урду", "اردو");
        add("ug", "Уйгурский", "ئۇيغۇرچە"); add("uz", "Узбекский", "Oʻzbek"); add("vi", "Вьетнамский", "Tiếng Việt");
        add("cy", "Валлийский", "Cymraeg"); add("xh", "Коса", "isiXhosa"); add("yi", "Идиш", "ייִדיש");
        add("yo", "Йоруба", "Yorùbá"); add("zu", "Зулу", "isiZulu");
    }

    private Languages() {}

    /** Популярные сверху, остальные — по алфавиту на языке интерфейса. */
    public static List<Lang> all() {
        List<Lang> rest = new ArrayList<>();
        for (Lang l : BY_CODE.values()) if (!TOP.contains(l.code)) rest.add(l);
        rest.sort((a, b) -> a.name().compareTo(b.name()));
        List<Lang> all = new ArrayList<>();
        for (String c : TOP) all.add(BY_CODE.get(c));
        all.addAll(rest);
        return Collections.unmodifiableList(all);
    }

    /** Принимает и «he», «zh», «ZH-cn» и т.п. — возвращает канонический код или null. */
    public static String normalize(String code) {
        if (code == null) return null;
        String c = code.trim();
        switch (c.toLowerCase(Locale.ROOT)) {
            case "he": return "iw";
            case "jv": return "jw";
            case "zh": case "zh-cn": case "zh-hans": return "zh-CN";
            case "zh-tw": case "zh-hant": return "zh-TW";
            case "nb": case "nn": return "no";
            case "fil": return "tl";
            default: break;
        }
        for (String k : BY_CODE.keySet()) if (k.equalsIgnoreCase(c)) return k;
        return null;
    }

    public static Lang get(String code) {
        String n = normalize(code);
        return n == null ? new Lang(code, code, code, code) : BY_CODE.get(n);
    }

    public static String shortTag(String code) {
        String n = normalize(code);
        if (n == null) return code.toUpperCase(Locale.ROOT);
        return switch (n) { case "zh-CN" -> "ZH"; case "zh-TW" -> "ZH-TW"; case "iw" -> "HE"; case "mni-Mtei" -> "MNI"; default -> n.toUpperCase(Locale.ROOT); };
    }

    /** Совпадают ли коды с точностью до синонимов (he/iw, zh/zh-CN...). */
    public static boolean same(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) return false;
        String na = normalize(a), nb = normalize(b);
        if (na != null && nb != null) {
            if (na.equals(nb)) return true;
            // «zh» от детектора совпадает с любым китайским
            return na.startsWith("zh") && nb.startsWith("zh") && (a.equalsIgnoreCase("zh") || b.equalsIgnoreCase("zh"));
        }
        return a.equalsIgnoreCase(b);
    }

    // ------------- быстрая локальная проверка «текст уже на этом языке» (без сети) -------------

    /**
     * true, если текст точно уже на языке target и переводить его не нужно.
     * Проверяем только по письменности, когда она однозначна, иначе — false (решит переводчик).
     */
    public static boolean clearlyIn(String text, String target) {
        String t = normalize(target);
        if (t == null) return false;
        int letters = 0, hit = 0;
        Character.UnicodeScript want = scriptOf(t);
        if (want == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (!Character.isLetter(cp)) continue;
            letters++;
            Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
            if (sc == want || (want == Character.UnicodeScript.HAN && (sc == Character.UnicodeScript.HIRAGANA || sc == Character.UnicodeScript.KATAKANA) && t.equals("ja")))
                hit++;
        }
        if (letters == 0 || hit < letters * 0.8) return false;
        if (want == Character.UnicodeScript.CYRILLIC) {
            // кириллица у многих языков: отличаем по характерным буквам
            String low = text.toLowerCase(Locale.ROOT);
            boolean ukr = low.matches("(?s).*[іїєґ].*"), bel = low.contains("ў"), kaz = low.matches("(?s).*[әғқңөұүһі].*");
            boolean srbMk = low.matches("(?s).*[јљњћђџѓќѕ].*");
            return switch (t) {
                case "ru" -> !ukr && !bel && !kaz && !srbMk;
                case "uk" -> ukr;
                case "be" -> bel;
                case "kk" -> kaz;
                default -> false;
            };
        }
        if (want == Character.UnicodeScript.HAN) return t.equals("ja") ? text.codePoints().anyMatch(c ->
                Character.UnicodeScript.of(c) == Character.UnicodeScript.HIRAGANA || Character.UnicodeScript.of(c) == Character.UnicodeScript.KATAKANA)
                : false; // китайский упрощённый/традиционный локально не различаем
        if (want == Character.UnicodeScript.ARABIC) return false; // арабский/персидский/урду — одна письменность
        return true; // уникальная письменность: корейский, греческий, тайский, армянский, грузинский, иврит...
    }

    private static Character.UnicodeScript scriptOf(String code) {
        return switch (code) {
            case "ru", "uk", "be", "kk", "bg", "sr", "mk", "ky", "tg", "tt", "mn" -> Character.UnicodeScript.CYRILLIC;
            case "ko" -> Character.UnicodeScript.HANGUL;
            case "ja", "zh-CN", "zh-TW" -> Character.UnicodeScript.HAN;
            case "el" -> Character.UnicodeScript.GREEK;
            case "th" -> Character.UnicodeScript.THAI;
            case "hy" -> Character.UnicodeScript.ARMENIAN;
            case "ka" -> Character.UnicodeScript.GEORGIAN;
            case "iw", "yi" -> Character.UnicodeScript.HEBREW;
            case "ar", "fa", "ur" -> Character.UnicodeScript.ARABIC;
            default -> null;
        };
    }

    /** Есть ли в тексте вообще буквы (иначе — «123», «:)», ссылки — не переводим). */
    public static boolean hasLetters(String s) {
        return s.codePoints().anyMatch(Character::isLetter);
    }
}
