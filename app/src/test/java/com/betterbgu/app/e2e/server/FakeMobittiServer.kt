package com.betterbgu.app.e2e.server

import com.betterbgu.app.e2e.fixtures.BguFixtures
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

data class RecordedMobittiCall(
    val method: String,
    val path: String,
    val cookieHeader: String?,
    val originHeader: String?,
    val body: String,
)

/**
 * Stateful local [MockWebServer] simulating BGU's MyBGU / Mobitti backend
 * (`RashimAppSrv` XML login + `MobittiController/1.0/mobitti/getExamsList` & `getClientMessages`).
 */
class FakeMobittiServer {

    private val server = MockWebServer()
    val recordedCalls = CopyOnWriteArrayList<RecordedMobittiCall>()

    @Volatile
    var validUsername: String = BguFixtures.DEFAULT_USERNAME

    @Volatile
    var validPassword: String = BguFixtures.DEFAULT_PASSWORD

    @Volatile
    var offline: Boolean = false

    @Volatile
    var examsJsonOverride: String? = null

    @Volatile
    var messagesJsonOverride: String? = null

    private val tokenCounter = AtomicInteger(1)
    private val activeTokens = CopyOnWriteArrayList<String>()

    val baseUrl: String
        get() = server.url("/").toString().trimEnd('/')

    fun start() {
        server.dispatcher = dispatcher
        server.start()
    }

    fun shutdown() {
        runCatching { server.shutdown() }
    }

    fun expireAllTokens() {
        activeTokens.clear()
    }

    private val dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val method = request.method.orEmpty()
            val body = request.body.readUtf8()
            recordedCalls += RecordedMobittiCall(
                method = method,
                path = path,
                cookieHeader = request.getHeader("Cookie"),
                originHeader = request.getHeader("Origin"),
                body = body,
            )

            if (offline) {
                return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
            }

            return when (path) {
                "/servlet/RashimAppSrv" -> handleLogin(body)
                "/servlet/MobittiController/1.0/mobitti/getExamsList" -> handleExamsList(body)
                "/servlet/MobittiController/1.0/mobitti/getClientMessages" -> handleClientMessages(body)
                else -> MockResponse().setResponseCode(404).setBody("""{"status":{"errorCode":"404"}}""")
            }
        }
    }

    private fun handleLogin(rawBody: String): MockResponse {
        val decoded = runCatching { URLDecoder.decode(rawBody, "UTF-8") }.getOrDefault(rawBody)
        val hasValidClub = decoded.contains("<club>56</club>")
        if (!hasValidClub) {
            return xmlResponse(
                """
                <?xml version="1.0" encoding="utf-8" ?>
                <app><result><ret_code>212</ret_code><text>לקוח לא קיים</text></result></app>
                """.trimIndent(),
            )
        }
        val userMatch = Regex("""<login_name>(.*?)</login_name>""").find(decoded)?.groupValues?.get(1)
        val passMatch = Regex("""<pass>(.*?)</pass>""").find(decoded)?.groupValues?.get(1)
        if (userMatch != validUsername || passMatch != validPassword) {
            return xmlResponse(
                """
                <?xml version="1.0" encoding="utf-8" ?>
                <app><result><ret_code>13</ret_code><text>שם משתמש או סיסמה שגויים</text></result></app>
                """.trimIndent(),
            )
        }
        val token = "mobitti-tok-${tokenCounter.getAndIncrement()}"
        activeTokens += token
        return xmlResponse(
            """
            <?xml version="1.0" encoding="utf-8" ?>
            <app>
              <result><ret_code>0</ret_code><text></text></result>
              <data>
                <id>$token</id>
                <name>סטודנט בדיקה</name>
                <user_id>$validUsername</user_id>
                <relogin_timeout>15</relogin_timeout>
                <club_id>256</club_id>
              </data>
            </app>
            """.trimIndent(),
        )
    }

    private fun handleExamsList(body: String): MockResponse {
        val token = extractFormParam(body, "token")
        if (token.isNullOrBlank() || token !in activeTokens) {
            return expiredTokenJson()
        }
        val payload = examsJsonOverride ?: defaultExamsJson()
        return jsonResponse(payload)
    }

    private fun handleClientMessages(body: String): MockResponse {
        val token = extractFormParam(body, "token")
        if (token.isNullOrBlank() || token !in activeTokens) {
            return expiredTokenJson()
        }
        if (extractFormParam(body, "moduleId") != "646") {
            return expiredTokenJson()
        }
        val payload = messagesJsonOverride ?: defaultPrivateMessagesJson()
        return jsonResponse(payload)
    }

    private fun extractFormParam(body: String, key: String): String? {
        return body.split('&')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
            .firstOrNull { it.first == key }
            ?.second
    }

    private fun expiredTokenJson(): MockResponse = jsonResponse(
        """{"status":{"errorCode":"er1004","errorMessage":"Invalid or expired token","developerErrorMessage":""},"data":null}""",
    )

    private fun xmlResponse(xml: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/xml; charset=utf-8")
        .setBody(xml)

    private fun jsonResponse(json: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(json)

    private fun defaultExamsJson(): String = """
        {
          "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
          "data": [
            {
              "id": "1",
              "name": "מערכות הפעלה",
              "term": "א'",
              "type": "1",
              "date": "05/02/2027",
              "startTime": "09:00",
              "endTime": null,
              "room": "חדר 201",
              "building": "בנין 34",
              "campus": "מרכז",
              "lastUpdatedDate": "01/02/2027",
              "lastUpdatedTime": "10:15",
              "registeredToExam": true
            },
            {
              "id": "2",
              "name": "מבוא ללמידת מכונה",
              "term": "א'",
              "type": "1",
              "date": "18/02/2027",
              "startTime": "13:30",
              "endTime": null,
              "room": "טרם נקבע מקום ",
              "building": "טרם נקבע מקום ",
              "campus": "",
              "lastUpdatedDate": "01/02/2027",
              "lastUpdatedTime": "10:15",
              "registeredToExam": true
            }
          ],
          "displayType": 1
        }
    """.trimIndent()

    private fun defaultPrivateMessagesJson(): String = """
        {
          "status": { "errorCode": "", "errorMessage": "", "developerErrorMessage": "" },
          "data": [
            {
              "messageId": "mob-msg-1",
              "sender": "מדור בחינות",
              "title": "שיבוץ חדרי בחינה סמסטר א׳",
              "htmlContent": null,
              "time": "2027-01-01 11:00",
              "fields": [
                {
                  "id": "f-1",
                  "messageId": "mob-msg-1",
                  "type": "text",
                  "data": "<p>שלום רב, חדרי הבחינה עבור מועד א׳ פורסמו במערכת.</p>",
                  "desc": "text",
                  "order": 1,
                  "imageLink": ""
                }
              ],
              "mobittiMessage": true,
              "acdemicMessage": true,
              "pinToTop": false,
              "readByUser": false,
              "idToDelete": "mob-msg-1"
            }
          ],
          "offset": {
            "endOfSearch": true,
            "currentOffset": 1
          }
        }
    """.trimIndent()
}
