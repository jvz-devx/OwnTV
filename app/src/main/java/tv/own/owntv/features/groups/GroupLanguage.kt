package tv.own.owntv.features.groups

import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Which language a provider's group is for, read from its name: "NL| SPORT HD", "[NL] Films", "Films (NL)",
 * a flag, "Nederland", or a name in Arabic, Greek or Cyrillic letters. Null when the name does not say.
 *
 * A code is a language ("nl", lower case) or, where a country has no one language of its own or this list
 * does not know it, a country ("BE", upper case); see [label]. Countries that share a language are one
 * code, so "UK|" and "US|" are both English. Providers also sell parts of the world as one: Africa and Asia by
 * their number in the region standard, and the countries of the former Yugoslavia as "EXYU".
 */
internal object GroupLanguage {

    // One line per code: the code; the prefixes providers write; words in a name that say the same.
    private const val TABLE = """
nl;NL NLD DUT HOL;nederland nederlands nederlandse netherlands dutch holland vlaams vlaamse vlaanderen flemish
en;EN UK GB US USA ENG CA CAN AU AUS IE IRL NZ;english engels engelse british britain usa american america australia canada ireland
de;DE GER DEU AT AUT;deutsch deutsche deutschland german germany duits duitse duitsland austria osterreich
fr;FR FRA FRE;france francais francaise french frans franse frankrijk
es;ES ESP SPA MX MEX LATAM LAT CO CL PE;espana espanol spain spanish spaans spanje latino latinos mexico
pt;PT POR BR BRA;portugal portugues portuguese brasil brazil
it;IT ITA;italia italiano italian italy italiaans italie
ar;AR ARA ARB SA KSA AE UAE EG EGY MA MAR DZ DZA TN TUN LB LBN SY SYR IQ IRQ JO KW QA BH OM YE LY SD PS;arab arabic arabe arabisch arabische arabia maroc morocco egypt algerie algeria tunisie tunisia iraq lebanon syria
tr;TR TUR;turk turkiye turkey turkish turks turkse turkije
pl;PL POL;polska polski polskie polish poland pools poolse polen
ru;RU RUS;russia russian russisch
uk;UA UKR;ukraine ukrainian
ro;RO ROU ROM MD;romania romanian roemeens
bg;BG BUL BGR;bulgaria bulgarian
el;GR GRE EL ELL;greece greek grieks
sq;AL ALB SQ KS XK;albania albanian shqip kosovo
sr;RS SRB SR;serbia serbian srbija
hr;HR CRO HRV;croatia croatian hrvatska
bs;BA BIH BS;bosnia bosnian bosna
mk;MK MKD;macedonia macedonian
sl;SI SLO SVN SL;slovenia slovenian
cs;CZ CZE CS;czech cesko
sk;SK SVK;slovakia slovak
hu;HU HUN;hungary hungarian magyar
sv;SE SWE SV;sweden swedish sverige zweeds
da;DK DEN DNK DA;denmark danish danmark deens
no;NO NOR;norway norwegian norge noors
fi;FI FIN;finland finnish suomi
is;IS ISL;iceland icelandic
et;EE EST ET;estonia estonian
lv;LV LAV;latvia latvian
lt;LT LIT;lithuania lithuanian
he;IL ISR HE;israel israeli hebrew
fa;IR IRN FA;iran iranian persian farsi
ku;KU KUR KRD;kurdish kurdistan kurd koerdisch
hy;AM ARM HY;armenia armenian
ka;GE GEO KA;georgian
az;AZ AZE;azerbaijan
ur;PK PAK UR;pakistan pakistani urdu
hi;IN IND HI;india indian hindi
zh;CN CHN ZH TW HK;china chinese taiwan
ja;JP JPN JA;japan japanese
ko;KR KOR KO;korea korean
th;TH THA;thailand thai
vi;VN VIE VI;vietnam vietnamese
id;ID IDN;indonesia indonesian
so;SO SOM;somalia somali
BE;BE BEL;belgie belgique belgium belgian belgisch belgische
CH;CH SUI CHE;schweiz suisse switzerland swiss zwitserland
AF;AF AFG;afghanistan afghan
EXYU;EXYU YU;exyu
002;AFR;africa african afrique afrika
142;ASIA;asia asian azie
"""

    // Prefixes that are safe to read without a separator after them ("NL SPORT", "Films NL"). The rest are
    // words somewhere: "IT", "NO", "DE", "IN".
    private const val BARE = "NL NLD UK USA US GER FR FRA ESP PT POR ITA TR TUR PL POL RO GR BG HU CZ DK SWE AR ENG"

    private val byCode = HashMap<String, String>()
    private val byWord = HashMap<String, String>()
    private val bare = BARE.split(' ').toSet()

    // "TV" is a country to ISO and a label to everybody else.
    private val isoCountries: Set<String> = Locale.getISOCountries().toSet() - "TV"

