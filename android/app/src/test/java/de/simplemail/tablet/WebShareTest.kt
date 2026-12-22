package de.simplemail.tablet

import de.simplemail.tablet.logic.WebShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 1.1.4: Internetseite aus dem Browser mailen – Auswertung von Teilen, mailto und Lesezeichen (gleiches Format wie Windows 3.2.50) */
class WebShareTest {
    @Test
    fun teilenAusChrome() {
        val s = WebShare.fromSend("Wetter: Schnee im März", "https://www.tagesschau.de/a.html?x=1&y=2")!!
        assertEquals("Wetter: Schnee im März", s.subject)
        assertEquals("Wetter: Schnee im März\nhttps://www.tagesschau.de/a.html?x=1&y=2\n", s.body)
        assertEquals(emptyList<String>(), s.to)
    }

    @Test
    fun teilenMitMarkiertemText() {
        // Chrome „Markierten Text teilen“: "Zitat" + Link mit Textfragment
        val s = WebShare.fromSend("Rezept", "\"Viel Käse nehmen.\"\nhttps://koch.example/r#:~:text=Viel%20K%C3%A4se")!!
        assertEquals("Rezept\nhttps://koch.example/r#:~:text=Viel%20K%C3%A4se\n\n„Viel Käse nehmen.“\n", s.body)
    }

    @Test
    fun teilenOhneTitelUndTitelImText() {
        assertEquals("example.org", WebShare.fromSend(null, "https://example.org/seite")!!.subject)
        // Samsung-Browser: Titel + Link im Text → Titel nicht doppelt
        val s = WebShare.fromSend("Seite A", "Seite A\nhttps://a.example/")!!
        assertEquals("Seite A\nhttps://a.example/\n", s.body)
        // Text ohne Link (andere App) → als Text übernehmen
        assertEquals("Hallo Welt\n", WebShare.fromSend(null, "Hallo Welt")!!.body)
        assertNull(WebShare.fromSend(null, "  "))
    }

    @Test
    fun lesezeichen() {
        val s = WebShare.fromWebLink("simplemail://mail?url=https%3A%2F%2Fa.example%2Fx%3Fq%3D1%2B2&title=K%C3%A4se%20%26%20Co%20%2B%20mehr&text=Zeile%201%0AZeile%202")!!
        assertEquals("Käse & Co + mehr", s.subject)
        assertEquals("Käse & Co + mehr\nhttps://a.example/x?q=1+2\n\n„Zeile 1\nZeile 2“\n", s.body)
        assertEquals("a.example", WebShare.fromWebLink("simplemail://mail?url=https%3A%2F%2Fa.example%2F")!!.subject)
        for (bad in listOf("javascript%3Aalert(1)", "file%3A%2F%2F%2Fetc%2Fpasswd", "ftp%3A%2F%2Fx", ""))
            assertNull(bad, WebShare.fromWebLink("simplemail://mail?url=$bad&title=B%C3%B6se"))
        assertNull(WebShare.fromWebLink("https://a.example/"))
    }

    @Test
    fun mailto() {
        val s = WebShare.fromMailto("mailto:info@firma.example?subject=Anfrage%20M%C3%A4rz&cc=chef@firma.example&bcc=x@y.example&body=Hallo%20Team%2C%0D%0Azeile2")!!
        assertEquals(listOf("info@firma.example"), s.to)
        assertEquals(listOf("chef@firma.example", "x@y.example"), s.cc)
        assertEquals("Anfrage März", s.subject)
        assertEquals("Hallo Team,\nzeile2\n", s.body)
        assertEquals(listOf("a@b.example", "c@d.example"), WebShare.fromMailto("mailto:a@b.example,c@d.example")!!.to)
        assertNull(WebShare.fromMailto("simplemail://mail?url=x"))
    }
}
