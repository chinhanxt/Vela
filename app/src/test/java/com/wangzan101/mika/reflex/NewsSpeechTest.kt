package com.wangzan101.mika.reflex

import org.junit.Assert.assertEquals
import org.junit.Test

class NewsSpeechTest {
    @Test fun onlyTheArticleItselfIsRead() = assertEquals(
        "Mưa lớn ở Huế.\nNước đang rút & đường đã thông.",
        NewsSpeech.body("""<p>Quảng cáo</p><p class="description">Mưa lớn ở <b>Huế</b>.</p><p class="Normal">Nước đang rút &amp; đường đã thông.</p><p class="Normal"> </p><p class="Normal" style="text-align:right;"><strong>An Bình</strong></p>"""),
    )

    @Test fun everyHeadlineKeepsItsLink() = assertEquals(
        listOf(Article("Tin một", "https://vnexpress.net/tin-mot-1.html"), Article("Tin hai", "https://vnexpress.net/tin-hai-2.html")),
        NewsSpeech.articles("""<rss><channel><title>VnExpress</title><item><title>Tin một</title><link>https://vnexpress.net/tin-mot-1.html</link></item><item><title><![CDATA[Tin hai]]></title><link>https://vnexpress.net/tin-hai-2.html</link></item></channel></rss>"""),
    )
}