    init {
        TABLE.trim().lines().forEach { line ->
            val (code, prefixes, words) = line.split(';')
            prefixes.split(' ').forEach { byCode[it] = code }
            words.split(' ').forEach { byWord[it] = code }
        }
    }

    // The first capitals of the name and what follows them.
    private val leading = Regex("""^[^\p{L}\p{N}]*([A-Z]{2,5})(\s*[|:┃│¦/\])}»•★✪]|\s+[-–—~]|[-–—]\s|\s|$)""")
    private val bracketed = Regex("""[\[({|┃]\s*([A-Z]{2,5})\s*[\])}|┃]""")
    private val trailing = Regex("""[\s|\-]([A-Z]{2,5})\s*$""")
    private val exYu = Regex("""\bEX[- ]YU\b""")
    private val marks = Regex("""\p{Mn}+""")
    private val notLetters = Regex("""[^\p{L}]+""")

    // A rail is rebuilt on every change to it, with the same few hundred names each time.
    private val seen = ConcurrentHashMap<String, String>()

    fun of(name: String): String? = ofWritten(exYu.replace(name, EXYU))

    private fun ofWritten(name: String): String? {
        seen[name]?.let { return it.ifEmpty { null } }
        if (seen.size > MAX_SEEN) seen.clear()
        return detect(name).also { seen[name] = it.orEmpty() }
    }

    private fun detect(name: String): String? {
        flag(name)?.let { return fromCountry(it) }
        leading.find(name)?.let { m ->
            val code = m.groupValues[1]
            if (m.groupValues[2].isNotBlank()) fromCountry(code)?.let { return it }
            else if (code in bare) return byCode[code]
        }
        bracketed.findAll(name).firstNotNullOfOrNull { byCode[it.groupValues[1]] }?.let { return it }
        trailing.find(name)?.groupValues?.get(1)?.takeIf { it in bare }?.let { return byCode[it] }
        notLetters.split(marks.replace(Normalizer.normalize(name, Normalizer.Form.NFD), "").lowercase(Locale.ROOT))
            .firstNotNullOfOrNull { byWord[it] }?.let { return it }
        return byScript(name)
    }

    private fun fromCountry(code: String): String? = byCode[code] ?: code.takeIf { it in isoCountries }

    /** The country of the first flag emoji in [name]: two regional indicator letters. */
    private fun flag(name: String): String? {
        var i = 0
        var first: Char? = null
        while (i < name.length) {
            val cp = name.codePointAt(i)
            i += Character.charCount(cp)
            val letter = if (cp in REGIONAL_A..REGIONAL_A + 25) 'A' + (cp - REGIONAL_A) else null
            if (letter != null && first != null) return "$first$letter"
            first = letter
        }
        return null
    }

    private fun byScript(name: String): String? {
        val scripts = name.filter { it.isLetter() && it.code > LATIN_END }
        return scripts.firstNotNullOfOrNull { c ->
            when (Character.UnicodeBlock.of(c) ?: return@firstNotNullOfOrNull null) {
                Character.UnicodeBlock.ARABIC -> if (scripts.any { it in PERSIAN_LETTERS }) "fa" else "ar"
                Character.UnicodeBlock.CYRILLIC -> if (scripts.any { it in UKRAINIAN_LETTERS }) "uk" else "ru"
                Character.UnicodeBlock.GREEK -> "el"
                Character.UnicodeBlock.HEBREW -> "he"
                Character.UnicodeBlock.HANGUL_SYLLABLES -> "ko"
                Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> "ja"
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> "zh"
                Character.UnicodeBlock.THAI -> "th"
                Character.UnicodeBlock.DEVANAGARI -> "hi"
                Character.UnicodeBlock.ARMENIAN -> "hy"
                Character.UnicodeBlock.GEORGIAN -> "ka"
                else -> null
            }
        }
    }

    /** What to call [code] on screen, in the app's language: "Dutch", "Belgium". */
    fun label(code: String, locale: Locale): String {
        if (code == EXYU) return "Ex-Yu"
        val name = if (!code.first().isLowerCase()) Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
        else Locale.forLanguageTag(code).getDisplayLanguage(locale)
        return name.ifEmpty { code }.replaceFirstChar { it.titlecase(locale) }
    }

    /** How many of [names] each language has, most first; names that do not say are left out. */
    fun count(names: List<String>): List<Pair<String, Int>> =
        names.mapNotNull(::of).groupingBy { it }.eachCount().toList()
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })

    private const val EXYU = "EXYU"
    private const val MAX_SEEN = 8_000
    private const val REGIONAL_A = 0x1F1E6
    private const val LATIN_END = 0x024F
    private const val PERSIAN_LETTERS = "پچژگ"
    private const val UKRAINIAN_LETTERS = "іїєґІЇЄҐ"
}
