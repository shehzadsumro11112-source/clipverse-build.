package com.clipverse.app.core.pay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Bank details of every country: right ones are taken, slips are found. */
class BanksTest {
    /** made-up accounts with the right form, one for every country with IBAN (made with the open library schwifty) */
    private val valid = (
        "AD3200042611ULVVBMZPNGVB AE050348876788628635036 AL5663598158RMJPRGSNOAUFESG6 AT904479013723514786 AZ52GTIO9LLJQ4RS3DOQ73I1QOIO BA395722340523837476 " +
        "BE11593306965048 BG86CEDE923631NXWKATYP BH94GLMALPWSZG3GWLETG2 BI2836613905273422627728200 BR43AD2JH0RD372231700735511BJ BY25GEKO36406HJO4TLV2T7EUSC3 " +
        "CH5280914VM6GEDLKWM4D CR50059455421211830769 CY8327436220ISYTIYUL4UQRRH5A CZ5682500693074614485098 DE73480400358023904659 DJ7918744764164542529901997 " +
        "DK4934038672314217 DO72BREM75307868130980368909 EE887755284824695815 EG675077385404840531971898225 ES0215517540917879224632 FI2920200181669682 " +
        "FK95NA910137250895 FO2338563575390088 FR602913302201WBJ8RHEHTT102 GE65TB1435663112223848 GI35NWXS1AFH0CAMMAQPTZT GL1524596118709445 " +
        "GR660880498L3XNIGDIAGN0LMBO GT53YSSIPDRR4LLZ0MEC3SM1NWM8 HN57WACW26082480646976548133 HR0741330064980343586 HU08595265860259264006479563 " +
        "IE21MONZ94298897977803 IL320204576343857108948 IQ07XGOF552907465015612 IS280129791402357119037980 IT95Q0883303633AKDKCVQCYV7N " +
        "JO88WBRT4778OACUCZ4A3LLYNALCS5 KW67PVEIG60LQRIZXU4NKBCE5OAXFF KZ40700W6KKSWTK2YHDX LB938763KGLWEDOQVAXWXEGLRCHB LC79BOWANVBH86NVQ3O5S0IAHSGFGNPY " +
        "LI4030290C2EL5NEFX1ZM LT335050092234466606 LU30423LOWPFKNSXYKFZ LV69LPNS2IHJAOOACHSAX LY94346693033824540929128 MC811273941709W4SYQXT2EHH62 " +
        "MD96FTDTVKNXLZDBRLCPGARF ME25555455833925841916 MK07181TNN4QDNSUL48 MN022469324330363572 MR1317520350001081611686624 MT15SBMT83793K9JIJQ4UX48IBPM37F " +
        "MU89RHGD9243267598869544000MUR NI82EZFG71689734067199770673 NL10DNIB3883739594 NO9105197258111 OM79897MA8XYPZZEIY39IBI PK54UNILXSP51DTB2IDNWGUH " +
        "PL50124043731372237920639403 PS93TSSYXWNFCNQH2HUPXIIBFUSYQ PT50009810267971312179271 QA55ZVBCE0PRTW9QCEIOHV2UNEYYL RO98SEEE2OL7SAIYDMGYEL1R " +
        "RS35375498329942370619 RU7923375243060695LPQV8JAY9OLYKKV SA8002HN3BM0PTIQH4JUD9ZL SC54OYOS68393396475950007038SCR SD5443292765324728 " +
        "SE5494664172741109600390 SI56013896538228871 SK1481302822550543547141 SM51O1337972590NRJNRRJFCTH9 SO240442935719235119423 ST11758974897787463480421 " +
        "SV60DKRV62816685060991076020 TL380566732655451312048 TN5917992635854954158012 TR970014301XJIPFLI5M28JWGT UA86302076CYX0DX05P9TR3PJGL8E " +
        "VA98896852710471061289 VG48VAPU8243313634286617 XK058328094020133250 YE64PAFC1125VDSEFMY5LPIP8D2XTJ"
    ).split(' ')
    private fun problem(c: String, account: String, code: String = "", swift: String = "", bank: String = "My Bank") = Banks.problems(BankDetails(c, "Sara Khan", bank, Banks.clean(account), Banks.clean(code), Banks.clean(swift)))

    @Test fun ibansOfAllCountries() {
        assertTrue(valid.size > 85)
        for (i in valid) {
            val c = i.take(2); assertEquals(i, emptyMap<String, String>(), problem(c, i)); assertEquals("small letters and spaces", emptyMap<String, String>(), problem(c, i.lowercase().chunked(4).joinToString(" ")))
            val at = i.length - 2; val slip = i.replaceRange(at, at + 1, if (i[at] == '5') "6" else "5"); if (slip != i) assertNotNull("one wrong character: $slip", problem(c, slip)["account"])
            assertTrue(problem(c, i.dropLast(1))["account"]!!.contains("this one has ${i.length - 1}")); assertNotNull("another country", problem(if (c == "DE") "PK" else "DE", i)["account"])
        }
        assertEquals("a French island writes FR", emptyMap<String, String>(), problem("RE", valid.first { it.startsWith("FR") })); assertEquals(emptyMap<String, String>(), problem("AX", valid.first { it.startsWith("FI") }))
    }

