package com.mxstudio.player.data

import android.content.Context
import android.os.SystemClock
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.math.min

data class VaultLockoutState(
    val failedAttempts: Int = 0,
    val lockoutCount: Int = 0,
    val lockedUntilMs: Long = 0L
)

object VaultSecurity {
    private const val PREFS_NAME = "mx_vault_security"
    private const val KEY_PIN_HASH = "vault_pin_hash_v2"
    private const val KEY_FAILED_ATTEMPTS = "vault_failed_attempts"
    private const val KEY_LOCKOUT_COUNT = "vault_lockout_count"
    private const val KEY_LOCKED_UNTIL = "vault_locked_until"
    private const val KEY_LOCKED_UNTIL_ELAPSED = "vault_locked_until_elapsed"

    const val DEFAULT_VAULT_PIN = "1234"
    private const val PBKDF2_ITERATIONS_V3 = 120_000
    private const val PBKDF2_ITERATIONS_V2 = 50_000
    private const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
    private const val BASE_LOCKOUT_MS = 30_000L
    private const val MAX_LOCKOUT_MS = 120_000L

    private val HEX_RE = Regex("^[0-9a-fA-F]+$")
    private val rng = SecureRandom()

    fun isValidPin(pin: String): Boolean = Regex("^\\d{4}$").matches(pin)

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun fromHex(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.isEmpty() || clean.length % 2 != 0 || !HEX_RE.matches(clean)) return null
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun derivePbkdf2(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            skf.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    fun hashPin(pin: String): String {
        val salt = ByteArray(16)
        rng.nextBytes(salt)
        val digest = derivePbkdf2(pin, salt, PBKDF2_ITERATIONS_V3)
        return "v3p:${toHex(salt)}:${toHex(digest)}"
    }

    fun verifyPin(candidatePin: String, storedRecord: String): Boolean {
        if (!isValidPin(candidatePin) || storedRecord.isBlank()) return false
        val parts = storedRecord.split(':')
        if (parts.size != 3) return false
        val iterations = when (parts[0]) {
            "v3p" -> PBKDF2_ITERATIONS_V3
            "v2p" -> PBKDF2_ITERATIONS_V2
            else -> return false
        }
        val salt = fromHex(parts[1]) ?: return false
        val expected = fromHex(parts[2]) ?: return false
        if (salt.size < 16 || expected.size != 32) return false
        val actual = derivePbkdf2(candidatePin, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    fun loadOrInitPinHash(context: Context): Pair<String, Boolean> {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = sp.getString(KEY_PIN_HASH, null)
        if (!existing.isNullOrBlank() && (existing.startsWith("v3p:") || existing.startsWith("v2p:"))) {
            val isDefault = verifyPin(DEFAULT_VAULT_PIN, existing)
            // Transparently upgrade legacy v2p default hashes to v3p
            if (existing.startsWith("v2p:") && isDefault) {
                val upgraded = hashPin(DEFAULT_VAULT_PIN)
                sp.edit().putString(KEY_PIN_HASH, upgraded).apply()
                return upgraded to true
            }
            return existing to isDefault
        }
        val hash = hashPin(DEFAULT_VAULT_PIN)
        sp.edit().putString(KEY_PIN_HASH, hash).apply()
        return hash to true
    }

    fun saveNewPin(context: Context, newPin: String): Pair<String, Boolean> {
        val hash = hashPin(newPin)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_PIN_HASH, hash)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .putLong(KEY_LOCKED_UNTIL, 0L)
            .putLong(KEY_LOCKED_UNTIL_ELAPSED, 0L)
            .apply()
        return hash to (newPin == DEFAULT_VAULT_PIN)
    }

    fun readLockoutState(context: Context, nowMs: Long = System.currentTimeMillis()): VaultLockoutState {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val failed = sp.getInt(KEY_FAILED_ATTEMPTS, 0)
        val count = sp.getInt(KEY_LOCKOUT_COUNT, 0)
        val storedWall = sp.getLong(KEY_LOCKED_UNTIL, 0L)
        val storedElapsed = sp.getLong(KEY_LOCKED_UNTIL_ELAPSED, 0L)
        val elapsedNow = SystemClock.elapsedRealtime()

        // Prefer monotonic elapsedRealtime when valid in the current boot session to resist wall-clock rollback
        val effectiveRemainingMs = when {
            storedElapsed > 0L && elapsedNow <= storedElapsed && (storedElapsed - elapsedNow) <= MAX_LOCKOUT_MS -> {
                storedElapsed - elapsedNow
            }
            storedWall > nowMs -> {
                min(MAX_LOCKOUT_MS, storedWall - nowMs)
            }
            else -> 0L
        }

        if ((storedWall > 0L || storedElapsed > 0L) && effectiveRemainingMs <= 0L) {
            sp.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKED_UNTIL, 0L)
                .putLong(KEY_LOCKED_UNTIL_ELAPSED, 0L)
                .apply()
            return VaultLockoutState(failedAttempts = 0, lockoutCount = count, lockedUntilMs = 0L)
        }
        val lockedUntil = if (effectiveRemainingMs > 0L) nowMs + effectiveRemainingMs else 0L
        return VaultLockoutState(failedAttempts = failed, lockoutCount = count, lockedUntilMs = lockedUntil)
    }

    fun recordFailedAttempt(context: Context, nowMs: Long = System.currentTimeMillis()): Triple<VaultLockoutState, Int, Boolean> {
        val prev = readLockoutState(context, nowMs)
        val attempts = prev.failedAttempts + 1
        var count = prev.lockoutCount
        var lockedUntil = prev.lockedUntilMs
        var lockedUntilElapsed = 0L
        var lockedNow = false

        if (attempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            count += 1
            val mult = 1L shl min(4, count - 1)
            val penalty = min(MAX_LOCKOUT_MS, BASE_LOCKOUT_MS * mult)
            lockedUntil = nowMs + penalty
            lockedUntilElapsed = SystemClock.elapsedRealtime() + penalty
            lockedNow = true
        }

        val next = VaultLockoutState(
            failedAttempts = if (lockedNow) 0 else attempts,
            lockoutCount = count,
            lockedUntilMs = lockedUntil
        )
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_FAILED_ATTEMPTS, next.failedAttempts)
            .putInt(KEY_LOCKOUT_COUNT, next.lockoutCount)
            .putLong(KEY_LOCKED_UNTIL, next.lockedUntilMs)
            .putLong(KEY_LOCKED_UNTIL_ELAPSED, lockedUntilElapsed)
            .apply()

        val remaining = if (lockedNow) 0 else maxOf(0, MAX_ATTEMPTS_BEFORE_LOCKOUT - attempts)
        return Triple(next, remaining, lockedNow)
    }

    fun clearLockout(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .putLong(KEY_LOCKED_UNTIL, 0L)
            .putLong(KEY_LOCKED_UNTIL_ELAPSED, 0L)
            .apply()
    }
}
