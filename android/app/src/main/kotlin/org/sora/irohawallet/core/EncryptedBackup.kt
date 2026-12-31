package org.sora.irohawallet.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.bouncycastle.crypto.generators.SCrypt
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** What an opened backup holds. The phrase is never logged or put in an error. */
class WalletBackup(val phrase: String, val createdAt: Instant, val name: String? = null, val domain: String? = null) {
    override fun toString() = "WalletBackup($createdAt)"
}

/** One file that a person chose in the system's picker. Only ciphertext ever goes into it. */
interface BackupFile {
    val name: String?

    /** The whole text, or an exception when it is longer than a backup can be or is not text. */
    suspend fun read(): String
    suspend fun write(text: String)

    /** Removes the new, still empty file that the picker made. A file with content stays. */
    suspend fun discardIfEmpty()
}

/**
 * The encrypted backup file of js/electron/encryptedBackup.ts. Every wallet app reads and
 * writes the same one: scrypt turns the password into a key, and AES-256-GCM seals the phrase
 * together with the public header, so nothing in the file can be changed unnoticed.
 */
class EncryptedBackup(
    private val bip39: Bip39,
    private val random: SecureRandom = SecureRandom(),
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    suspend fun seal(backup: WalletBackup, password: String): String = guarded(password) { secret ->
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val header = Header(base64(salt), base64(iv))
        val plain = contents(backup).toByteArray()
        try {
            val sealed = crypt(Cipher.ENCRYPT_MODE, secret, header, plain)
            val end = sealed.size - TAG_BYTES
            header.envelope(base64(sealed.copyOfRange(end, sealed.size)), base64(sealed.copyOf(end)))
        } finally {
            plain.fill(0)
        }
    }

    /** Throws [WalletError.BackupLocked] for a wrong password and for a damaged file alike. */
    suspend fun open(file: String, password: String): WalletBackup = guarded(password, isOpening = true) { secret ->
        try {
            val envelope = Envelope.parse(file)
            val sealed = bytes(envelope.ciphertext) + bytes(envelope.tag, TAG_BYTES)
            // Nothing of the content is used before the tag has proven it.
            val plain = crypt(Cipher.DECRYPT_MODE, secret, envelope.header, sealed)
            try {
                contents(strictText(plain))
            } finally {
                plain.fill(0)
            }
        } catch (cause: IllegalArgumentException) {
            throw WalletException(WalletError.BackupLocked, cause)
        } catch (cause: GeneralSecurityException) {
            throw WalletException(WalletError.BackupLocked, cause)
        }
    }

    /** Lends the password's bytes to [work]. The key takes 128 MiB, so there is one at a time. */
    private suspend fun <T> guarded(password: String, isOpening: Boolean = false, work: (ByteArray) -> T): T {
        if (!isPassword(password)) {
            throw WalletException(if (isOpening) WalletError.BackupLocked else WalletError.BackupPasswordWeak)
        }
        if (!turn.tryLock()) throw WalletException(WalletError.BackupBusy)
        try {
            return withContext(worker) {
                val secret = password.toByteArray()
                try {
                    work(secret)
                } catch (cause: OutOfMemoryError) {
                    throw WalletException(WalletError.BackupNeedsMemory, cause)
                } finally {
                    secret.fill(0)
                }
            }
        } finally {
            turn.unlock()
        }
    }

    private fun crypt(mode: Int, secret: ByteArray, header: Header, input: ByteArray): ByteArray {
        val key = SCrypt.generate(secret, bytes(header.salt, SALT_BYTES), COST, BLOCK, 1, KEY_BYTES)
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, bytes(header.iv, IV_BYTES)))
                updateAAD(header.publicText.toByteArray())
                doFinal(input)
            }
        } finally {
            key.fill(0)
        }
    }

    private fun contents(backup: WalletBackup): String = buildJsonObject {
        put("schema", CONTENT_SCHEMA)
        put("mnemonic", backup.phrase)
        put("wordCount", backup.phrase.split(' ').size)
        put("signingAlgorithm", ALGORITHM)
        put("createdAt", TIME.format(backup.createdAt))
        backup.name?.let(::label)?.let { put("displayName", it) }
        backup.domain?.let(::label)?.let { put("domain", it) }
    }.toString()

    private fun contents(text: String): WalletBackup {
        val fields = exact(boundedJson(text), CONTENT_FIELDS, CONTENT_LABELS)
        require(string(fields, "schema") == CONTENT_SCHEMA) { "Unsupported backup contents" }
        val phrase = string(fields, "mnemonic")
        require(phrase == Bip39.normalize(phrase) && bip39.problem(phrase) == null) { "Invalid recovery phrase" }
        require(isNumber(fields, "wordCount", phrase.split(' ').size)) { "Invalid word count" }
        val algorithm = string(fields, "signingAlgorithm")
        require(ALGORITHM_NAME.matches(algorithm)) { "Invalid signing algorithm" }
        val time = string(fields, "createdAt")
        val createdAt = try {
            Instant.parse(time)
        } catch (cause: DateTimeException) {
            throw IllegalArgumentException("Invalid creation time", cause)
        }
        require(TIME.format(createdAt) == time) { "Invalid creation time" }
        val labels = CONTENT_LABELS.associateWith { name ->
            if (name in fields) string(fields, name).also { require(label(it) == it) { "Invalid backup label" } } else null
        }
        // The file is sound, so the person learns that it belongs to another kind of key.
        if (algorithm != ALGORITHM) throw WalletException(WalletError.BackupKeyTypeUnknown)
        return WalletBackup(phrase, createdAt, labels["displayName"], labels["domain"])
    }

    /** The public part of a file, in the exact order that the tag covers. */
    private class Header(val salt: String, val iv: String) {
        private val start = """{"schema":"$SCHEMA","kdf":{"name":"scrypt","N":$COST,"r":$BLOCK,"p":1,""" +
            """"keyLength":$KEY_BYTES,"salt":"$salt"},"cipher":{"name":"$CIPHER","iv":"$iv""""
        val publicText = "$start}}"

        fun envelope(tag: String, ciphertext: String) = """$start,"tag":"$tag","ciphertext":"$ciphertext"}}"""
    }

    private class Envelope(val header: Header, val tag: String, val ciphertext: String) {
        companion object {
            fun parse(file: String): Envelope {
                val root = exact(boundedJson(file), setOf("schema", "kdf", "cipher"))
                require(string(root, "schema") == SCHEMA) { "Unsupported encrypted backup format" }
                val kdf = exact(root.getValue("kdf"), setOf("name", "N", "r", "p", "keyLength", "salt"))
                val isKnown = string(kdf, "name") == "scrypt" && isNumber(kdf, "N", COST) &&
                    isNumber(kdf, "r", BLOCK) && isNumber(kdf, "p", 1) && isNumber(kdf, "keyLength", KEY_BYTES)
                require(isKnown) { "Unsupported backup key derivation" }
                val cipher = exact(root.getValue("cipher"), setOf("name", "iv", "tag", "ciphertext"))
                require(string(cipher, "name") == CIPHER) { "Unsupported backup encryption" }
                val salt = string(kdf, "salt").also { bytes(it, SALT_BYTES) }
                val iv = string(cipher, "iv").also { bytes(it, IV_BYTES) }
                val tag = string(cipher, "tag").also { bytes(it, TAG_BYTES) }
                return Envelope(Header(salt, iv), tag, string(cipher, "ciphertext").also { bytes(it) })
            }
        }
    }

    companion object {
        const val MAX_BYTES = 64 * 1024
        const val FILE_NAME = "sora-wallet-backup.json"
        private const val SCHEMA = "iroha-wallet-encrypted-backup/v1"
        private const val CONTENT_SCHEMA = "iroha-wallet-backup/v1"
        private const val CIPHER = "aes-256-gcm"
        private const val ALGORITHM = "ed25519"
        private const val COST = 131_072
        private const val BLOCK = 8
        private const val KEY_BYTES = 32
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val TAG_BYTES = 16
        private const val MIN_PASSWORD = 12
        private const val MAX_TEXT_BYTES = 1024
        private val ALGORITHM_NAME = Regex("[a-z0-9][a-z0-9_-]{0,127}")
        private val CONTENT_FIELDS = setOf("schema", "mnemonic", "wordCount", "signingAlgorithm", "createdAt")
        private val CONTENT_LABELS = setOf("displayName", "domain")
        private val TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

        /** One for the whole app: a cancelled key is still being made for a moment. */
        private val turn = Mutex()

        /** At least 12 characters, counted as people do, and at most 1024 bytes. */
        fun isPassword(text: String): Boolean =
            text.codePointCount(0, text.length) >= MIN_PASSWORD && (utf8(text)?.size ?: Int.MAX_VALUE) <= MAX_TEXT_BYTES

        /** Whether [file] has the form of a backup. Only the password shows if it is intact. */
        fun isBackup(file: String): Boolean = try {
            Envelope.parse(file)
            true
        } catch (_: IllegalArgumentException) {
            false
        }

        /** [bytes] as text, or an exception when they are not exactly UTF-8. */
        fun strictText(bytes: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (cause: CharacterCodingException) {
            throw IllegalArgumentException("The text is not UTF-8", cause)
        }

        private fun utf8(text: String): ByteArray? = try {
            text.encodeToByteArray(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }

        /** A name as every app accepts it, or null when nothing is left of it. */
        private fun label(text: String): String? = text.trim { it == '\uFEFF' || (it.isWhitespace() && it !in '\u001C'..'\u001F') }
            .takeIf { it.isNotEmpty() && (utf8(it)?.size ?: Int.MAX_VALUE) <= MAX_TEXT_BYTES }

        private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

        /** The bytes of the only way to write them, of the exact [size] when there is one. */
        private fun bytes(text: String, size: Int? = null): ByteArray {
            val bytes = Base64.getDecoder().decode(text)
            require(bytes.isNotEmpty() && base64(bytes) == text && (size == null || bytes.size == size)) { "Invalid backup encoding" }
            return bytes
        }

        private fun exact(json: JsonElement, required: Set<String>, optional: Set<String> = emptySet()): JsonObject {
            require(json is JsonObject && json.keys.containsAll(required) && (json.keys - required - optional).isEmpty()) {
                "Invalid backup fields"
            }
            return json
        }

        private fun string(json: JsonObject, name: String): String {
            val value = json[name]
            require(value is JsonPrimitive && value.isString) { "Invalid backup field" }
            return value.content
        }

        private fun isNumber(json: JsonObject, name: String, expected: Int): Boolean {
            val value = json[name]
            return value is JsonPrimitive && !value.isString && value.content == expected.toString()
        }

        /** One JSON value of a bounded size in which no object names a field twice. */
        private fun boundedJson(text: String): JsonElement {
            require(text.length <= MAX_BYTES && (utf8(text)?.size ?: Int.MAX_VALUE) <= MAX_BYTES) { "The backup is too large" }
            val json = Json.parseToJsonElement(text)
            requireUniqueFields(text)
            return json
        }

        /** The parser keeps only the last of two equal fields, so sound JSON is read once more for them. */
        private fun requireUniqueFields(text: String) {
            val open = ArrayDeque<MutableSet<String>?>()
            var isName = false
            var at = 0
            while (at < text.length) {
                when (text[at]) {
                    '"' -> {
                        val start = at++
                        while (text[at] != '"') at += if (text[at] == '\\') 2 else 1
                        val names = open.lastOrNull()
                        if (isName && names != null) {
                            val name = Json.parseToJsonElement(text.substring(start, at + 1)).jsonPrimitive.content
                            require(names.add(name)) { "A backup field is there twice" }
                        }
                    }
                    '{' -> {
                        open.addLast(HashSet())
                        isName = true
                    }
                    '[' -> {
                        open.addLast(null)
                        isName = false
                    }
                    '}', ']' -> {
                        open.removeLast()
                        isName = false
                    }
                    ':' -> isName = false
                    ',' -> isName = open.lastOrNull() != null
                }
                at++
            }
        }
    }
}
