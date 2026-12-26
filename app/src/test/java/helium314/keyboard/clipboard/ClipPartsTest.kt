// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import helium314.keyboard.clipboard.ClipPart.Kind.CODE
import helium314.keyboard.clipboard.ClipPart.Kind.EMAIL
import helium314.keyboard.clipboard.ClipPart.Kind.IBAN
import helium314.keyboard.clipboard.ClipPart.Kind.LINK
import helium314.keyboard.clipboard.ClipPart.Kind.PHONE
import kotlin.test.Test
import kotlin.test.assertEquals

class ClipPartsTest {

    private fun parts(text: String) = findClipParts(text).map { it.kind to it.text }
    private fun one(kind: ClipPart.Kind, part: String, text: String) = assertEquals(listOf(kind to part), parts(text))
    private fun none(text: String) = assertEquals(emptyList(), parts(text), text)

    // codes

    @Test fun `a number next to the word for code is a code`() {
        one(CODE, "482913", "Váš ověřovací kód je 482913.")
        one(CODE, "4821", "Kod pro prihlaseni: 4821")
        one(CODE, "123456", "G-123456 is your Google verification code.")
        one(CODE, "7391", "PIN 7391 k vyzvednutí")
        one(CODE, "A1B2C3", "Your code: A1B2C3")
    }

    @Test fun `a word written with separate marks is still that word`() = one(CODE, "4821", "ko\u0301d 4821")

    @Test fun `the number nearest to the word wins`() =
        one(CODE, "771200", "Objednávka 20261 čeká, kód 771200, platí do 2027")

    @Test fun `without the word a number is not a code`() {
        none("Sejdeme se v roce 2026")
        none("Objednávka 4829137 byla odeslána")
        none("over 2000 people in a pinta bar")
    }

    @Test fun `a word far away does not make a code`() =
        none("Kód budovy najdete na recepci, kde vám také předají klíče. Celkem přišlo 4821 lidí")

    @Test fun `prices, dates and times are not codes`() {
        none("Slevový kód ušetří 1500 Kč")
        none("Kód platí do 26.12.2026")
        none("Kód platí do 2026-12-26")
        none("kód platí 10min")
    }

    // IBAN

    @Test fun `an IBAN with right check digits is found, and given without spaces`() {
        one(IBAN, "CZ6508000000192000145399", "Plaťte na CZ65 0800 0000 1920 0014 5399 do pátku")
        one(IBAN, "DE89370400440532013000", "Konto: DE89370400440532013000, danke")
        one(IBAN, "CZ6508000000192000145399", "UCET CZ65 0800 0000 1920 0014 5399 DEKUJEME")
    }

    @Test fun `a broken IBAN is not offered as anything`() {
        none("Plaťte na CZ66 0800 0000 1920 0014 5399 do pátku") // wrong check digits
        none("Plaťte na CZ65 0800 0000 1920 0014 539 do pátku") // too short
        none("Plaťte na CZ65080000001920001453991 do pátku") // too long
        none("Plaťte na XX65 0800 0000 1920 0014 5399 do pátku") // no such country
    }

    @Test fun `digits of an IBAN are neither a code nor a phone`() =
        one(IBAN, "CZ6508000000192000145399", "Kód platby, CZ65 0800 0000 1920 0014 5399")

    // links and addresses

    @Test fun `a link ends before the punctuation around it`() {
        one(LINK, "https://example.com/a?b=1", "Viz https://example.com/a?b=1.")
        one(LINK, "www.example.cz", "(www.example.cz)")
        one(LINK, "https://cs.wikipedia.org/wiki/Praha_(jm\u00e9no)", "Čti https://cs.wikipedia.org/wiki/Praha_(jm\u00e9no), díky")
        none("https:// nic")
    }

    @Test fun `numbers and addresses inside a link are part of the link`() =
        one(LINK, "https://example.com/kod/482913?m=a@b.cz", "kód: https://example.com/kod/482913?m=a@b.cz")

    @Test fun `an e-mail address is found without the full stop`() {
        one(EMAIL, "jan.novak+x@firma.co.uk", "Napiš na jan.novak+x@firma.co.uk.")
        none("jan@firma a @novak")
    }

    // phones

    @Test fun `phone numbers`() {
        one(PHONE, "+420 777 123 456", "Volej +420 777 123 456 večer")
        one(PHONE, "00420777123456", "Volej 00420777123456")
        one(PHONE, "777 123 456", "Volej 777 123 456.")
    }

    @Test fun `other long numbers are not phones`() {
        none("Faktura 777123456 je splatná")
        none("Cena 777 123 456 Kč")
        none("Celkem 1 777 123 456 lidí")
        none("Celkem 777 123 456 789 lidí")
    }

    // the clip as a whole

    @Test fun `a clip that is the part itself needs no button`() {
        none(" https://example.com ")
        none("CZ65 0800 0000 1920 0014 5399")
        none("+420 777 123 456")
    }

    @Test fun `at most three, one of a kind, in a fixed order`() = assertEquals(
        listOf(CODE to "4821", IBAN to "DE89370400440532013000", LINK to "www.a.cz"),
        parts("+420 777 123 456 x@a.cz www.a.cz www.b.cz DE89370400440532013000 kód 4821"))

    @Test fun `only the start of a long clip is read, and nothing cut off is offered`() {
        none("a ".repeat(600) + "www.example.cz")
        none("a ".repeat(495) + "www.example.cz/cesta a dál")
    }
}
