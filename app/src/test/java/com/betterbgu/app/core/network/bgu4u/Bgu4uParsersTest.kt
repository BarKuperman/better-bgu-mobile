package com.betterbgu.app.core.network.bgu4u

import com.betterbgu.app.core.network.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Bgu4uParsersTest {

    @Test
    fun parseApexFormTokens_decodesHexHtmlEntitiesAndDataForChecksum() {
        val html = """
            <html>
            <head><base href="/apex/" /></head>
            <body>
            <form id="wwvFlowForm" action="wwv_flow.accept" method="post">
              <input type="hidden" id="pFlowId" name="p_flow_id" value="1004" />
              <input type="hidden" id="pFlowStepId" name="p_flow_step_id" value="101" />
              <input type="hidden" id="pInstance" name="p_instance" value="9988776655" />
              <input type="hidden" id="pPageSubmissionId" name="p_page_submission_id" value="11223344" />
              <input type="hidden" id="pReloadOnSubmit" name="p_reload_on_submit" value="A" />
              <input type="hidden" id="pSalt" value="salt123" />
              <input type="hidden" id="pPageFormRegionChecksums" value="&#x5B;&#x5D;" />
              <input type="hidden" id="pPageItemsRowVersion" value="" />
              <input type="hidden" id="pPageItemsProtected" value="ABC&#x2F;DEF" />
              <input type="hidden" name="P0_LANG" value="he" />
              <input type="hidden" name="P101_PATH" value="" />
              <input type="hidden" data-for="P101_PATH" value="CK1&#x2F;CK2" />
              <input type="text" id="P101_X1" name="P101_X1" value="" />
              <input type="password" id="P101_X2" name="P101_X2" value="" />
              <input type="text" id="P101_X3" name="P101_X3" value="" />
            </form>
            </body>
            </html>
        """.trimIndent()

        val tokens = Bgu4uParsers.parseApexFormTokens(html)
        assertNotNull(tokens)
        tokens!!
        assertEquals("1004", tokens.flowId)
        assertEquals("101", tokens.stepId)
        assertEquals("A", tokens.reloadOnSubmit)
        assertEquals("[]", tokens.formRegionChecksumsRaw)
        assertEquals("ABC/DEF", tokens.protectedItems)

        val pJson = Bgu4uParsers.buildApexSubmitJson(
            tokens = tokens,
            itemOverrides = mapOf(
                "P101_X1" to "user1",
                "P101_X2" to "pass1",
                "P101_X3" to "123456789",
            ),
        )
        assertTrue(pJson.contains("\"protected\":\"ABC/DEF\""))
        assertTrue(pJson.contains("\"ck\":\"CK1/CK2\""))
        assertFalse(pJson.contains("&#x2F;"))
        assertTrue(pJson.contains("\"formRegionChecksums\":[]"))
    }

    @Test
    fun extractKioskSidebarLinks_andPKey_handlesJsonUnicodeEscapes() {
        val kioskHtml = """
            <script>
            var menu = [
              {"link":"\u002Fapex\u002F10g\u002Fr\u002Ff_kiosk1009\u002F22?p0_lang=he\u0026session=12345\u0026cs=AAA111"},
              {"link":"\u002Fapex\u002F10g\u002Fr\u002Ff_kiosk1009\u002F16?p0_lang=he\u0026session=12345\u0026cs=BBB222"}
            ];
            </script>
        """.trimIndent()
        val links = Bgu4uParsers.extractKioskSidebarLinks(kioskHtml)
        assertEquals("/apex/10g/r/f_kiosk1009/22?p0_lang=he&session=12345&cs=AAA111", links.page22Href)
        assertEquals("/apex/10g/r/f_kiosk1009/16?p0_lang=he&session=12345&cs=BBB222", links.page16Href)

        val page22Script = """
            window.open('https://reports4u22.bgu.ac.il/GeneratePDF.php?server=aristo4stu419c/report=SCRR016w/p_key=0123456789ABCDEF0123456789ABCDEF/p_year=2026')
        """.trimIndent()
        assertEquals("0123456789ABCDEF0123456789ABCDEF", Bgu4uParsers.extractPKey(page22Script))
    }

    @Test
    fun parsePage22ExamRows_extractsDaEventExamIdsAndSkipsEmptyAnchors() {
        val html = """
            <div id="my_published_grades">
              <table class="t-Report-report">
                <tbody>
                  <tr>
                    <td>1(א')</td>
                    <td>01/02/2026</td>
                    <td>84.5</td>
                    <td>88</td>
                    <td><a href="javascript:${'$'}.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;1000001&#x27;,1]]);">התפלגות ציוני בחינה/עבודה</a></td>
                    <td><a href="javascript:${'$'}.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;1000001&#x27;,2]]);">התפלגות ציונים סופיים</a></td>
                    <td><a href="javascript:alert('בונוס תרגילים');">הערה</a></td>
                  </tr>
                  <tr>
                    <td>2(ב')</td>
                    <td>25/02/2026</td>
                    <td></td>
                    <td></td>
                    <td><a href="javascript:${'$'}.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;1000002&#x27;,1]]);"></a></td>
                    <td><a href="javascript:${'$'}.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;1000002&#x27;,2]]);">התפלגות ציונים סופיים</a></td>
                    <td><a href="javascript:alert('');"></a></td>
                  </tr>
                </tbody>
              </table>
            </div>
        """.trimIndent()

        val rows = Bgu4uParsers.parsePage22ExamRows(html)
        assertEquals(2, rows.size)

        assertEquals(1, rows[0].moedNumber)
        assertEquals("01/02/2026", rows[0].examDate)
        assertEquals(84.5, rows[0].examGrade!!, 0.001)
        assertEquals(88.0, rows[0].finalGrade!!, 0.001)
        assertEquals("1000001", rows[0].examDistributionId)
        assertEquals("1000001", rows[0].finalDistributionId)
        assertEquals("בונוס תרגילים", rows[0].lecturerNote)

        assertEquals(2, rows[1].moedNumber)
        assertNull(rows[1].examDistributionId)
        assertEquals("1000002", rows[1].finalDistributionId)
        assertNull(rows[1].lecturerNote)
    }

    @Test
    fun parsePage35HtmlAndChartJson_zeroFillsMissingBuckets() {
        val html = """
            <span id="P35_COURSE_DETAILS">101.1.2031-קורס לדוגמה (מועד 1)</span>
            <span id="P35_EXAM_DATE">01/02/2026</span>
            <span id="P35_SYSDATE">01/03/2026</span>
            <span id="P35_AVG_1">78.50</span>
            <span id="P35_STD_1">12.40</span>
            <input type="hidden" id="pSalt" value="SALT_VAL" />
            <script>
              apex.widget.jetChart("R999602730319569417",{"ajaxIdentifier":"UkVHSU9O\u002FTOKEN123"});
            </script>
        """.trimIndent()

        val meta = Bgu4uParsers.parsePage35Html(html, type = 1)
        assertEquals(78.50, meta.mean!!, 0.001)
        assertEquals(12.40, meta.stdDev!!, 0.001)
        assertEquals("UkVHSU9O/TOKEN123", meta.chartAjaxIdentifier)

        val jetJson = """
            {
              "series": [{
                "name": "התפלגות ציונים",
                "items": [
                  {"id":"1","value":12,"name":"0-55"},
                  {"id":"2","value":18,"name":"70-74"},
                  {"id":"3","value":10,"name":"94<"}
                ]
              }]
            }
        """.trimIndent()

        val dist = Bgu4uParsers.parsePage35ChartJson(jetJson, pageMeta = meta)
        assertNotNull(dist)
        dist!!
        assertEquals(10, dist.buckets.size)
        assertEquals(40, dist.totalExaminees)
        assertEquals(12, dist.buckets[0].count)
        assertEquals(0, dist.buckets[1].count) // 56-59 omitted -> zero-filled
        assertEquals(18, dist.buckets[4].count) // 70-74
        assertEquals(10, dist.buckets[9].count) // 94<
    }

    @Test
    fun parsePage35Html_extractsPositionalAndLongDistanceRegionAjaxIdentifier() {
        val bigOptions = "\"padding\":\"" + "x".repeat(3000) + "\""
        val positionalHtml = """
            <span id="P35_AVG_1">74.00</span>
            <input type="hidden" id="pSalt" value="SALT202" />
            <script>
              apex.widget.jetChart.init("R999602730319569417", 500, {$bigOptions}, "UkVHSU9OIFRZUEV-OTk5NjAyNzMwMzE5NTY5NDE3\u002FSIG_ABC_123");
            </script>
        """.trimIndent()
        val parsedPositional = Bgu4uParsers.parsePage35Html(positionalHtml, type = 1)
        assertEquals(
            "UkVHSU9OIFRZUEV-OTk5NjAyNzMwMzE5NTY5NDE3/SIG_ABC_123",
            parsedPositional.chartAjaxIdentifier,
        )

        val longKeyedHtml = """
            <script>
              apex.widget.jetChart.init("R999602730319569417", {$bigOptions, "ajaxIdentifier":"CUSTOM\u002FTOKEN999"});
            </script>
        """.trimIndent()
        val parsedLongKeyed = Bgu4uParsers.parsePage35Html(longKeyedHtml, type = 1)
        assertEquals("CUSTOM/TOKEN999", parsedLongKeyed.chartAjaxIdentifier)
    }

    @Test
    fun parsePage22ExamRows_preservesHiddenDistributionIdWhenColumn5TextEmpty() {
        val html = """
            <div id="my_published_grades">
              <table>
                <tbody>
                  <tr>
                    <td>1(א')</td>
                    <td>01/02/2026</td>
                    <td>80</td>
                    <td>85</td>
                    <td><a href="javascript:$.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;2543586&#x27;,1]]);"></a></td>
                    <td><a href="javascript:$.event.trigger(&#x27;DAEvent&#x27;, [[&#x27;2543586&#x27;,2]]);">התפלגות סופי</a></td>
                    <td></td>
                  </tr>
                </tbody>
              </table>
            </div>
        """.trimIndent()

        val rows = Bgu4uParsers.parsePage22ExamRows(html)
        assertEquals(1, rows.size)
        assertNull(rows[0].examDistributionId)
        assertEquals("2543586", rows[0].finalDistributionId)
        assertEquals("2543586", rows[0].hiddenDistributionId)
    }

    @Test
    fun classifySittingLabel_distinguishesMidtermsFromMoedsAndSupportsMoedCD() {
        val m1 = Bgu4uParsers.classifySittingLabel("בוחן 1")
        assertEquals(Bgu4uSittingType.MIDTERM, m1.type)
        assertNull(m1.moedNumber)
        assertEquals(1, m1.midtermNumber)
        assertEquals("בוחן 1", m1.displayLabelHe)

        val m2 = Bgu4uParsers.classifySittingLabel("בוחן 2")
        assertEquals(Bgu4uSittingType.MIDTERM, m2.type)
        assertNull(m2.moedNumber)
        assertEquals(2, m2.midtermNumber)

        // Page 22 renders internal sitting codes like "11(בוחן 1)" / "12(בוחן 2)"
        val p22Mid1 = Bgu4uParsers.classifySittingLabel("11(בוחן 1)")
        assertEquals(Bgu4uSittingType.MIDTERM, p22Mid1.type)
        assertNull(p22Mid1.moedNumber)
        assertEquals(1, p22Mid1.midtermNumber)
        assertEquals("בוחן 1", p22Mid1.displayLabelHe)

        val p22Mid2 = Bgu4uParsers.classifySittingLabel("12(בוחן 2)")
        assertEquals(Bgu4uSittingType.MIDTERM, p22Mid2.type)
        assertEquals(2, p22Mid2.midtermNumber)
        assertEquals("בוחן 2", p22Mid2.displayLabelHe)

        val p22CodeOnly = Bgu4uParsers.classifySittingLabel("11(בוחן)")
        assertEquals(Bgu4uSittingType.MIDTERM, p22CodeOnly.type)
        assertEquals(1, p22CodeOnly.midtermNumber)
        assertEquals("בוחן 1", p22CodeOnly.displayLabelHe)

        val mid = Bgu4uParsers.classifySittingLabel("בוחן אמצע")
        assertEquals(Bgu4uSittingType.MIDTERM, mid.type)
        assertNull(mid.moedNumber)
        assertEquals("בוחן אמצע", mid.displayLabelHe)

        assertEquals(Bgu4uSittingType.MOED_A, Bgu4uParsers.classifySittingLabel("1(א')").type)
        assertEquals(Bgu4uSittingType.MOED_A, Bgu4uParsers.classifySittingLabel("א'").type)
        assertEquals(Bgu4uSittingType.MOED_B, Bgu4uParsers.classifySittingLabel("2(ב')").type)
        assertEquals(Bgu4uSittingType.MOED_B, Bgu4uParsers.classifySittingLabel("ב'").type)
        assertEquals(Bgu4uSittingType.MOED_C, Bgu4uParsers.classifySittingLabel("3(ג')").type)
        assertEquals(Bgu4uSittingType.MOED_C, Bgu4uParsers.classifySittingLabel("מיוחד").type)
        assertEquals(Bgu4uSittingType.MOED_D, Bgu4uParsers.classifySittingLabel("4(ד')").type)
        assertEquals(Bgu4uSittingType.MOED_D, Bgu4uParsers.classifySittingLabel("ד'").type)
    }

    @Test
    fun logRedactor_scrubsBgu4uTokensCookiesAndCredentials() {
        val raw = "GET GeneratePDF.php?p_key=0123456789ABCDEF0123456789ABCDEF&session=99887766&cs=XYZ123456 " +
            "Cookie: BGU_SC=secret_sc; BIGipServerp_bgu4u22=pool123; TS010fd5f8=wafcookie123 " +
            """{"n":"P101_X2","v":"mySecretPass","salt":"somesalt","protected":"prot/val"}"""
        val redacted = LogRedactor.redact(raw, maxLength = 2000)

        assertFalse(redacted.contains("0123456789ABCDEF"))
        assertFalse(redacted.contains("99887766"))
        assertFalse(redacted.contains("XYZ123456"))
        assertFalse(redacted.contains("secret_sc"))
        assertFalse(redacted.contains("wafcookie123"))
        assertFalse(redacted.contains("mySecretPass"))
        assertFalse(redacted.contains("somesalt"))
        assertFalse(redacted.contains("prot/val"))
    }
}
