package planner

import java.security.MessageDigest
import java.util.UUID

/** Namespace for deterministic entry IDs. Do not change once data exists. */
val ENTRY_NAMESPACE: UUID = UUID.fromString("6f1d6b1e-52a4-4b8e-9c1f-3a7d2e5b8c40")

/** RFC 4122 name-based UUID, version 5 (SHA-1). */
fun uuidV5(namespace: UUID, name: String): UUID {
    val md = MessageDigest.getInstance("SHA-1")
    val ns = ByteArray(16)
    for (i in 0 until 8) ns[i] = (namespace.mostSignificantBits shr (8 * (7 - i))).toByte()
    for (i in 0 until 8) ns[8 + i] = (namespace.leastSignificantBits shr (8 * (7 - i))).toByte()
    md.update(ns)
    md.update(name.toByteArray(Charsets.UTF_8))
    val h = md.digest()
    h[6] = ((h[6].toInt() and 0x0f) or 0x50).toByte()
    h[8] = ((h[8].toInt() and 0x3f) or 0x80).toByte()
    var msb = 0L
    var lsb = 0L
    for (i in 0 until 8) msb = (msb shl 8) or (h[i].toLong() and 0xff)
    for (i in 8 until 16) lsb = (lsb shl 8) or (h[i].toLong() and 0xff)
    return UUID(msb, lsb)
}
