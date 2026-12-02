package ir.ebjame.barvip.support

import ir.ebjame.barvip.data.AppJson
import ir.ebjame.barvip.data.NewTicketRequest
import ir.ebjame.barvip.data.SupportMessage
import ir.ebjame.barvip.data.SupportTicket
import ir.ebjame.barvip.data.SupportTicketList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportLogicTest {

    // ---- مدل‌های JSON هر سه پاسخ ----

    private val ticketJson = """{ "id": 17, "kind": "fraud", "status": "open", "cargo_id": 1684907,
        "created_at": 1798000000, "updated_at": 1798000100, "waiting_reply": false,
        "messages": [ { "id": 120, "role": "user",  "text": "گفت اول ۵۰۰ تومن واریز کن", "created_at": 1798000000 },
                      { "id": 121, "role": "ai",    "text": "گزارش ثبت شد", "created_at": 1798000009 },
                      { "id": 130, "role": "admin", "text": "بررسی شد", "created_at": 1798000100 } ] }"""

    @Test fun ticketModel_createAndGetAndSendShareThisShape() {
        val t = AppJson.decodeFromString(SupportTicket.serializer(), ticketJson)
        assertEquals(17L, t.id); assertEquals("fraud", t.kind); assertEquals("open", t.status)
        assertEquals(1684907L, t.cargoId); assertFalse(t.waitingReply)
        assertEquals(listOf("user", "ai", "admin"), t.messages.map { it.role })
        assertEquals(130L, t.messages.last().id)
    }

    @Test fun ticketListModel() {
        val l = AppJson.decodeFromString(SupportTicketList.serializer(), """{ "last_reply_id": 130,
            "items": [ { "id": 17, "kind": "fraud", "status": "answered", "cargo_id": 1684907, "created_at": 1798000000,
                         "updated_at": 1798000100, "waiting_reply": false, "last_reply_id": 130,
                         "last_message": { "id": 130, "role": "admin", "text": "پیش‌نمایش" } },
                       { "id": 18, "kind": "question", "status": "ai", "cargo_id": null, "created_at": 1798000200,
                         "updated_at": 1798000200, "waiting_reply": true, "last_reply_id": null,
                         "last_message": { "id": 140, "role": "user", "text": "چطور بار بگیرم؟" } } ] }""")
        assertEquals(130L, l.lastReplyId)
        assertEquals("admin", l.items[0].lastMessage!!.role)
        assertNull(l.items[1].lastReplyId); assertTrue(l.items[1].waitingReply); assertNull(l.items[1].cargoId)
    }

    @Test fun newTicketRequest_questionHasNoCargoFields_fraudHasIndex() {
        val q = AppJson.encodeToString(NewTicketRequest.serializer(), NewTicketRequest("question", "چرا بار نمیاد؟"))
        assertEquals("""{"kind":"question","text":"چرا بار نمیاد؟"}""", q)
        val f = AppJson.encodeToString(NewTicketRequest.serializer(), NewTicketRequest("fraud", "پول خواست", 1684907, 2))
        assertEquals("""{"kind":"fraud","text":"پول خواست","cargo_id":1684907,"phone_index":2}""", f)
        assertFalse("خود شماره هرگز فرستاده نمی‌شود", f.contains("phone\""))
    }

    // ---- polling با since_id ----

    private fun msg(id: Long, role: String = "ai") = SupportMessage(id, role, "m$id", 1798000000 + id)

    @Test fun polling_sendsLastIdAsSinceId_andNeverDuplicates() = runBlocking<Unit> {
        val asked = mutableListOf<Long?>()
        val responses = ArrayDeque(listOf(
            SupportTicket(17, messages = listOf(msg(120, "user"), msg(121))),           // بار اول (بدون since_id)
            SupportTicket(17, messages = emptyList()),                                  // چیز تازه‌ای نیست
            SupportTicket(17, messages = listOf(msg(121), msg(130, "admin"))),          // سرور یکی تکراری هم فرستاد
        ))
        val thread = ChatThread { since -> asked += since; Result.success(responses.removeFirst()) }

        thread.poll(); thread.poll(); thread.poll()

        assertEquals(listOf<Long?>(null, 121L, 121L), asked)
        assertEquals(listOf(120L, 121L, 130L), thread.messages.map { it.id })
    }

    @Test fun merge_keepsOrderById() {
        val merged = mergeMessages(listOf(msg(1), msg(3)), listOf(msg(2), msg(3), msg(4)))
        assertEquals(listOf(1L, 2L, 3L, 4L), merged.map { it.id })
    }

    @Test fun pollingInterval_5sForTwoMinutesAfterUserMessage_then30s() {
        val now = 10_000_000L
        assertEquals(5_000L, pollDelayMs(now, now - 10_000))
        assertEquals(5_000L, pollDelayMs(now, now - 120_000))
        assertEquals(30_000L, pollDelayMs(now, now - 121_000))
        assertEquals(30_000L, pollDelayMs(now, null))
    }

    // ---- اعلان support_last_reply_id ----

    @Test fun replyNotification_firstTimeOnlyStores() {
        assertEquals(ReplyDecision(notify = false, newStored = 130), supportReplyDecision(null, 130))
    }

    @Test fun replyNotification_greaterNotifiesAndUpdates() {
        assertEquals(ReplyDecision(notify = true, newStored = 131), supportReplyDecision(130, 131))
    }

    @Test fun replyNotification_sameOrNullDoesNothing() {
        assertEquals(ReplyDecision(false, 130), supportReplyDecision(130, 130))
        assertEquals(ReplyDecision(false, 130), supportReplyDecision(130, 120))
        assertEquals(ReplyDecision(false, 130), supportReplyDecision(130, null))
        assertEquals(ReplyDecision(false, null), supportReplyDecision(null, null))
    }

    // ---- کادر نوشتن ----

    @Test fun composerDisabledWhenClosed() {
        assertFalse(canCompose("closed", sending = false))
        assertFalse(canSend("سلام", "closed", sending = false))
        assertTrue(canCompose("answered", sending = false))
        assertFalse("تا جواب سرور غیرفعال", canCompose("ai", sending = true))
        assertFalse("بیش از ۱۰۰۰ حرف", canSend("x".repeat(1001), "ai", false))
        assertFalse(canSend("   ", "ai", false))
    }

    @Test fun fraudTextNeedsAFewWords() {
        assertFalse(isFraudTextEnough("پول"))
        assertFalse(isFraudTextEnough("پول خواست"))
        assertTrue(isFraudTextEnough("قبل از بارگیری پول خواست"))
    }

    @Test fun labels() {
        assertEquals("پاسخ دستیار", statusLabel("ai"))
        assertEquals("در انتظار پشتیبانی", statusLabel("open"))
        assertEquals("پاسخ داده شد", statusLabel("answered"))
        assertEquals("بسته شد", statusLabel("closed"))
        assertEquals("⛔ گزارش کلاهبرداری", kindLabel("fraud"))
        assertEquals("❓ سؤال", kindLabel("question"))
    }
}
