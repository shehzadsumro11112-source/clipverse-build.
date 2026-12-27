package com.clipverse.app.core.pay

import java.util.Locale

/** Where the money of a creator goes. [code] = the bank's number in some countries (routing number, sort code, IFSC ...). */
data class BankDetails(val country: String, val name: String, val bank: String, val account: String, val code: String = "", val swift: String = "") {
    /** "Meezan Bank ····1234, Pakistan": enough to know it again */
    val short: String get() = "$bank ····${account.takeLast(4)}, ${Banks.name(country)}"
}

/** One line of the form. [check] gets the cleaned text and answers what is wrong with it, or null. */
class PayField(val key: String, val label: String, val hint: String, val digits: Boolean, val needed: Boolean, val max: Int, val check: (String) -> String?)

/**
 * Bank accounts of every country: IBAN where the country has it (lengths from the SWIFT IBAN registry), the own numbers in the USA, the United Kingdom,
 * India, Canada and Australia, and account number with SWIFT code everywhere else. Every bank of a country works; the names are only suggestions.
 */
object Banks {
    private val IBAN: Map<String, Int> = ("AD24 AE23 AL28 AT20 AX18 AZ28 BA20 BE16 BG22 BH22 BI27 BL27 BR29 BY28 CH21 CR22 CY28 CZ24 DE22 DJ27 DK18 DO28 EE20 EG29 ES24 FI18 FK18 FO18 FR27 GE22 GF27 GI23 GL18 GP27 " +
        "GR27 GT28 HN28 HR21 HU28 IE22 IL23 IQ23 IS26 IT27 JO30 KW30 KZ20 LB28 LC32 LI21 LT20 LU20 LV21 LY25 MC27 MD24 ME22 MF27 MK19 MN20 MQ27 MR27 MT31 MU30 NC27 NI28 NL18 NO15 OM23 PF27 PK24 PL28 PM27 PS29 PT25 " +
        "QA29 RE27 RO24 RS22 RU33 SA24 SC31 SD18 SE24 SI19 SK24 SM27 SO23 ST25 SV28 TL23 TN24 TR26 UA29 VA22 VG24 WF27 XK20 YE30 YT27").split(' ').associate { it.take(2) to it.drop(2).toInt() }
    /** these places write the IBAN of another country */
    private fun prefixes(c: String): Set<String> = when (c) { "AX" -> setOf("FI"); "BL", "GF", "GP", "MF", "MQ", "NC", "PF", "PM", "RE", "WF", "YT" -> setOf("FR", c); else -> setOf(c) }
    /** nobody has a bank there */
    private val EMPTY = setOf("AQ", "BV", "GS", "HM", "TF", "UM")

    fun name(code: String): String = if (code == "XK") "Kosovo" else Locale("", code).getDisplayCountry(Locale.ENGLISH).ifBlank { code }
    fun flag(code: String): String = if (code.length == 2 && code.all { it in 'A'..'Z' }) code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("") else "🏳️"
    /** all countries, by name */
    val countries: List<String> by lazy { (Locale.getISOCountries().filter { it !in EMPTY } + "XK").distinct().sortedBy { name(it) } }
    fun find(words: String): List<String> { val q = words.trim(); return if (q.isEmpty()) countries else countries.filter { name(it).startsWith(q, true) } + countries.filter { !name(it).startsWith(q, true) && (name(it).contains(q, true) || it.equals(q, true)) } }

    /** what people type: spaces, dashes and small letters do not matter */
    fun clean(s: String): String = s.uppercase(Locale.US).filter { it in 'A'..'Z' || it in '0'..'9' }

    fun ibanFits(s: String): Boolean {
        if (s.length < 15 || !s.take(2).all { it in 'A'..'Z' } || !s.drop(2).take(2).all { it.isDigit() }) return false
        var r = 0; for (c in s.drop(4) + s.take(4)) { val v = if (c.isDigit()) c - '0' else c - 'A' + 10; r = (if (v > 9) r * 100 + v else r * 10 + v) % 97 }; return r == 1
    }
    fun routingFits(s: String): Boolean = s.length == 9 && s.all { it.isDigit() } && s.any { it != '0' } && s.mapIndexed { i, c -> (c - '0') * intArrayOf(3, 7, 1)[i % 3] }.sum() % 10 == 0
    fun swiftFits(s: String): Boolean = Regex("^[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?$").matches(s)