    @Test fun countriesWithTheirOwnNumbers() {
        assertEquals(emptyMap<String, String>(), problem("US", "000123456789", "021000021")); assertNotNull(problem("US", "000123456789", "123456789")["code"]); assertNotNull(problem("US", "12", "021000021")["account"]); assertNotNull(problem("US", "000123456789", "000000000")["code"])
        assertEquals(emptyMap<String, String>(), problem("GB", "31926819", "60-16-13")); assertNotNull(problem("GB", "3192681", "601613")["account"])
        assertEquals(emptyMap<String, String>(), problem("IN", "50100123456789", "hdfc0001234")); assertNotNull(problem("IN", "50100123456789", "HDFC1001234")["code"])
        assertEquals(emptyMap<String, String>(), problem("CA", "1234567", "00012-004")); assertEquals(emptyMap<String, String>(), problem("AU", "123456789", "062-000"))
        assertEquals("elsewhere: the number and the SWIFT code", setOf("swift"), problem("BD", "1234567890123").keys); assertEquals(emptyMap<String, String>(), problem("BD", "1234567890123", swift = "IBBLBDDH")); assertNotNull(problem("NG", "0123456789", swift = "GTBINGL")["swift"])
    }

    @Test fun pakistan() {
        val i = valid.first { it.startsWith("PK") }; assertEquals(24, i.length); assertEquals("Meezan Bank", Banks.banks("PK").first())
        assertNotNull("a bank needs the IBAN", problem("PK", "03001234567", bank = "Meezan Bank")["account"])
        for (w in listOf("Easypaisa", "JazzCash", "jazzcash ")) { assertEquals(emptyMap<String, String>(), problem("PK", "0300-1234567", bank = w)); assertEquals(emptyMap<String, String>(), problem("PK", "+92 300 1234567", bank = w)); assertEquals(emptyMap<String, String>(), problem("PK", i, bank = w)); assertNotNull(problem("PK", "0300123456", bank = w)["account"]) }
    }

    @Test fun everyCountryOfTheWorld() {
        assertTrue("${Banks.countries.size}", Banks.countries.size > 235); assertTrue(Banks.countries.containsAll(listOf("PK", "US", "XK", "AE", "BD", "ZA", "PS"))); assertFalse("AQ" in Banks.countries)
        for (c in Banks.countries) { assertTrue(c, Banks.name(c).length > 2 && Banks.fields(c).any { it.key == "account" && it.needed }); assertTrue(c, Banks.fields(c).all { it.label.isNotBlank() && it.hint.isNotBlank() }) }
        val known = Banks.countries.filter { Banks.banks(it).isNotEmpty() }; assertTrue("banks to tap for ${known.size} countries", known.size > 115); known.forEach { c -> assertEquals(c, Banks.banks(c).distinct(), Banks.banks(c)); assertTrue(Banks.banks(c).all { it.trim() == it && it.length in 2..40 }) }
        assertEquals("🇵🇰", Banks.flag("PK")); assertEquals(listOf("PK"), Banks.find("paki")); assertEquals("PK", Banks.find("pk").first()); assertTrue("AE" in Banks.find("emirates")); assertTrue(Banks.find("zzzz").isEmpty()); assertEquals(Banks.countries, Banks.find(" "))
        val l = Locale.getDefault(); try { Locale.setDefault(Locale("ur", "PK")); assertEquals("Pakistan", Banks.name("PK")) } finally { Locale.setDefault(l) }
    }

    @Test fun emptyLines() {
        assertEquals(setOf("name", "bank", "account"), Banks.problems(BankDetails("PK", " ", "", "")).keys); assertEquals(setOf("account", "code"), Banks.problems(BankDetails("US", "Sara Khan", "Chase", "")).keys); assertTrue("country" in Banks.problems(BankDetails("ZZ", "Sara Khan", "x1", "1234")).keys)
        assertNotNull("numbers are no name", Banks.problems(BankDetails("PK", "12345", "HBL", ""))["name"]); assertEquals("Meezan Bank ····4321, Pakistan", BankDetails("PK", "Sara", "Meezan Bank", "PK00MEZN0000000087654321").short)
        assertNull(problem("DE", valid.first { it.startsWith("DE") }, swift = "")["swift"]); assertNotNull("a wrong SWIFT code is found also where it is not needed", problem("DE", valid.first { it.startsWith("DE") }, swift = "ABC")["swift"])
    }
}
