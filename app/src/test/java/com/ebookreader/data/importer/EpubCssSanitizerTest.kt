package com.ebookreader.data.importer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubCssSanitizerTest {

    @Test
    fun fixBodyBackgroundImageCss_fixesLiHeVolumeOpenerBodyHeadAndIsIdempotent() {
        val mainCss = """
            h1.head{
            width:1em;
            font-family: "方正小标宋_GBK","DK-XIAOBIAOSONG";
            margin:45% 11% auto auto;
            font-size:1.8em;
            line-height:180%;
            }
            body.head{
                background-size: cover;
                background-image: url(../Images/people.jpg);
                background-repeat: no-repeat;
                background-position: bottom left;
            }
            body p {
                background-image: url(../Images/icon.png);
            }
            .body-box {
                background-image: url(../Images/card.png);
            }
        """.trimIndent()

        val fixed = EpubCssSanitizer.fixBodyBackgroundImageCss(mainCss)

        assertTrue("body.head must receive min-height: 100%", fixed.contains("min-height: 100%;"))
        assertTrue("body.head must establish BFC to stop h1.head margin-top collapse", fixed.contains("display: flow-root;"))
        assertTrue("body.head must set box-sizing: border-box", fixed.contains("box-sizing: border-box;"))
        assertTrue(
            "Scroll mode fallback must target body.head",
            fixed.contains(""":root[style*="readium-scroll-on"] body.head { min-height: 100vh; }"""),
        )
        assertFalse("Descendant selector 'body p' must NOT be treated as body subject", fixed.contains("readium-scroll-on\"] body p"))
        assertFalse("Class '.body-box' must NOT be treated as body subject", fixed.contains(".body-box { min-height"))

        // Idempotency check
        assertEquals(fixed, EpubCssSanitizer.fixBodyBackgroundImageCss(fixed))
    }

    @Test
    fun fixBodyBackgroundImageCss_skipsWhenAuthorAlreadySpecifiedHeight() {
        val css = """
            body.cover {
                background: url(../Images/bg.jpg) no-repeat center / cover;
                min-height: 100vh;
            }
        """.trimIndent()

        assertEquals(css, EpubCssSanitizer.fixBodyBackgroundImageCss(css))
    }

    @Test
    fun fixInlineBodyBackgroundHtml_fixesBothInlineStyleTagAndBodyStyleAttribute() {
        val htmlWithStyle = """
            <?xml version="1.0" encoding="utf-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <head>
            <style>body.opener { background: url(../Images/bg.jpg) no-repeat; }</style>
            </head>
            <body class="opener"><h1>卷一</h1></body>
            </html>
        """.trimIndent()

        val fixedStyle = EpubCssSanitizer.fixInlineBodyBackgroundHtml(htmlWithStyle)
        assertTrue(fixedStyle.contains("min-height: 100%;"))
        assertTrue(fixedStyle.contains("display: flow-root;"))
        assertEquals(fixedStyle, EpubCssSanitizer.fixInlineBodyBackgroundHtml(fixedStyle))

        val htmlWithInlineBody = """
            <?xml version="1.0" encoding="utf-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <head><title>Cover</title></head>
            <body style="background-image: url(../Images/cover.jpg); background-size: cover;"><br/></body>
            </html>
        """.trimIndent()

        val fixedInline = EpubCssSanitizer.fixInlineBodyBackgroundHtml(htmlWithInlineBody)
        assertTrue(fixedInline.contains("min-height:100%;display:flow-root;box-sizing:border-box"))
        assertTrue(fixedInline.contains(""":root[style*="readium-scroll-on"] body{min-height:100vh}"""))
        assertEquals(fixedInline, EpubCssSanitizer.fixInlineBodyBackgroundHtml(fixedInline))
    }
}
