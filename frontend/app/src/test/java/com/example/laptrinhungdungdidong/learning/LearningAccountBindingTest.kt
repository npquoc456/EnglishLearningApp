package com.example.laptrinhungdungdidong.learning

import com.example.laptrinhungdungdidong.data.learning.LearningAccountBinding
import com.example.laptrinhungdungdidong.data.learning.LearningAccountChangedException
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class LearningAccountBindingTest {
    private fun token(subject: String, expires: Long = 5000) =
        "header.${"{\"sub\":\"$subject\",\"exp\":$expires}".encodeUtf8().base64Url()}.signature"

    @Test fun matchingAccountUsesTheExactCapturedToken() {
        val captured = token("7")
        assertEquals(captured, LearningAccountBinding.tokenForAccount(captured, "user_7", 1000))
    }

    @Test fun aNewAccountsTokenCannotSendAnOldAccountsPendingResult() {
        val wrong = token("8")
        assertThrows(LearningAccountChangedException::class.java) {
            LearningAccountBinding.tokenForAccount(wrong, "user_7", 1000)
        }
        // The original token may still send its own result; no token is silently replaced.
        val original = token("7")
        assertEquals(original, LearningAccountBinding.tokenForAccount(original, "user_7", 1000))
    }

    @Test fun expiredMissingAndMalformedTokensNeverAuthorizePendingWork() {
        for (value in listOf(null, "", "not-a-jwt", "a.e30.c", token("7", 1010), token("-1"))) {
            assertThrows(IOException::class.java) {
                LearningAccountBinding.tokenForAccount(value, "user_7", 1000)
            }
        }
    }

    @Test fun demoCannotBorrowARealUsersToken() {
        assertThrows(LearningAccountChangedException::class.java) {
            LearningAccountBinding.tokenForAccount(token("7"), "demo", 1000)
        }
    }
}
