package app.codexusage.core

import java.time.Instant
import java.time.ZoneId

/** Abstraction over wall-clock time so time-dependent logic is deterministic in tests. */
interface Clock {
    fun now(): Instant
    fun zone(): ZoneId
}

object SystemClock : Clock {
    override fun now(): Instant = Instant.now()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}
