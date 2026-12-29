package io.github.freaka2.grbox

import java.io.IOException

/** [addressWorked] is null when no address was tried. */
data class Joined<T>(val network: T, val addressWorked: Boolean?)

/**
 * Joins the camera's Wi-Fi, trying again when Android gives up.
 *
 * With the camera's [address], Android does not ask the user again and goes straight
 * to the camera. The address may be wrong, so the next attempts do without it.
 */
suspend fun <T> joinWifi(
    address: String?,
    beforeRetry: suspend () -> Unit,
    connect: suspend (address: String?) -> T,
): Joined<T> {
    val attempts = listOfNotNull(address) + listOf(null, null)
    for ((index, attempt) in attempts.withIndex()) {
        try {
            val network = connect(attempt)
            return Joined(network, if (address == null) null else attempt != null)
        } catch (e: IOException) {
            if (index == attempts.lastIndex) throw e
            beforeRetry()
        }
    }
    error("unreachable")
}
