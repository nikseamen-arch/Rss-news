package com.premiumnews.dashboard
import com.premiumnews.dashboard.network.Articles
import com.premiumnews.dashboard.domain.RssParser
import com.premiumnews.dashboard.data.*
import org.junit.Assert.*
import org.junit.Test
class ArticleTest {
    init { com.premiumnews.dashboard.domain.Xml.create = { org.kxml2.io.KXmlParser() } }
    @Test fun paragraphs(){
        val text="Длинный абзац ".repeat(20).trim()
        val html="<article><header>Шапка</header><p>Заголовок</p><p>$text</p><aside><p>Реклама</p></aside><p>Финал</p></article>"
        assertEquals(text+"\n\nФинал",Articles.extract(html,"Заголовок"))
    }
    @Test fun limits(){
        val body="строка ".repeat(1500)
        assertTrue(Articles.display(body,1).length<=5000)
        assertEquals(body,Articles.display(body,2))
    }
    @Test fun emptyPage(){ assertEquals("",Articles.extract("<nav><p>Меню</p></nav>","")) }
    @Test fun feedDepth(){
        val text="Абзац ".repeat(1100)
        val xml="""<rss xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><item><title>Статья</title><link>https://example.org/a</link><description>Анонс</description><content:encoded>$text</content:encoded></item></channel></rss>"""
        fun read(mode:Int)=RssParser().parse(RssSource("https://example.org","Источник","Мир"),xml.byteInputStream(),depth=mode).first().description
        assertEquals("Анонс",read(0))
        assertTrue(read(2).length>5000)
    }
}
