/*
 * Copyright (c) 2024-2025 Andreas Rudolph <andy@openindex.de>.
 * Copyright (c) 2025-2026 Mustangproject contributors (Quba-Viewer).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.openindex.zugferd.manager.utils

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class InvoiceLineDeliveryTest {
    private fun line(
        id: String,
        reason: String?,
        delivery: String = "",
    ) = """
        <ram:IncludedSupplyChainTradeLineItem>
          <ram:AssociatedDocumentLineDocument>
            <ram:LineID>$id</ram:LineID>
            ${reason?.let { "<ram:LineStatusReasonCode>$it</ram:LineStatusReasonCode>" }.orEmpty()}
          </ram:AssociatedDocumentLineDocument>
          <ram:SpecifiedTradeProduct><ram:Name>Item $id</ram:Name></ram:SpecifiedTradeProduct>
          <ram:SpecifiedLineTradeDelivery>$delivery</ram:SpecifiedLineTradeDelivery>
        </ram:IncludedSupplyChainTradeLineItem>
    """.trimIndent()

    private fun actualDate(date: String) = """
        <ram:ActualDeliverySupplyChainEvent>
          <ram:OccurrenceDateTime><udt:DateTimeString format="102">$date</udt:DateTimeString></ram:OccurrenceDateTime>
        </ram:ActualDeliverySupplyChainEvent>
    """.trimIndent()

    private fun note(number: String, date: String? = null) = """
        <ram:DeliveryNoteReferencedDocument>
          <ram:IssuerAssignedID>$number</ram:IssuerAssignedID>
          ${date?.let { "<ram:FormattedIssueDateTime><qdt:DateTimeString format=\"102\">$it</qdt:DateTimeString></ram:FormattedIssueDateTime>" }.orEmpty()}
        </ram:DeliveryNoteReferencedDocument>
    """.trimIndent()

    private val invoice = """
        <rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
          xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
          xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100"
          xmlns:qdt="urn:un:unece:uncefact:data:standard:QualifiedDataType:100">
          <rsm:ExchangedDocumentContext><ram:GuidelineSpecifiedDocumentContextParameter><ram:ID>urn:factur-x.eu:1p0:extended</ram:ID></ram:GuidelineSpecifiedDocumentContextParameter></rsm:ExchangedDocumentContext>
          <rsm:ExchangedDocument><ram:ID>TEST</ram:ID><ram:TypeCode>380</ram:TypeCode><ram:IssueDateTime><udt:DateTimeString format="102">20261222</udt:DateTimeString></ram:IssueDateTime></rsm:ExchangedDocument>
          <rsm:SupplyChainTradeTransaction>
            ${line("1", "DETAIL", actualDate("20261201") + note("LS-001&amp;A", "20261130"))}
            ${line("2", "DETAIL", note("LS-002"))}
            ${line("3", "DETAIL", actualDate("20261203"))}
            ${line("4", "DETAIL")}
            ${line("5", "GROUP", actualDate("20261205") + note("GROUP-LS"))}
            ${line("6", null, note("LS-006"))}
            <ram:ApplicableHeaderTradeDelivery>${actualDate("20261222")}${note("HEADER-LS")}</ram:ApplicableHeaderTradeDelivery>
          </rsm:SupplyChainTradeTransaction>
        </rsm:CrossIndustryInvoice>
    """.trimIndent()

    private fun render(language: Language): Document {
        val raw = assertNotNull(InvoiceHtmlRenderer.render(invoice.toByteArray(), language))
        val source = InvoiceSource(false, invoice, null, emptyList(), "test.xml", 0, 0)
        return Jsoup.parse(postProcessInvoiceHtml(raw, source))
    }

    private fun values(doc: Document, row: Int): Map<String, String> =
        doc.select("tr.line")[row].select(".delivery-detail").associate {
            val term = it.selectFirst("span.bt")!!.text()
            val value = it.clone().apply { select("span").remove() }.text()
            term to value
        }

    @Test
    fun detailDeliveryInformationIsVisibleAndBelongsToCorrectLine() {
        val doc = render(Language.DE)
        assertEquals(6, doc.select("tr.line").size)
        assertEquals(mapOf("BT-X-85" to "01.12.2026", "BT-X-92" to "LS-001&A", "BT-X-94" to "30.11.2026"), values(doc, 0))
        assertEquals(mapOf("BT-X-92" to "LS-002"), values(doc, 1))
        assertEquals(mapOf("BT-X-85" to "03.12.2026"), values(doc, 2))
        assertTrue(values(doc, 3).isEmpty())
        assertTrue(values(doc, 4).isEmpty())
        assertEquals(mapOf("BT-X-92" to "LS-006"), values(doc, 5))
        // Original expandable details remain available.
        assertEquals(3, doc.select("tr.line")[0].select("details.ldet .bt").count { it.text() in values(doc, 0).keys })
    }

    @Test
    fun labelsAndDatesFollowVisualizationLanguage() {
        val cases = listOf(
            Triple(Language.DE, "Lieferscheinnummer", "01.12.2026"),
            Triple(Language.EN, "Delivery note number", "2026-12-01"),
            Triple(Language.FR, "Numéro du bon de livraison", "01/12/2026"),
        )
        for ((language, label, date) in cases) {
            val doc = render(language)
            assertEquals(date, values(doc, 0)["BT-X-85"])
            assertTrue(doc.select("tr.line")[0].select(".delivery-detail span.k").any { it.text().startsWith(label) })
        }
    }

    @Test
    fun unrelatedVisualizationIsUnchanged() {
        val source = InvoiceSource(false, null, null, emptyList(), "test.xml", 0, 0)
        val html = "<html><body><div class='f'><span class='k'><span class='bt'>BT-X-92</span></span><span class='v'>HEADER</span></div></body></html>"
        val doc = Jsoup.parse(postProcessInvoiceHtml(html, source))
        assertTrue(doc.select(".delivery-detail").isEmpty())
    }
}
