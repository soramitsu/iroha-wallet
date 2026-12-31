package org.sora.irohawallet

import kotlinx.serialization.json.jsonObject

/** Accounts derived by the JS wallet's own code, for comparison and as ready test accounts. */
class TestAccount(val phrase: String, val seedHex: String, val publicKeyHex: String, val taira: String, val minamoto: String)

object TestAccounts {
    val all: List<TestAccount> = TestResources.vectors("account-vectors").map {
        val vector = it.jsonObject
        TestAccount(
            vector.text("phrase"), vector.text("seedHex"), vector.text("publicKeyHex"), vector.text("taira"), vector.text("minamoto"),
        )
    }
    val first = all[0]
    val second = all[1]
}
