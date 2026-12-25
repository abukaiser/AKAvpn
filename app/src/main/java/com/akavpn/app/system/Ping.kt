package com.akavpn.app.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Measures how quickly servers answer, with Android's own ping tool. Only meaningful while the VPN is off. */
object Ping {
    /** Average reply time in milliseconds per host; null for a server that doesn't answer pings (it can still work as a VPN). */
    suspend fun all(hosts: Collection<String>): Map<String, Int?> = coroutineScope {
        hosts.distinct().map { host -> async(Dispatchers.IO.limitedParallelism(8)) { host to runInterruptible { measure(host) } } }
            .associate { it.await() }
    }

    private fun measure(host: String): Int? {
        // Hosts were checked when imported; still never let one be read as an option.
        if (host.startsWith("-")) return null
        val process = try {
            ProcessBuilder("/system/bin/ping", "-c", "3", "-i", "0.3", "-W", "2", host).redirectErrorStream(true).start()
        } catch (_: java.io.IOException) {
            return null
        }
        return try {
            if (!process.waitFor(8, TimeUnit.SECONDS)) null else parse(process.inputStream.bufferedReader().readText())
        } finally {
            process.destroy()
        }
    }

    /** From "rtt min/avg/max/mdev = 21.1/23.4/27.0/2.1 ms", or the "time=23.4 ms" of single replies. */
    fun parse(output: String): Int? {
        val average = Regex("= [0-9.]+/([0-9.]+)/").find(output)?.groupValues?.get(1)?.toDoubleOrNull()
        val replies = Regex("time[=<]([0-9.]+)").findAll(output).mapNotNull { it.groupValues[1].toDoubleOrNull() }.toList()
        val ms = average ?: replies.takeIf { it.isNotEmpty() }?.average() ?: return null
        return ms.roundToInt().coerceAtLeast(1)
    }
}
