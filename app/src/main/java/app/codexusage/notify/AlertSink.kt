package app.codexusage.notify

/** Receives alerts decided by [ThresholdEvaluator]. */
fun interface AlertSink {
    fun post(alerts: List<UsageAlert>)
}