    private fun swift(needed: Boolean) = PayField("swift", "SWIFT / BIC code" + if (needed) "" else " (if you know it)", "8 or 11 characters", false, needed, 11) { if (swiftFits(it)) null else "A SWIFT code has 8 or 11 letters and numbers. Your bank can tell you." }
    private fun number(label: String, hint: String, from: Int, to: Int, what: String) = PayField(if (label == "Account number") "account" else "code", label, hint, true, true, to) { if (it.length in from..to && it.all(Char::isDigit)) null else what }

    private fun ibanProblem(country: String, s: String): String? {
        val n = IBAN.getValue(country); val p = prefixes(country)
        return when {
            s.take(2) !in p -> "An IBAN of ${name(country)} starts with ${p.first()}."
            s.length != n -> "An IBAN of ${name(country)} has $n characters, this one has ${s.length}."
            !ibanFits(s) -> "This IBAN is not right. Please look at every number again."
            else -> null
        }
    }
    /** accounts in Pakistan that belong to a mobile number; not all of them show an IBAN */
    private val WALLETS = setOf("easypaisa", "jazzcash")

    /** the lines of the form for this country (and bank), without the name and the bank */
    fun fields(country: String, bank: String = ""): List<PayField> = when (country) {
        "US", "PR", "GU", "VI", "AS", "MP" -> listOf(
            PayField("code", "Routing number", "9 numbers (ABA)", true, true, 9) { if (routingFits(it)) null else "This routing number is not right. It has 9 numbers." },
            number("Account number", "4 to 17 numbers", 4, 17, "An account number has 4 to 17 numbers."), swift(false))
        "GB", "GG", "JE", "IM" -> listOf(number("Sort code", "6 numbers", 6, 6, "A sort code has 6 numbers."), number("Account number", "8 numbers", 8, 8, "An account number has 8 numbers."))
        "IN" -> listOf(PayField("code", "IFSC code", "11 characters, like HDFC0001234", false, true, 11) { if (Regex("^[A-Z]{4}0[A-Z0-9]{6}$").matches(it)) null else "An IFSC code has 4 letters, a zero and 6 more characters." },
            number("Account number", "9 to 18 numbers", 9, 18, "An account number has 9 to 18 numbers."), swift(false))
        "CA" -> listOf(number("Transit and institution number", "5 + 3 numbers", 8, 8, "First the transit number (5 numbers), then the institution number (3 numbers)."), number("Account number", "5 to 12 numbers", 5, 12, "An account number has 5 to 12 numbers."), swift(false))
        "AU" -> listOf(number("BSB", "6 numbers", 6, 6, "A BSB has 6 numbers."), number("Account number", "5 to 10 numbers", 5, 10, "An account number has 5 to 10 numbers."), swift(false))
        else -> IBAN[country]?.let { n ->
            if (country == "PK" && bank.trim().lowercase(Locale.US) in WALLETS) listOf(PayField("account", "${bank.trim()} number or IBAN", "Like 03001234567", false, true, n) { s ->
                if (s.startsWith("PK")) ibanProblem(country, s) else if (Regex("^(0|92|0092)3[0-9]{9}$").matches(s)) null else "Write the mobile number of the account, like 03001234567, or its IBAN."
            }) else listOf(PayField("account", "IBAN", "$n characters, starts with ${prefixes(country).first()}", false, true, n) { ibanProblem(country, it) }, swift(false))
        } ?: listOf(PayField("account", "Account number", "As your bank writes it", false, true, 34) { if (it.length in 4..34 && it.any(Char::isDigit)) null else "Please write your whole account number." }, swift(true))
    }

