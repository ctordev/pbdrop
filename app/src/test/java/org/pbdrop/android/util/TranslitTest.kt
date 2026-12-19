package org.pbdrop.android.util

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslitTest {

    @Test
    fun transliteratesCyrillic() {
        assertEquals("Kniga.epub", Translit.asciiName("Книга.epub"))
        assertEquals("Test.txt", Translit.asciiName("Тест.txt"))
        assertEquals("Prestuplenie_i_nakazanie.fb2", Translit.asciiName("Преступление и наказание.fb2"))
    }

    @Test
    fun keepsAsciiNames() {
        assertEquals("The_Hobbit.epub", Translit.asciiName("The_Hobbit.epub"))
        assertEquals("book-1.pdf", Translit.asciiName("book-1.pdf"))
    }

    @Test
    fun fallsBackForUnsupportedScripts() {
        assertEquals("book.epub", Translit.asciiName("中文书.epub"))
    }

    @Test
    fun handlesNamesWithoutExtension() {
        assertEquals("book", Translit.asciiName("???"))
    }
}