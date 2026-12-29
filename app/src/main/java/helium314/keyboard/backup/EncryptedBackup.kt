// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * One password-encrypted file, written and read with what the platform already has: AES-256-GCM
 * over a key derived from the password with PBKDF2. No library is added for this, which T10
 * requires.
 *
 * The file is
 *
 * ```
 * "TACTUSB1" | iterations (4 bytes, big endian) | salt (16) | IV (12) | AES-GCM ciphertext + tag
 * ```
 *
 * The iteration count travels in the file so [DEFAULT_ITERATIONS] can be raised later without
 * making every backup written before that unreadable. Salt and IV are fresh from [SecureRandom] for
 * every file, so two backups of the same words do not even look alike.
 *
 * **Never `CipherInputStream` or `CipherOutputStream` here.** With GCM, `CipherInputStream` hides
 * `AEADBadTagException`: it hands back the plaintext it has decrypted so far and reports no error at
 * all, so a tampered or truncated backup would arrive as silently shortened data and be restored as
 * if it were sound. Both directions therefore go through one [Cipher.doFinal] over the whole body,
 * which is affordable because what this carries -- a word history and a personal dictionary -- is
 * hundreds of kilobytes, not hundreds of megabytes. `EncryptedBackupTest` flips a byte to hold this
 * in place.
 *
 * Nothing is written to the caller's stream until the tag has verified, which is what lets
 * `LearnedWordsRestore` promise that a wrong password changes nothing.
 *
 * On the password's own bytes: [PBEKeySpec] takes characters, and the provider decides how they
 * become bytes before hashing. Every implementation this code meets uses UTF-8, and a backup is
 * only ever opened by the same build that wrote it, so the encoding never has to travel -- but a
 * Czech password is the normal case here, not the exotic one, so there is a test for it.
 */
object EncryptedBackup {

    /** Eight ASCII bytes. The `1` is the format's version: change it only with the layout. */
    const val MAGIC = "TACTUSB1"

    /** OWASP's floor for PBKDF2-HMAC-SHA256 at the time of writing. */
    const val DEFAULT_ITERATIONS = 210_000

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val DERIVATION = "PBKDF2WithHmacSHA256"

    /** The file is not one of ours, or is too short to hold a header. No password was tried. */
    class NotABackup : Exception("not a Tactus backup")

    /**
     * The password is wrong, or the file has been damaged or tampered with. GCM cannot tell these
     * apart -- both come out as a tag that does not verify -- and neither can this.
     */
    class WrongPasswordOrDamaged : Exception("wrong password, or the backup is damaged")

    /**
     * Writes everything [body] puts into its stream to [out], encrypted under [password].
     *
     * [out] belongs to the caller, who closes it. The stream handed to [body] is a buffer, not
     * [out]: nothing reaches [out] until the body is complete and encrypted.
     */
    fun encrypt(
        password: CharArray,
        out: OutputStream,
        iterations: Int = DEFAULT_ITERATIONS,
        body: (OutputStream) -> Unit,
    ) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val plain = ByteArrayOutputStream()
        body(plain)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        val sealed = cipher.doFinal(plain.toByteArray())

        out.write(MAGIC.toByteArray(Charsets.US_ASCII))
        out.write(intBytes(iterations))
        out.write(salt)
        out.write(iv)
        out.write(sealed)
        out.flush()
    }

    /**
     * Reads a file written by [encrypt] from [source] and writes its contents to [out].
     *
     * Throws [NotABackup] before a key is derived when the file is not one of ours, and
     * [WrongPasswordOrDamaged] when the tag does not verify. In both cases [out] has not been
     * touched.
     */
    fun decrypt(password: CharArray, source: InputStream, out: OutputStream) {
        val input = DataInputStream(source.buffered())

        val magic = ByteArray(MAGIC.length)
        val iterations: Int
        val salt = ByteArray(SALT_BYTES)
        val iv = ByteArray(IV_BYTES)
        try {
            input.readFully(magic)
            if (!magic.contentEquals(MAGIC.toByteArray(Charsets.US_ASCII))) throw NotABackup()
            iterations = input.readInt()
            input.readFully(salt)
            input.readFully(iv)
        } catch (_: EOFException) {
            throw NotABackup()
        }
        if (iterations <= 0) throw NotABackup()

        val sealed = input.readBytes()
        val plain = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
            cipher.doFinal(sealed)
        } catch (_: GeneralSecurityException) {
            // AEADBadTagException is one of these, and so is an input shorter than the tag.
            throw WrongPasswordOrDamaged()
        } catch (_: IOException) {
            throw WrongPasswordOrDamaged()
        }

        out.write(plain)
        out.flush()
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            val derived = SecretKeyFactory.getInstance(DERIVATION).generateSecret(spec).encoded
            return SecretKeySpec(derived, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun intBytes(value: Int) = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )
}