    /** what is wrong with these details, line by line; empty = all fine */
    fun problems(d: BankDetails): Map<String, String> = buildMap {
        if (d.name.trim().length < 3 || d.name.none { it.isLetter() }) put("name", "Please write the name on the bank account.")
        if (d.bank.trim().length < 2) put("bank", "Please write the name of your bank.")
        if (d.country !in countries) put("country", "Please choose your country.")
        for (f in fields(d.country, d.bank)) { val v = when (f.key) { "account" -> d.account; "code" -> d.code; else -> d.swift }; if (v.isEmpty()) { if (f.needed) put(f.key, "This is needed.") } else f.check(v)?.let { put(f.key, it) } }
    }

    /** well-known banks to tap; any other name can be typed */
    fun banks(country: String): List<String> = KNOWN[country].orEmpty()
    private val KNOWN: Map<String, List<String>> by lazy {
        """
        PK=Meezan Bank|HBL|UBL|MCB Bank|Allied Bank|Bank Alfalah|Faysal Bank|National Bank of Pakistan|Easypaisa|JazzCash
        IN=State Bank of India|HDFC Bank|ICICI Bank|Axis Bank|Punjab National Bank
        BD=Islami Bank Bangladesh|Dutch-Bangla Bank|BRAC Bank|Sonali Bank
        LK=Bank of Ceylon|Commercial Bank of Ceylon|People's Bank|Sampath Bank
        NP=Nabil Bank|NIC Asia Bank
        AF=Azizi Bank|Afghanistan International Bank
        MV=Bank of Maldives
        BT=Bank of Bhutan
        AE=Emirates NBD|First Abu Dhabi Bank|ADCB|Dubai Islamic Bank|Mashreq
        SA=Al Rajhi Bank|Saudi National Bank|Riyad Bank|Alinma Bank
        QA=QNB|Commercial Bank of Qatar|Doha Bank
        KW=National Bank of Kuwait|Kuwait Finance House
        BH=National Bank of Bahrain|Bank of Bahrain and Kuwait
        OM=Bank Muscat|National Bank of Oman
        JO=Arab Bank|Housing Bank
        LB=Bank Audi|BLOM Bank
        PS=Bank of Palestine
        IQ=Rafidain Bank|Rasheed Bank
        EG=National Bank of Egypt|Banque Misr|CIB
        TR=Ziraat Bankası|İş Bankası|Garanti BBVA|Akbank|Yapı Kredi
        IL=Bank Hapoalim|Bank Leumi
        MA=Attijariwafa Bank|Banque Populaire|Bank of Africa
        DZ=Banque Nationale d'Algérie|Crédit Populaire d'Algérie
        TN=BIAT|STB
        LY=Jumhouria Bank
        SD=Bank of Khartoum
        NG=Access Bank|GTBank|Zenith Bank|UBA|First Bank
        GH=GCB Bank|Ecobank
        KE=Equity Bank|KCB Bank|Co-operative Bank
        TZ=CRDB Bank|NMB Bank
        UG=Stanbic Bank|Centenary Bank
        ET=Commercial Bank of Ethiopia|Dashen Bank|Awash Bank
        RW=Bank of Kigali
        ZA=Standard Bank|FNB|Absa|Capitec|Nedbank
        ZM=Zanaco
        ZW=CBZ Bank
        CM=Afriland First Bank
        SN=CBAO|Ecobank
        CI=Ecobank|NSIA Banque
        MU=MCB|SBM Bank
        US=Chase|Bank of America|Wells Fargo|Citibank|Capital One
        CA=RBC|TD|Scotiabank|BMO|CIBC
        MX=BBVA México|Banorte|Santander|Banamex
        BR=Itaú|Bradesco|Banco do Brasil|Caixa|Nubank
        AR=Banco Nación|Banco Galicia|Santander
        CO=Bancolombia|Davivienda|Banco de Bogotá
        CL=Banco de Chile|BancoEstado|Santander
        PE=BCP|BBVA|Interbank
        EC=Banco Pichincha|Banco Guayaquil
        VE=Banesco|Banco de Venezuela
        UY=BROU
        PY=Banco Continental
        BO=Banco Unión
        DO=Banreservas|Banco Popular Dominicano
        GT=Banco Industrial|Banrural
        CR=Banco Nacional|Banco de Costa Rica
        PA=Banco General|Banistmo
        SV=Banco Agrícola
        HN=Banco Atlántida|Ficohsa
        NI=Banpro|Lafise
        JM=NCB|Scotiabank
        TT=Republic Bank
        GB=Barclays|HSBC|Lloyds Bank|NatWest|Santander|Monzo
        IE=AIB|Bank of Ireland|PTSB
        FR=BNP Paribas|Crédit Agricole|Société Générale|La Banque Postale
        DE=Sparkasse|Deutsche Bank|Commerzbank|DKB|N26
        ES=Santander|BBVA|CaixaBank|Banco Sabadell
        IT=Intesa Sanpaolo|UniCredit|BancoPosta|Banco BPM
        PT=Caixa Geral de Depósitos|Millennium bcp|Novo Banco
        NL=ING|Rabobank|ABN AMRO
        BE=KBC|BNP Paribas Fortis|Belfius|ING
        LU=Spuerkeess|BIL
        CH=UBS|PostFinance|Raiffeisen|Zürcher Kantonalbank
        AT=Erste Bank|Raiffeisen|Bank Austria|BAWAG
        SE=Swedbank|SEB|Handelsbanken|Nordea
        NO=DNB|SpareBank 1|Nordea
        DK=Danske Bank|Nordea|Jyske Bank
        FI=OP|Nordea|Danske Bank
        IS=Landsbankinn|Íslandsbanki|Arion Bank
        PL=PKO Bank Polski|Bank Pekao|mBank|ING Bank Śląski
        CZ=Česká spořitelna|ČSOB|Komerční banka
        SK=Slovenská sporiteľňa|VÚB|Tatra banka
        HU=OTP Bank|K&H Bank|MBH Bank
        RO=Banca Transilvania|BCR|BRD
        BG=DSK Bank|UniCredit Bulbank|UBB
        GR=National Bank of Greece|Piraeus Bank|Alpha Bank|Eurobank
        CY=Bank of Cyprus|Eurobank
        MT=Bank of Valletta|HSBC
        HR=Zagrebačka banka|PBZ|Erste Bank
        SI=NLB|OTP banka
        RS=Banca Intesa|OTP banka|NLB Komercijalna banka
        BA=UniCredit Bank|Raiffeisen Bank
        MK=Komercijalna Banka|Stopanska Banka
        AL=Raiffeisen Bank|BKT
        XK=ProCredit Bank|Raiffeisen Bank
        ME=CKB
        EE=Swedbank|SEB|LHV
        LV=Swedbank|SEB|Citadele
        LT=Swedbank|SEB|Luminor
        UA=PrivatBank|monobank|Oschadbank
        MD=maib|Moldindconbank
        BY=Belarusbank
        GE=Bank of Georgia|TBC Bank
        AM=Ameriabank|Ardshinbank
        AZ=Kapital Bank|ABB
        KZ=Kaspi Bank|Halyk Bank
        UZ=NBU|Kapitalbank
        MN=Khan Bank|Golomt Bank|TDB
        CN=ICBC|China Construction Bank|Bank of China|Agricultural Bank of China
        HK=HSBC|Hang Seng Bank|Bank of China (Hong Kong)
        TW=CTBC Bank|Cathay United Bank|E.SUN Bank
        JP=MUFG Bank|SMBC|Mizuho Bank|Japan Post Bank
        KR=KB Kookmin Bank|Shinhan Bank|Hana Bank|Woori Bank
        ID=BCA|Bank Mandiri|BRI|BNI
        MY=Maybank|CIMB Bank|Public Bank|RHB Bank
        SG=DBS|OCBC|UOB
        PH=BDO|BPI|Metrobank|Landbank
        TH=Bangkok Bank|Kasikornbank|SCB|Krungthai Bank
        VN=Vietcombank|BIDV|VietinBank|Techcombank
        KH=ABA Bank|ACLEDA Bank
        LA=BCEL
        MM=KBZ Bank|AYA Bank
        BN=Baiduri Bank|BIBD
        AU=CommBank|Westpac|ANZ|NAB
        NZ=ANZ|ASB|BNZ|Westpac|Kiwibank
        FJ=BSP
        PG=BSP
        """.trimIndent().lines().filter { '=' in it }.associate { it.substringBefore('=').trim() to it.substringAfter('=').split('|') }
    }
}
